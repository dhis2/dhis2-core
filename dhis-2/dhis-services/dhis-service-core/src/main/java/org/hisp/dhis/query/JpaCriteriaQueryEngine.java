/*
 * Copyright (c) 2004-2026, University of Oslo
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 *
 * 1. Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * 2. Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation
 * and/or other materials provided with the distribution.
 *
 * 3. Neither the name of the copyright holder nor the names of its contributors 
 * may be used to endorse or promote products derived from this software without
 * specific prior written permission.
 *
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE
 * DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR
 * ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES
 * (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES;
 * LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON
 * ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT
 * (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS
 * SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
 */
package org.hisp.dhis.query;

import static org.hisp.dhis.query.JpaQueryUtils.isPropertyTypeText;
import static org.hisp.dhis.query.JpaQueryUtils.stringPredicateIgnoreCase;
import static org.hisp.dhis.user.CurrentUserUtil.getCurrentUserDetails;

import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaQuery;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.From;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.Nonnull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.Session;
import org.hibernate.dialect.Dialect;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.jpa.QueryHints;
import org.hisp.dhis.cache.QueryCacheManager;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.IdentifiableObjectStore;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.hibernate.InternalHibernateGenericStore;
import org.hisp.dhis.hibernate.dialect.DhisPostgresDialect;
import org.hisp.dhis.hibernate.jsonb.type.JsonbFunctions;
import org.hisp.dhis.query.operators.LikeOperator;
import org.hisp.dhis.query.operators.Operator;
import org.hisp.dhis.query.planner.PropertyPath;
import org.hisp.dhis.query.planner.RootCollectionFilters;
import org.hisp.dhis.schema.Property;
import org.hisp.dhis.schema.Schema;
import org.hisp.dhis.schema.SchemaService;
import org.hisp.dhis.setting.UserSettings;
import org.hisp.dhis.user.UserDetails;
import org.hisp.dhis.user.UserSettingsService;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * @author Viet Nguyen <viet@dhis2.org>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class JpaCriteriaQueryEngine implements QueryEngine {

  private static final String FORCE_CUSTOM_PLAN = "force_custom_plan";

  private static final Pattern TRANSLATION_KEY = Pattern.compile("\\w+");

  private final SchemaService schemaService;
  private final RootCollectionFilters rootCollectionFilters;
  private final List<IdentifiableObjectStore<?>> hibernateGenericStores;
  private final QueryCacheManager queryCacheManager;
  private final EntityManager entityManager;
  private final UserSettingsService userSettingsService;
  private final Map<Class<?>, IdentifiableObjectStore<?>> stores = new ConcurrentHashMap<>();

  @Override
  public <T extends IdentifiableObject> List<T> query(Query<T> query) {
    Class<T> objectType = query.getObjectType();

    InternalHibernateGenericStore<T> store = getStore(objectType);

    if (store == null) {
      return new ArrayList<>();
    }

    if (query.getCurrentUserDetails() == null) {
      query.setCurrentUserDetails(getCurrentUserDetails());
    }

    CriteriaBuilder builder = entityManager.getCriteriaBuilder();

    CriteriaQuery<T> criteriaQuery = builder.createQuery(objectType);
    Root<T> root = criteriaQuery.from(objectType);

    criteriaQuery.where(buildFilters(query, store, builder, root, criteriaQuery));

    if (!query.getOrders().isEmpty()) criteriaQuery.orderBy(getOrders(query, builder, root));

    TypedQuery<T> typedQuery = entityManager.createQuery(criteriaQuery);

    typedQuery.setFirstResult(query.getFirstResult());
    typedQuery.setMaxResults(query.getMaxResults());

    if (query.isCacheable()) {
      typedQuery.setHint(QueryHints.HINT_CACHEABLE, true);
      typedQuery.setHint(
          QueryHints.HINT_CACHE_REGION,
          queryCacheManager.getQueryCacheRegionName(objectType, typedQuery));
    }

    return withCustomPlan(query, typedQuery::getResultList);
  }

  private <T extends IdentifiableObject> Predicate buildFilters(
      Query<T> query,
      InternalHibernateGenericStore<T> store,
      CriteriaBuilder builder,
      Root<T> root,
      CriteriaQuery<?> criteriaQuery) {
    Predicate filters = buildQueryFilters(builder, root, query, criteriaQuery);
    Predicate sharing = buildSharingFilters(query, store, builder, root);
    Predicate and = builder.conjunction();
    and.getExpressions().add(filters);
    if (sharing != null) {
      and.getExpressions().add(sharing);
    }
    for (JpaPredicateSupplier supplier : query.getPredicateSuppliers()) {
      and.getExpressions().add(supplier.getPredicate(builder, root, criteriaQuery));
    }
    return and;
  }

  private <T extends IdentifiableObject> Predicate buildSharingFilters(
      Query<T> query,
      InternalHibernateGenericStore<T> store,
      CriteriaBuilder builder,
      Root<T> root) {
    Schema schema = schemaService.getSchema(query.getObjectType());
    boolean shareable = schema.isShareable();
    if (!shareable) return null;
    UserDetails user = query.getCurrentUserDetails();
    if (user == null) user = getCurrentUserDetails();
    if (user.isSuper()) return null;
    List<Function<Root<T>, Predicate>> predicates = List.of();
    if (query.isDataSharing()) {
      predicates = store.getDataSharingPredicates(builder, user);
    } else if (!query.isSkipSharing()) {
      predicates = store.getSharingPredicates(builder, user);
    }
    if (predicates.isEmpty()) return null;
    Predicate and = builder.conjunction();
    predicates.stream().map(t -> t.apply(root)).forEach(f -> and.getExpressions().add(f));
    return and;
  }

  @Override
  public <T extends IdentifiableObject> long count(Query<T> query) {
    Class<T> objectType = query.getObjectType();

    InternalHibernateGenericStore<T> store = getStore(objectType);

    if (store == null) {
      return 0;
    }

    if (query.getCurrentUserDetails() == null) {
      query.setCurrentUserDetails(getCurrentUserDetails());
    }

    CriteriaBuilder builder = entityManager.getCriteriaBuilder();

    CriteriaQuery<Long> criteriaQuery = builder.createQuery(Long.class);
    Root<T> root = criteriaQuery.from(objectType);

    criteriaQuery.select(builder.count(root));

    criteriaQuery.where(buildFilters(query, store, builder, root, criteriaQuery));

    TypedQuery<Long> typedQuery = entityManager.createQuery(criteriaQuery);

    return withCustomPlan(query, typedQuery::getSingleResult);
  }

  /**
   * Runs a query that filters on the computed display name with a custom plan on PostgreSQL.
   *
   * <p>pgjdbc server-prepares a statement after five executions, and PostgreSQL then switches to a
   * generic plan when its estimate looks no worse. For the display-name expression that estimate is
   * wrong: the generic plan scans by the order index and is several times slower than the custom
   * plan. This forces custom plans for this statement only and restores the previous setting
   * afterwards. The session holds its connection ({@code DELAYED_ACQUISITION_AND_HOLD}, set by
   * Spring's {@code HibernateJpaVendorAdapter}), so the setting and the query share it. Without a
   * session bound to the thread, each call can use another connection, so the setting is not used.
   */
  private <T extends IdentifiableObject, R> R withCustomPlan(
      Query<T> query, Supplier<R> execution) {
    if (!needsCustomPlan(query)) return execution.get();
    Session session = entityManager.unwrap(Session.class);
    String previous = session.doReturningWork(JpaCriteriaQueryEngine::forceCustomPlan);
    try {
      return execution.get();
    } finally {
      if (previous != null) restorePlanCacheMode(session, previous);
    }
  }

  private <T extends IdentifiableObject> boolean needsCustomPlan(Query<T> query) {
    if (!(getDialect() instanceof DhisPostgresDialect)
        || !TransactionSynchronizationManager.hasResource(entityManager.getEntityManagerFactory())
        || UserSettings.getCurrentSettings().getUserDbLocale() == null) {
      return false;
    }
    Schema schema = schemaService.getSchema(query.getObjectType());
    return query.getFilters().stream().anyMatch(f -> supportsTranslatedNameFilter(schema, f));
  }

  private Dialect getDialect() {
    return entityManager
        .getEntityManagerFactory()
        .unwrap(SessionFactoryImplementor.class)
        .getJdbcServices()
        .getDialect();
  }

  /**
   * Sets {@code plan_cache_mode} to {@code force_custom_plan} for the session.
   *
   * @return the previous value, or null when it already was {@code force_custom_plan}
   */
  private static String forceCustomPlan(Connection connection) throws SQLException {
    String previous;
    try (Statement statement = connection.createStatement();
        ResultSet result = statement.executeQuery("select current_setting('plan_cache_mode')")) {
      result.next();
      previous = result.getString(1);
    }
    if (FORCE_CUSTOM_PLAN.equals(previous)) return null;
    setPlanCacheMode(connection, FORCE_CUSTOM_PLAN);
    return previous;
  }

  private static void restorePlanCacheMode(Session session, String previous) {
    try {
      session.doWork(connection -> setPlanCacheMode(connection, previous));
    } catch (RuntimeException ex) {
      // In an aborted transaction the rollback restores the setting; a broken connection is
      // discarded. Do not hide the query's own exception.
      log.warn("Could not restore plan_cache_mode to {}", previous, ex);
    }
  }

  private static void setPlanCacheMode(Connection connection, String mode) throws SQLException {
    try (PreparedStatement statement =
        connection.prepareStatement("select set_config('plan_cache_mode', ?, false)")) {
      statement.setString(1, mode);
      statement.execute();
    }
  }

  @Nonnull
  private <T extends IdentifiableObject> List<jakarta.persistence.criteria.Order> getOrders(
      Query<T> query, CriteriaBuilder builder, Root<T> root) {
    Schema schema = schemaService.getSchema(query.getObjectType());
    return query.getOrders().stream()
        .map(o -> getOrderPredicate(builder, root, schema, o))
        .toList();
  }

  private <T extends IdentifiableObject> jakarta.persistence.criteria.Order getOrderPredicate(
      CriteriaBuilder builder, Root<T> root, Schema schema, @Nonnull Order order) {

    Property property = resolveProperty(schema, order.getProperty());

    // Try to handle as display or translatable property
    jakarta.persistence.criteria.Order translatableOrder =
        tryGetTranslatableOrder(builder, root, schema, property, order);
    if (translatableOrder != null) {
      return translatableOrder;
    }

    // Fall back to regular property ordering
    return getRegularOrder(builder, root, property, order);
  }

  private Property resolveProperty(Schema schema, String propertyName) {
    Property property = schema.getProperty(propertyName);
    if (property == null) throw new IllegalArgumentException("No such property: " + propertyName);
    return property;
  }

  private <T extends IdentifiableObject> jakarta.persistence.criteria.Order tryGetTranslatableOrder(
      CriteriaBuilder builder, Root<T> root, Schema schema, Property property, Order order) {
    String propertyName = order.getProperty();

    if (propertyName.startsWith("display")) {
      return handleDisplayProperty(builder, root, schema, property, order);
    }

    if (property.canBeTranslated()) {
      return getTranslatableOrderJsonBPredicate(builder, root, property, order);
    }

    return null;
  }

  private <T extends IdentifiableObject> jakarta.persistence.criteria.Order handleDisplayProperty(
      CriteriaBuilder builder, Root<T> root, Schema schema, Property property, Order order) {
    String basePropertyName = Property.resolveTranslationBasePropertyName(order.getProperty());
    Property baseProperty = schema.getProperty(basePropertyName);

    if (baseProperty != null && baseProperty.canBeTranslated()) {
      return getTranslatableOrderJsonBPredicate(builder, root, baseProperty, order);
    }

    if (baseProperty != null) {
      return getRegularOrder(builder, root, baseProperty, order);
    }

    return getRegularOrder(builder, root, property, order);
  }

  private <T extends IdentifiableObject> jakarta.persistence.criteria.Order getRegularOrder(
      CriteriaBuilder builder, Root<T> root, Property property, Order order) {
    String fieldName = property.getFieldName();

    if (order.isIgnoreCase() && isPropertyTypeText(property)) {
      return order.isAscending()
          ? builder.asc(builder.lower(root.get(fieldName)))
          : builder.desc(builder.lower(root.get(fieldName)));
    }

    return order.isAscending()
        ? builder.asc(root.get(fieldName))
        : builder.desc(root.get(fieldName));
  }

  /**
   * Creates an order predicate for translatable properties (displayName, displayDescription,
   * displayShortName, etc.). These properties are derived from the translations JSONB column based
   * on the current user's locale, with the same expression as the displayName filter, so that the
   * sort order matches the values in the response.
   *
   * <p>displayFormName is an exception. Its getter falls back to the display name when the form
   * name is empty, while this order falls back to the form name column only.
   *
   * @param builder the criteria builder
   * @param root the root entity
   * @param property the property to order by
   * @param order the order specification
   * @param <T> the entity type
   * @return an order predicate that sorts by the display value
   */
  private <T extends IdentifiableObject>
      jakarta.persistence.criteria.Order getTranslatableOrderJsonBPredicate(
          CriteriaBuilder builder, Root<T> root, Property property, Order order) {
    String basePropertyName = Property.resolveTranslationBasePropertyName(property.getName());
    Expression<String> displayValue =
        getDisplayValue(builder, root, property.getTranslationKey(), basePropertyName);

    Expression<String> orderExpression =
        order.isIgnoreCase() ? builder.lower(displayValue) : displayValue;

    return order.isAscending() ? builder.asc(orderExpression) : builder.desc(orderExpression);
  }

  /**
   * Eagerly populates the store lookup once, at bean initialization. This runs single-threaded as
   * part of the Spring lifecycle, so concurrent callers of {@link #getStore} only ever read a
   * fully-populated map.
   *
   * <p>Previously the map was filled lazily on the first {@link #query} call with an unsynchronized
   * check-then-act over a plain {@code HashMap}. Under concurrent first use (e.g. parallel tracker
   * imports hitting a freshly-started instance) multiple threads could populate it at once and
   * corrupt the map, after which {@code getStore} returned {@code null} for classes that were
   * actually present and {@link #query} silently returned an empty result without querying the
   * database.
   */
  @PostConstruct
  private void initStoreMap() {
    for (IdentifiableObjectStore<?> store : hibernateGenericStores) {
      stores.put(store.getClazz(), store);
    }
  }

  @SuppressWarnings("unchecked")
  private <E extends IdentifiableObject> InternalHibernateGenericStore<E> getStore(Class<E> klass) {
    return (InternalHibernateGenericStore<E>) stores.get(klass);
  }

  private <Y> Predicate buildQueryFilters(
      CriteriaBuilder builder, Root<Y> root, Query<?> query, CriteriaQuery<?> criteriaQuery) {
    if (query.getFilters().isEmpty()) return builder.conjunction();

    Predicate rootJunction =
        switch (query.getRootJunctionType()) {
          case AND -> builder.conjunction();
          case OR -> builder.disjunction();
        };

    for (Filter filter : query.getFilters()) {
      Predicate p = buildFilter(builder, root, filter, query, criteriaQuery);
      if (p != null) rootJunction.getExpressions().add(p);
    }

    Set<String> aliases = new HashSet<>();
    query.getFilters().stream().flatMap(f -> aliases(f, query)).forEach(aliases::add);
    aliases.forEach(alias -> root.get(alias).alias(alias));
    return rootJunction;
  }

  private Stream<String> aliases(Filter filter, Query<?> query) {
    if (filter.isVirtual()) return Stream.empty();
    PropertyPath path = schemaService.getPropertyPath(query.getObjectType(), filter.getPath());
    if (path == null) return Stream.empty();
    if (isCollectionPredicate(query, filter, path)) return Stream.empty();
    return Stream.of(path.getAlias());
  }

  /**
   * Only root displayName LIKE/ILIKE has a computed SQL filtering implementation. It falls back to
   * the name column, while a category option combo without a stored name derives its name from its
   * category options.
   */
  public static boolean supportsTranslatedNameFilter(Schema schema, Filter filter) {
    if (!"displayName".equals(filter.getPath()) || !filter.isLike()) return false;
    if (schema.getKlass() == CategoryOptionCombo.class) return false;
    Property displayName = schema.getProperty("displayName");
    Property name = schema.getProperty("name");
    return displayName != null
        && displayName.isSimple()
        && name != null
        && name.isPersisted()
        && name.canBeTranslated()
        && "NAME".equals(name.getTranslationKey())
        && schema.hasPersistedProperty("translations");
  }

  private <Y> Expression<String> getDisplayName(CriteriaBuilder builder, Root<Y> root) {
    return getDisplayValue(builder, root, "NAME", "name");
  }

  /**
   * Returns the SQL expression of a translatable display property (for example {@code
   * displayName}): the first non-empty translation for the translation key and the current DB
   * locale, else the base property.
   */
  private <Y> Expression<String> getDisplayValue(
      CriteriaBuilder builder, Root<Y> root, String translationKey, String baseProperty) {
    Locale locale = UserSettings.getCurrentSettings().getUserDbLocale();
    if (locale == null) return root.get(baseProperty);
    return builder.function(
        JsonbFunctions.GET_DISPLAY_VALUE,
        String.class,
        root.get("translations"),
        root.get(baseProperty),
        builder.literal(translationPath(translationKey, locale)),
        builder.literal(locale.toString()));
  }

  private static String translationPath(String translationKey, Locale locale) {
    // Translation keys come from @Translatable annotations; reject anything that is not a plain
    // identifier before it enters the regex.
    if (!TRANSLATION_KEY.matcher(translationKey).matches()) {
      throw new IllegalArgumentException("Invalid translation key: " + translationKey);
    }
    // Locale validates every component as ASCII letters/digits. Only these validated components,
    // never the request string, enter the regex. Keep canonical language-only locales on equality.
    String language =
        switch (locale.language()) {
          case "id" -> "(id|in)";
          case "he" -> "(he|iw)";
          case "yi" -> "(yi|ji)";
          default -> locale.language();
        };
    String localeMatch = "@.locale == $locale";
    if (locale.region() != null || !language.equals(locale.language())) {
      String separator = "(-|_#?)";
      String pattern = language;
      if (locale.region() != null) {
        String region = locale.region();
        String script = locale.script();
        pattern +=
            separator
                + (script == null
                    ? region
                    : "(" + region + separator + script + "|" + script + separator + region + ")");
        // String.split in Locale.of discards trailing empty parts, including repeated separators.
        pattern += separator + "*";
      }
      localeMatch += " || @.locale like_regex \"^" + pattern + "$\"";
    }
    return "$[*] ? (@.property like_regex \"^"
        + translationKey
        + "$\" flag \"i\" && ("
        + localeMatch
        + ") && @.value != null && @.value != \"\")";
  }

  private <Y> Predicate buildFilter(
      CriteriaBuilder builder,
      Root<Y> root,
      Filter filter,
      Query<?> query,
      CriteriaQuery<?> criteriaQuery) {
    if (filter == null || filter.getOperator() == null) return null;
    if (!filter.isVirtual()) {
      Schema schema = schemaService.getSchema(query.getObjectType());
      if (supportsTranslatedNameFilter(schema, filter)) {
        return ((LikeOperator<?>) filter.getOperator())
            .getLiteralPredicate(builder, getDisplayName(builder, root));
      }
      PropertyPath path = schemaService.getPropertyPath(query.getObjectType(), filter.getPath());
      if (path == null) {
        return null;
      }

      if (isCollectionPredicate(query, filter, path)) {
        return getCollectionExistsPredicate(builder, root, criteriaQuery, query, filter, path);
      }

      return filter.getOperator().getPredicate(builder, root, path);
    }
    // handle special cases:
    if (filter.isIdentifiable()) return buildIdentifiableFilter(builder, root, filter, query);
    if (filter.isQuery()) return buildQueryFilter(builder, root, filter);
    throw new UnsupportedOperationException("Special filter is not implemented yet :/ " + filter);
  }

  /**
   * Whether the filter has the shape {@code collection.property}, a collection directly on the root
   * type followed by a simple property (e.g. {@code dataViewOrganisationUnits.path}), and can be
   * expressed as a correlated EXISTS. See {@link RootCollectionFilters}.
   */
  private boolean isCollectionPredicate(Query<?> query, Filter filter, PropertyPath path) {
    if (!query.allowsDbPredicate() || !filter.supportsDbPredicate() || !path.haveAlias()) {
      return false;
    }

    return rootCollectionFilters.itemType(query.getObjectType(), filter, path.getProperty())
        != null;
  }

  /**
   * Builds {@code EXISTS (select 1 from Root r join r.a join .. where r.id = root.id and <match>)}.
   * An {@code id} eq/in match is applied directly on the joined entity. Any other match is
   * delegated to the filter's operator, applied to a second root of the item type that is equated
   * with the joined entity, since operators build their predicates from a {@link Root}.
   */
  @SuppressWarnings({"rawtypes", "unchecked"})
  private <Y> Predicate getCollectionExistsPredicate(
      CriteriaBuilder builder,
      Root<Y> root,
      CriteriaQuery<?> criteriaQuery,
      Query<?> query,
      Filter filter,
      PropertyPath path) {
    Property terminal = path.getProperty();
    boolean idMatch = "id".equals(terminal.getName()) && filter.isIdentityMatch();

    Collection<?> values = filter.getOperator().getArgs();
    if (idMatch && values.isEmpty()) {
      return builder.disjunction();
    }

    var subquery = criteriaQuery.subquery(Integer.class);
    Root<?> subRoot = subquery.from((Class) query.getObjectType());

    From<?, ?> joined = subRoot;
    for (String alias : path.getAlias()) {
      joined = joined.join(alias);
    }

    Predicate match;
    if (idMatch) {
      String terminalField = path.getPath();
      terminalField = terminalField.substring(terminalField.lastIndexOf('.') + 1);
      match = joined.get(terminalField).in(values);
    } else {
      Class<?> itemType = rootCollectionFilters.itemType(query.getObjectType(), filter, terminal);
      Root<?> item = subquery.from((Class) itemType);
      match =
          builder.and(
              builder.equal(joined, item),
              filter.getOperator().getPredicate(builder, item, new PropertyPath(terminal, true)));
    }

    subquery.select(builder.literal(1));
    subquery.where(builder.equal(subRoot.get("id"), root.get("id")), match);

    return builder.exists(subquery);
  }

  private <Y> Predicate buildIdentifiableFilter(
      CriteriaBuilder builder, Root<Y> root, Filter filter, Query<?> query) {
    Predicate or = builder.disjunction();
    Operator<?> op = filter.getOperator();
    Function<String, Predicate> getPredicate =
        path ->
            op.getPredicate(
                builder, root, schemaService.getPropertyPath(query.getObjectType(), path));
    Consumer<Predicate> add =
        p -> {
          if (p != null) or.getExpressions().add(p);
        };
    add.accept(getPredicate.apply("id"));
    add.accept(getPredicate.apply("code"));
    add.accept(getPredicate.apply("name"));
    if (query.isShortNamePersisted()) add.accept(getPredicate.apply("shortName"));
    return or;
  }

  private <Y> Predicate buildQueryFilter(CriteriaBuilder builder, Root<Y> root, Filter filter) {
    String value = (String) filter.getOperator().getArgs().get(0);
    Predicate or = builder.disjunction();
    Consumer<Predicate> add =
        p -> {
          if (p != null) or.getExpressions().add(p);
        };
    add.accept(builder.equal(root.get("uid"), value));
    add.accept(builder.equal(root.get("code"), value));
    add.accept(
        stringPredicateIgnoreCase(
            builder, root.get("name"), value, JpaQueryUtils.StringSearchMode.ANYWHERE));
    return or;
  }
}
