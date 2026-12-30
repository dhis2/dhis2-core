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
package org.hisp.dhis.query.planner;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.attribute.Attribute;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.query.Filter;
import org.hisp.dhis.query.JpaCriteriaQueryEngine;
import org.hisp.dhis.query.Junction;
import org.hisp.dhis.query.Order;
import org.hisp.dhis.query.Query;
import org.hisp.dhis.schema.Schema;
import org.hisp.dhis.schema.SchemaService;
import org.springframework.stereotype.Component;

/**
 * @author Morten Olav Hansen <mortenoh@gmail.com>
 */
@Component
@RequiredArgsConstructor
public class DefaultQueryPlanner implements QueryPlanner {

  private final SchemaService schemaService;
  private final RootCollectionFilters rootCollectionFilters;

  @Override
  public <T extends IdentifiableObject> QueryPlan<T> planQuery(Query<T> query) {
    autoFill(query);

    QueryPlan<T> plan = split(query);
    Query<T> memoryQuery = plan.memoryQuery();
    Query<T> dbQuery = plan.dbQuery();

    // Remaining in-memory filtering or ordering must happen before paging.
    if (!memoryQuery.isEmpty()) {
      dbQuery.setSkipPaging(true);
    } else {
      dbQuery.setFirstResult(query.getFirstResult());
      dbQuery.setMaxResults(query.getMaxResults());
      if (query.getMaxResults() < Integer.MAX_VALUE && hasTranslatedNameFilter(query)) {
        addIdOrder(dbQuery);
      }
    }

    return plan;
  }

  /**
   * Orders objects with equal order values by id. Many objects can have the same display name, and
   * each page is a separate SQL query. Without a unique order, pages can repeat or skip objects.
   */
  private void addIdOrder(Query<?> dbQuery) {
    if (dbQuery.getOrders().stream()
            .noneMatch(order -> "id".equals(order.getProperty()) && !order.isIgnoreCase())
        && schemaService.getSchema(dbQuery.getObjectType()).hasPersistedProperty("id")) {
      dbQuery.addOrder(Order.asc("id"));
    }
  }

  /** Modifies the query based on schema data */
  private void autoFill(Query<?> query) {
    Schema schema = schemaService.getSchema(query.getObjectType());
    if (query.isDefaultOrders()) {
      if (schema.hasPersistedProperty("name")) query.addOrder(Order.iasc("name"));
      if (schema.hasPersistedProperty("id")) query.addOrder(Order.asc("id"));
    }
    query.setShortNamePersisted(schema.hasPersistedProperty("shortName"));
  }

  private <T extends IdentifiableObject> void categorizeAliasedFilters(
      Query<T> query,
      Filter filter,
      Query<T> dbQuery,
      List<Filter> aliasedDbFilters,
      Set<String> distinctRootAliases) {
    PropertyPath path = schemaService.getPropertyPath(query.getObjectType(), filter.getPath());
    if (path != null && path.haveAlias()) {
      aliasedDbFilters.add(filter);
      distinctRootAliases.add(path.getAlias()[0]);
    } else {
      dbQuery.add(filter);
    }
  }

  private <T extends IdentifiableObject> QueryPlan<T> split(Query<T> query) {
    Query<T> memoryQuery = Query.copyOf(query);
    memoryQuery.getFilters().clear();
    Query<T> dbQuery = Query.emptyOf(query);

    List<Filter> aliasedDbFilters = new ArrayList<>();
    Set<String> distinctRootAliases = new HashSet<>();

    boolean orWithTranslatedName = isOrWithTranslatedName(query);

    for (Filter filter : query.getFilters()) {
      if (!isDbFilter(query, filter, orWithTranslatedName)) {
        memoryQuery.add(filter);
        continue;
      }

      if (filter.isVirtual() || isCollectionDbFilter(query, filter)) {
        // a collection filter is its own correlated EXISTS subquery with no join on the outer
        // root, so its alias does not count towards the distinct root aliases below
        dbQuery.add(filter);
        continue;
      }

      categorizeAliasedFilters(query, filter, dbQuery, aliasedDbFilters, distinctRootAliases);
    }

    // Handle aliased filters: if there are multiple distinct aliases, fall back to in-memory
    // to avoid potential issues with multiple implicit JPA joins
    if (distinctRootAliases.size() > 1) {
      memoryQuery.getFilters().addAll(aliasedDbFilters);
    } else {
      dbQuery.getFilters().addAll(aliasedDbFilters);
    }

    if (query.getRootJunctionType() == Junction.Type.OR
        && !memoryQuery.getFilters().isEmpty()
        && !dbQuery.getFilters().isEmpty()) {
      // OR with some filters DB some filters in-memory => all must be in-memory
      dbQuery.getFilters().clear();
      memoryQuery.getFilters().clear();
      memoryQuery.getFilters().addAll(query.getFilters());
    }

    Schema schema = schemaService.getSchema(query.getObjectType());
    boolean dbOrdering =
        query.getOrders().stream()
            .map(Order::getProperty)
            .map(schema::getProperty)
            .allMatch(
                p ->
                    p != null
                        && (p.isPersisted() || isDisplayProperty(p.getName()))
                        && p.isSimple());
    if (dbOrdering) {
      dbQuery.addOrders(query.getOrders());
      memoryQuery.clearOrders();
    }

    return new QueryPlan<>(dbQuery, memoryQuery);
  }

  /**
   * Returns whether a filter can be executed in the DB query plan.
   *
   * <p>Virtual filters are DB-eligible only for `identifiable` and `query`. Root displayName LIKE
   * filters are eligible when the engine implements their translated expression. Other regular
   * filters must resolve to persisted properties and not require in-memory alias traversal (for
   * example collection/embedded paths handled by {@code pathRequiresInMemoryFiltering(...)}).
   *
   * @param query query containing the filter
   * @param filter filter to evaluate
   * @param orWithTranslatedName whether the query combines a displayName filter by OR
   * @return {@code true} when the filter is DB-eligible, {@code false} otherwise
   */
  private boolean isDbFilter(Query<?> query, Filter filter, boolean orWithTranslatedName) {
    if (isTranslatedNameFilter(query, filter)) return true;
    if (orWithTranslatedName && !canJoinTranslatedNameOr(filter)) return false;
    if (filter.isVirtual()) return filter.isIdentifiable() || filter.isQuery();
    PropertyPath path = schemaService.getPropertyPath(query.getObjectType(), filter.getPath());
    if (path == null || !path.isPersisted()) return false;
    if (Attribute.ObjectType.isValidType(path.getPath())) return false;

    if (path.haveAlias()) {
      if (isCollectionDbFilter(query, filter)) {
        return true;
      }
      if (pathRequiresInMemoryFiltering(query.getObjectType(), path.getAlias())) {
        return false;
      }
      return path.getProperty().isSimple();
    }
    return true;
  }

  private boolean isOrWithTranslatedName(Query<?> query) {
    return query.getRootJunctionType() == Junction.Type.OR && hasTranslatedNameFilter(query);
  }

  private boolean hasTranslatedNameFilter(Query<?> query) {
    return query.getFilters().stream().anyMatch(filter -> isTranslatedNameFilter(query, filter));
  }

  private boolean isTranslatedNameFilter(Query<?> query, Filter filter) {
    return JpaCriteriaQueryEngine.supportsTranslatedNameFilter(
        schemaService.getSchema(query.getObjectType()), filter);
  }

  /**
   * Returns whether another filter can run in SQL when it is combined by OR with a displayName
   * filter.
   *
   * <p>One filter that needs the in-memory engine keeps the whole OR in memory. SQL and the
   * in-memory engine can match different objects, for example for null, LIKE wildcards, letter case
   * or objects without a relationship. Only filters that match the same objects in both are
   * accepted, so that running displayName in SQL does not change the result of the other filters.
   */
  private static boolean canJoinTranslatedNameOr(Filter filter) {
    return filter.isIdentityMatch()
        && ("id".equals(filter.getPath()) || "code".equals(filter.getPath()));
  }

  private boolean isCollectionDbFilter(Query<?> query, Filter filter) {
    if (filter.isVirtual() || !query.allowsDbPredicate() || !filter.supportsDbPredicate()) {
      return false;
    }
    PropertyPath path = schemaService.getPropertyPath(query.getObjectType(), filter.getPath());
    if (path == null || !path.haveAlias()) return false;

    return rootCollectionFilters.itemType(query.getObjectType(), filter, path.getProperty())
        != null;
  }

  /**
   * Returns whether an aliased path should remain in in-memory filtering.
   *
   * <p>This includes:
   *
   * <ul>
   *   <li>Collection paths - require JOINs which our simple get() chaining doesn't support
   *   <li>Embedded object paths - JPA navigation through embedded objects followed by relationships
   *       can be problematic
   * </ul>
   *
   * <p>This planner step is conservative: collection and embedded-object traversals are treated as
   * in-memory here, except for collection filters explicitly marked as DB-eligible by {@code
   * isCollectionDbFilter(...)}.
   */
  private boolean pathRequiresInMemoryFiltering(Class<?> klass, String[] aliases) {
    Schema schema = schemaService.getSchema(klass);
    for (String alias : aliases) {
      var property = schema.getProperty(alias);
      if (property == null) return true; // Unknown property, fall back to in-memory
      if (property.isCollection()) return true;
      if (property.isEmbeddedObject()) return true;
      // Navigate to next schema for non-collection relationships
      schema = schemaService.getSchema(property.getKlass());
    }
    return false;
  }

  private boolean isDisplayProperty(String propertyName) {
    return propertyName != null && propertyName.startsWith("display");
  }
}
