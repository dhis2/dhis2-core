/*
 * Copyright (c) 2004-2022, University of Oslo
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
package org.hisp.dhis.user.hibernate;

import static com.google.common.base.Preconditions.checkNotNull;
import static java.lang.String.format;
import static java.time.ZoneId.systemDefault;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toMap;
import static org.hibernate.LockMode.PESSIMISTIC_WRITE;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.CriteriaUpdate;
import jakarta.persistence.criteria.Root;
import java.io.Serializable;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.LockOptions;
import org.hibernate.cache.spi.TimestampsCache;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.jpa.QueryHints;
import org.hibernate.query.NativeQuery;
import org.hibernate.query.Query;
import org.hisp.dhis.cache.QueryCacheManager;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.common.IdentifiableObjectUtils;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.common.UserOrgUnitType;
import org.hisp.dhis.common.hibernate.HibernateIdentifiableObjectStore;
import org.hisp.dhis.commons.util.SqlHelper;
import org.hisp.dhis.commons.util.TextUtils;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.query.Order;
import org.hisp.dhis.query.QueryUtils;
import org.hisp.dhis.schema.Property;
import org.hisp.dhis.schema.Schema;
import org.hisp.dhis.schema.SchemaService;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserAccountExpiryInfo;
import org.hisp.dhis.user.UserDetailsChangeCollector;
import org.hisp.dhis.user.UserGroup;
import org.hisp.dhis.user.UserInvitationStatus;
import org.hisp.dhis.user.UserMemberships;
import org.hisp.dhis.user.UserOrgUnitProperty;
import org.hisp.dhis.user.UserQueryParams;
import org.hisp.dhis.user.UserStore;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * @author Nguyen Hong Duc
 */
@Slf4j
@Repository("org.hisp.dhis.user.UserStore")
public class HibernateUserStore extends HibernateIdentifiableObjectStore<User>
    implements UserStore {
  public static final String DISABLED_COLUMN = "disabled";

  /** Named query cache region for {@link #getUserByUsername} results. */
  static final String USERNAME_QUERY_CACHE_REGION = "org.hisp.dhis.user.User.byUsername";

  private final QueryCacheManager queryCacheManager;

  private final SchemaService schemaService;

  private final UserDetailsChangeCollector userDetailsChangeCollector;

  public HibernateUserStore(
      EntityManager entityManager,
      JdbcTemplate jdbcTemplate,
      ApplicationEventPublisher publisher,
      AclService aclService,
      SchemaService schemaService,
      QueryCacheManager queryCacheManager,
      UserDetailsChangeCollector userDetailsChangeCollector) {

    super(entityManager, jdbcTemplate, publisher, User.class, aclService, true);

    checkNotNull(schemaService);
    checkNotNull(queryCacheManager);

    this.schemaService = schemaService;
    this.queryCacheManager = queryCacheManager;
    this.userDetailsChangeCollector = userDetailsChangeCollector;
  }

  @Override
  public void save(@Nonnull User user, boolean clearSharing) {
    super.save(user, clearSharing);

    aclService.invalidateCurrentUserGroupInfoCache(user.getUid());
  }

  @Override
  public List<User> getUsers(UserQueryParams params, @Nullable List<String> orders) {
    Query<?> userQuery = getUserQuery(params, orders, QueryMode.OBJECTS);
    return extractUserQueryUsers(userQuery.list());
  }

  @Override
  public List<User> getUsers(UserQueryParams params) {
    return getUsers(params, null);
  }

  @Override
  public List<User> getExpiringUsers(UserQueryParams params) {
    return extractUserQueryUsers(getUserQuery(params, null, QueryMode.OBJECTS).list());
  }

  @Override
  public List<UserAccountExpiryInfo> getExpiringUserAccounts(int inDays) {
    Date expiryLookAheadDate =
        Date.from(LocalDate.now().plusDays(inDays).atStartOfDay(systemDefault()).toInstant());
    String hql =
        "select new org.hisp.dhis.user.UserAccountExpiryInfo(u.username, u.email, u.accountExpiry) "
            + "from User u "
            + "where u.email is not null and u.disabled = false and u.accountExpiry <= :expiryLookAheadDate";
    return getSession()
        .createQuery(hql, UserAccountExpiryInfo.class)
        .setParameter("expiryLookAheadDate", expiryLookAheadDate)
        .list();
  }

  @Override
  public int getUserCount(UserQueryParams params) {
    Long count = (Long) getUserQuery(params, null, QueryMode.COUNT).uniqueResult();
    return count != null ? count.intValue() : 0;
  }

  @Override
  public List<UID> getUserIds(UserQueryParams params, @CheckForNull List<String> orders) {
    return getUserQuery(params, orders, QueryMode.IDS).stream()
        .map(id -> UID.of((String) id))
        .toList();
  }

  @Nonnull
  private List<User> extractUserQueryUsers(@Nonnull List<?> result) {
    if (result.isEmpty()) {
      return Collections.emptyList();
    }

    final List<User> users = new ArrayList<>(result.size());
    for (Object o : result) {
      if (o instanceof User) {
        users.add((User) o);
      } else if (o.getClass().isArray()) {
        users.add((User) ((Object[]) o)[0]);
      }
    }
    return users;
  }

  private enum QueryMode {
    OBJECTS,
    COUNT,
    IDS
  }

  private Query<?> getUserQuery(UserQueryParams params, List<String> orders, QueryMode mode) {
    SqlHelper hlp = new SqlHelper();

    List<Order> convertedOrder = null;
    String hql;
    Schema userSchema = schemaService.getSchema(User.class);

    boolean fetch = mode == QueryMode.OBJECTS;
    if (mode == QueryMode.COUNT) {
      hql = "select count(distinct u) ";
    } else if (mode == QueryMode.IDS) {
      hql = "select distinct u.uid ";
    } else {
      convertedOrder = Order.parse(orders);
      String order = createOrderHql(convertedOrder, false, userSchema);
      hql = "select distinct u";
      if (order != null) {
        hql += "," + order;
      }
      hql += " ";
    }

    hql += "from User u ";

    if (params.isPrefetchUserGroups() && fetch) {
      hql += "left join fetch u.groups g ";
    } else {
      hql += "left join u.groups g ";
    }

    if (!params.getOrganisationUnits().isEmpty()) {
      String opProperty =
          Map.of(
                  UserOrgUnitType.DATA_CAPTURE, "organisationUnits",
                  UserOrgUnitType.DATA_OUTPUT, "dataViewOrganisationUnits",
                  UserOrgUnitType.TEI_SEARCH, "teiSearchOrganisationUnits")
              .getOrDefault(params.getOrgUnitBoundary(), "organisationUnits");
      hql += "left join u." + opProperty + " ou ";

      if (params.isIncludeOrgUnitChildren()) {
        hql += hlp.whereAnd() + " (";

        for (OrganisationUnit ou : params.getOrganisationUnits()) {
          hql += format("ou.path like :ou%s or ", ou.getUid());
        }

        hql = TextUtils.removeLastOr(hql) + ")";
      } else {
        hql += hlp.whereAnd() + " ou.id in (:ouIds) ";
      }
    }

    if (params.hasUserGroups()) {
      hql += hlp.whereAnd() + " g.id in (:userGroupIds) ";
    }

    if (params.getDisabled() != null) {
      hql += hlp.whereAnd() + " u.disabled = :disabled ";
    }

    if (params.isNot2FA()) {
      hql += hlp.whereAnd() + " u.secret is null ";
    }

    if (params.getQuery() != null) {
      hql +=
          hlp.whereAnd()
              + " ("
              + "concat(lower(u.firstName),' ',lower(u.surname)) like :key "
              + "or lower(u.email) like :key "
              + "or lower(u.username) like :key) ";
    }

    if (params.getPhoneNumber() != null) {
      hql += hlp.whereAnd() + " u.phoneNumber = :phoneNumber ";
    }

    if (params.isCanManage() && params.getUserDetails() != null) {
      hql += hlp.whereAnd() + " g.id in (:ids) ";
    }

    if (params.isAuthSubset() && params.getUserDetails() != null) {
      hql +=
          hlp.whereAnd()
              + " not exists ("
              + "select uc2 from User uc2 "
              + "inner join uc2.userRoles ag2 "
              + "inner join ag2.authorities a "
              + "where uc2.id = u.id "
              + "and a not in (:auths) ) ";
    }

    // TODO handle users with no user roles

    if (params.isDisjointRoles() && params.getUserDetails() != null) {
      hql +=
          hlp.whereAnd()
              + " not exists ("
              + "select uc3 from User uc3 "
              + "inner join uc3.userRoles ag3 "
              + "where uc3.id = u.id "
              + "and ag3.id in (:roles) ) ";
    }

    if (params.getLastLogin() != null) {
      hql += hlp.whereAnd() + " u.lastLogin >= :lastLogin ";
    }

    if (params.getInactiveSince() != null) {
      hql += hlp.whereAnd() + " u.lastLogin < :inactiveSince ";
    }

    if (params.isNeverLoggedIn()) {
      hql += hlp.whereAnd() + " u.lastLogin is null ";
    }

    if (params.getPasswordLastUpdated() != null) {
      hql += hlp.whereAnd() + " u.passwordLastUpdated < :passwordLastUpdated ";
    }

    if (params.isSelfRegistered()) {
      hql += hlp.whereAnd() + " u.selfRegistered = true ";
    }

    // TODO(JB) shoundn't UserInvitationStatus.NONE match "u.invitation = false" and null mean no
    // filter at all?
    if (UserInvitationStatus.ALL.equals(params.getInvitationStatus())) {
      hql += hlp.whereAnd() + " u.invitation = true ";
    }

    if (UserInvitationStatus.EXPIRED.equals(params.getInvitationStatus())) {
      hql +=
          hlp.whereAnd()
              + " u.invitation = true "
              + "and u.restoreToken is not null "
              + "and u.restoreExpiry is not null "
              + "and u.restoreExpiry < current_timestamp() ";
    }

    if (fetch) {
      String orderExpression = createOrderHql(convertedOrder, true, userSchema);
      hql += "order by " + Objects.toString(orderExpression, "u.surname, u.firstName");
    }

    // ---------------------------------------------------------------------
    // Query parameters
    // ---------------------------------------------------------------------

    log.debug("User query HQL: '{}'", hql);

    Query<?> query = getQuery(hql);

    if (params.getQuery() != null) {
      query.setParameter("key", "%" + params.getQuery().toLowerCase() + "%");
    }

    if (params.getPhoneNumber() != null) {
      query.setParameter("phoneNumber", params.getPhoneNumber());
    }

    if (params.isCanManage() && params.getUserDetails() != null) {
      Collection<Long> managedGroups = params.getUserDetails().getManagedGroupLongIds();
      query.setParameterList("ids", managedGroups);
    }

    if (params.getDisabled() != null) {
      query.setParameter(DISABLED_COLUMN, params.getDisabled());
    }

    if (params.isAuthSubset() && params.getUserDetails() != null) {
      Set<String> auths = params.getUserDetails().getAllAuthorities();
      query.setParameterList("auths", auths);
    }

    if (params.isDisjointRoles() && params.getUserDetails() != null) {
      Collection<Long> roles = params.getUserDetails().getUserRoleLongIds();
      query.setParameterList("roles", roles);
    }

    if (params.getLastLogin() != null) {
      query.setParameter("lastLogin", params.getLastLogin());
    }

    if (params.getPasswordLastUpdated() != null) {
      query.setParameter("passwordLastUpdated", params.getPasswordLastUpdated());
    }

    if (params.getInactiveSince() != null) {
      query.setParameter("inactiveSince", params.getInactiveSince());
    }

    if (!params.getOrganisationUnits().isEmpty()) {
      if (params.isIncludeOrgUnitChildren()) {
        for (OrganisationUnit ou : params.getOrganisationUnits()) {
          query.setParameter(format("ou%s", ou.getUid()), "%/" + ou.getUid() + "%");
        }
      } else {
        Collection<Long> ouIds =
            IdentifiableObjectUtils.getIdentifiers(params.getOrganisationUnits());

        query.setParameterList("ouIds", ouIds);
      }
    }

    if (params.hasUserGroups()) {
      Collection<Long> userGroupIds =
          IdentifiableObjectUtils.getIdentifiers(params.getUserGroups());

      query.setParameterList("userGroupIds", userGroupIds);
    }

    if (fetch) {
      if (params.getFirst() != null) {
        query.setFirstResult(params.getFirst());
      }

      if (params.getMax() != null) {
        query.setMaxResults(params.getMax());
      }
    }

    setQueryCacheRegionName(query);

    return query;
  }

  private void setQueryCacheRegionName(Query<?> query) {
    if (query.isCacheable()) {
      query.setHint("org.hibernate.cacheable", true);
      query.setHint(
          "org.hibernate.cacheRegion",
          queryCacheManager.getQueryCacheRegionName(User.class, query));
    }
  }

  @Override
  public int getUserCount() {
    Query<Long> query = getTypedQuery("select count(*) from User");
    setQueryCacheRegionName(query);
    return query.uniqueResult().intValue();
  }

  @Override
  public User getUser(long id) {
    return getSession().get(User.class, id);
  }

  @Override
  public User getUserByUsername(String username) {
    return getUserByUsername(username, false);
  }

  @Override
  public User getUserByUsername(String username, boolean ignoreCase) {
    if (username == null) {
      return null;
    }

    String hql =
        ignoreCase
            ? "from User u where lower(u.username) = lower(:username)"
            : "from User u where u.username = :username";

    TypedQuery<User> typedQuery = entityManager.createQuery(hql, User.class);
    typedQuery.setParameter("username", username);
    typedQuery.setHint(QueryHints.HINT_CACHEABLE, true);
    typedQuery.setHint(QueryHints.HINT_CACHE_REGION, USERNAME_QUERY_CACHE_REGION);

    return QueryUtils.getSingleResult(typedQuery);
  }

  /**
   * Disables the users with a bulk update, which bypasses the Hibernate listeners, so the usernames
   * of the users to disable are read first and reported to the {@link UserDetailsChangeCollector}.
   * The update repeats the condition, so a user who logs in between both statements stays enabled
   * and is only marked as changed.
   */
  @Override
  public int disableUsersInactiveSince(Date inactiveSince) {
    List<String> usernames =
        getSession()
            .createQuery(
                "select u.username from User u where u.disabled = false and u.lastLogin <= :inactiveSince",
                String.class)
            .setParameter("inactiveSince", inactiveSince)
            .list();
    if (usernames.isEmpty()) {
      return 0;
    }
    CriteriaBuilder builder = getCriteriaBuilder();
    CriteriaUpdate<User> update = builder.createCriteriaUpdate(User.class);
    Root<User> user = update.from(User.class);
    update.where(
        builder.and(
            // just so we do not count rows already disabled
            builder.equal(user.get(DISABLED_COLUMN), false),
            builder.lessThanOrEqualTo(user.get("lastLogin"), inactiveSince)));
    update.set(DISABLED_COLUMN, true);
    int disabled = entityManager.createQuery(update).executeUpdate();
    userDetailsChangeCollector.usernamesChanged(usernames);
    return disabled;
  }

  @Override
  public Map<String, Optional<Locale>> findNotifiableUsersWithLastLoginBetween(Date from, Date to) {
    String hql =
        "select u.email, s.value "
            + "from User u "
            + "left outer join UserSetting s on u.id = s.user and s.name = 'keyUiLocale' "
            + "where u.email is not null and u.disabled = false and u.lastLogin >= :from and u.lastLogin < :to";
    return toLocaleMap(hql, from, to);
  }

  @Override
  public Map<String, Optional<Locale>> findNotifiableUsersWithPasswordLastUpdatedBetween(
      Date from, Date to) {
    String hql =
        "select u.email, s.value "
            + "from User u "
            + "left outer join UserSetting s on u.id = s.user and s.name = 'keyUiLocale' "
            + "where u.email is not null and u.disabled = false and u.passwordLastUpdated >= :from and u.passwordLastUpdated < :to";
    return toLocaleMap(hql, from, to);
  }

  private Map<String, Optional<Locale>> toLocaleMap(String hql, Date from, Date to) {
    return getSession()
        .createQuery(hql, Object[].class)
        .setParameter("from", from)
        .setParameter("to", to)
        .stream()
        .collect(
            toMap(
                (Object[] columns) -> (String) columns[0],
                (Object[] columns) -> Optional.ofNullable(toLocale(columns[1]))));
  }

  private static Locale toLocale(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof Locale l) {
      return l;
    }
    return Locale.of(value.toString());
  }

  @Override
  public Map<String, String> getActiveUserGroupUserEmailsByUsername(String userGroupId) {
    String sql =
        """
            select u.username, u.email from userinfo u
            where u.email is not null
            and u.disabled = false and u.userinfoid in (select m.userid from usergroup g inner join usergroupmembers m on m.usergroupid = g.usergroupid where g.uid = :group);
            """;
    NativeQuery<?> emailsByUsername =
        nativeSynchronizedQuery(sql)
            .addSynchronizedEntityClass(UserGroup.class)
            .setParameter("group", userGroupId);
    return emailsByUsername.stream()
        .collect(
            toMap(
                columns -> (String) ((Object[]) columns)[0],
                columns -> (String) ((Object[]) columns)[1]));
  }

  @Override
  @SuppressWarnings("unchecked")
  public String getDisplayName(String userUid) {
    String sql = "select concat(firstname, ' ', surname) from userinfo where uid =:uid";
    Query<String> query = nativeSynchronizedQuery(sql);
    query.setParameter("uid", userUid);
    return getSingleResult(query);
  }

  @Override
  @CheckForNull
  public User getUserByOpenId(@Nonnull String openId) {
    Query<User> query =
        getQuery(
            "from User u where u.disabled = false and u.openId = :openId order by coalesce(u.lastLogin,'0001-01-01') desc");
    query.setParameter("openId", openId);
    List<User> list = query.getResultList();
    return list.isEmpty() ? null : list.get(0);
  }

  @Override
  public User getUserByLdapId(String ldapId) {
    Query<User> query = getQuery("from User u where u.ldapId = :ldapId");
    query.setParameter("ldapId", ldapId);
    return query.uniqueResult();
  }

  @Override
  public User getUserByIdToken(String token) {
    Query<User> query = getQuery("from User u where u.idToken = :token");
    query.setParameter("token", token);
    return query.uniqueResult();
  }

  @Override
  public User getUserByUuid(UUID uuid) {
    Query<User> query = getQuery("from User u where u.uuid = :uuid");
    query.setParameter("uuid", uuid);
    return query.uniqueResult();
  }

  @Override
  public User getUserByEmail(String email) {
    Query<User> query = getQuery("from User u where u.email = :email");
    query.setParameter("email", email);
    List<User> list = query.getResultList();
    if (list.size() > 1) {
      // password, but that should be changed when we have verified emails implemented.
      log.warn("Multiple users found with email: {}", email);
      return null;
    }
    return list.isEmpty() ? null : list.get(0);
  }

  @Override
  public List<User> getHasAuthority(String authority) {
    String hql =
        "select distinct uc2 from User uc2 "
            + "inner join uc2.userRoles ag2 "
            + "inner join ag2.authorities a "
            + "where :authority in elements(a)";

    Query<User> query = getQuery(hql);
    query.setParameter("authority", authority);

    return query.getResultList();
  }

  @Override
  @Nonnull
  public List<User> getLinkedUserAccounts(@CheckForNull User currentUser) {
    if (currentUser == null || currentUser.getOpenId() == null) {
      return List.of();
    }

    Query<User> query = getQuery("from User u where u.openId = :openId order by u.username");
    query.setParameter("openId", currentUser.getOpenId());
    return query.getResultList();
  }

  @Override
  public List<User> getUserByUsernames(Collection<String> usernames) {
    if (usernames == null || usernames.isEmpty()) {
      return new ArrayList<>();
    }

    Query<User> query = getQuery("from User u where u.username in (:usernames) ");
    query.setParameter("usernames", usernames);

    return query.getResultList();
  }

  @Override
  public List<String> getUsernamesByUserRole(@Nonnull UID roleUid) {
    return getSession()
        .createQuery(
            "select u.username from User u join u.userRoles r where r.uid = :roleUid", String.class)
        .setParameter("roleUid", roleUid.getValue())
        .list();
  }

  @Override
  public List<String> getUsernamesByIds(@Nonnull Collection<Long> userIds) {
    if (userIds.isEmpty()) {
      return List.of();
    }
    return getSession()
        .createQuery("select u.username from User u where u.id in (:userIds)", String.class)
        .setParameter("userIds", userIds)
        .list();
  }

  @Override
  public List<String> getUsernamesByUserGroupIds(@Nonnull Collection<Long> userGroupIds) {
    if (userGroupIds.isEmpty()) {
      return List.of();
    }
    return getSession()
        .createQuery(
            "select distinct u.username from UserGroup g join g.members u where g.id in (:userGroupIds)",
            String.class)
        .setParameter("userGroupIds", userGroupIds)
        .list();
  }

  @Override
  @Nonnull
  public UserMemberships getMemberships(long userId) {
    // One round trip; the first column tells which kind of row it is.
    String sql =
        """
        select 1, g.usergroupid, g.uid, cast(null as varchar(255))
        from usergroupmembers m join usergroup g on g.usergroupid = m.usergroupid
        where m.userid = :userId
        union all
        select 2, r.userroleid, r.uid, cast(null as varchar(255))
        from userrolemembers m join userrole r on r.userroleid = m.userroleid
        where m.userid = :userId
        union all
        select 3, cast(null as bigint), cast(null as varchar(11)), a.authority
        from userrolemembers m join userroleauthorities a on a.userroleid = m.userroleid
        where m.userid = :userId
        union all
        select 4, cast(null as bigint), cast(null as varchar(11)), x.restriction
        from userrolemembers m join userrolerestrictions x on x.userroleid = m.userroleid
        where m.userid = :userId
        """;
    // Synchronized on the tables it reads: changes to them that are not flushed yet, for example
    // a new member in the same transaction, are flushed before the query.
    @SuppressWarnings("unchecked")
    List<Object[]> rows =
        nativeSynchronizedQuery(sql)
            .addSynchronizedQuerySpace("usergroupmembers")
            .addSynchronizedQuerySpace("usergroup")
            .addSynchronizedQuerySpace("userrolemembers")
            .addSynchronizedQuerySpace("userrole")
            .addSynchronizedQuerySpace("userroleauthorities")
            .addSynchronizedQuerySpace("userrolerestrictions")
            .setParameter("userId", userId)
            .list();
    Map<Long, String> userGroups = new HashMap<>();
    Map<Long, String> userRoles = new HashMap<>();
    Set<String> authorities = new HashSet<>();
    Set<String> restrictions = new HashSet<>();
    for (Object[] row : rows) {
      switch (((Number) row[0]).intValue()) {
        case 1 -> userGroups.put(((Number) row[1]).longValue(), (String) row[2]);
        case 2 -> userRoles.put(((Number) row[1]).longValue(), (String) row[2]);
        case 3 -> authorities.add((String) row[3]);
        default -> restrictions.add((String) row[3]);
      }
    }
    return new UserMemberships(userGroups, userRoles, authorities, restrictions);
  }

  @Override
  public List<String> getAllUsernames() {
    return getSession().createQuery("select u.username from User u", String.class).list();
  }

  @Override
  public void setActiveLinkedAccounts(
      @Nonnull String actingUsername, @Nonnull String activeUsername) {

    User actionUser = getUserByUsername(actingUsername);
    List<User> linkedUserAccounts = getLinkedUserAccounts(actionUser);
    if (linkedUserAccounts.stream().noneMatch(u -> u.getUsername().equals(activeUsername))) {
      throw new IllegalArgumentException(
          "User '%s' is not a linked account of user '%s'"
              .formatted(activeUsername, actingUsername));
    }

    Instant now = Instant.now();
    Instant oneHourAgo = now.minus(1, ChronoUnit.HOURS);
    Instant oneHourInTheFuture = now.plus(1, ChronoUnit.HOURS);
    for (User user : linkedUserAccounts) {
      updateLastLogin(
          user,
          user.getUsername().equals(activeUsername)
              ? Date.from(oneHourInTheFuture)
              : Date.from(oneHourAgo));
    }
  }

  @Override
  public void updateLastLogin(@Nonnull User user, @Nonnull Date lastLogin) {
    jdbcTemplate.update(
        "UPDATE userinfo SET lastlogin = ? WHERE userinfoid = ?", lastLogin, user.getId());
    // lastLogin is update="false", so this is not a change Hibernate writes, but an update of this
    // instance puts its in-memory state into the second-level cache after the commit
    user.setLastLogin(lastLogin);
    // Bypasses Hibernate on purpose (no lastUpdated bump, no audit, no cache invalidation
    // message), so do the local cache upkeep of an entity update ourselves. Other cluster nodes
    // keep their cached last login until their L2 entry expires, see
    // HibernateUserGroupStore#updateLastUpdated.
    getSession().getSessionFactory().getCache().evictEntityData(User.class, user.getId());
    invalidateUserQueryResults();
  }

  /**
   * Marks the user table as changed for the query cache, as Hibernate does for an entity update:
   * cached {@link User} query results are stale from now on, and again once the transaction
   * completed. Without this, a query that filters or orders by last login, such as {@link
   * #getUserByOpenId(String)}, keeps returning its old result until the cache entry expires.
   * Without a query cache there is nothing to invalidate (and no timestamps cache to do it with).
   *
   * <p>A native query with synchronized query spaces would invalidate too, but it also evicts every
   * cached {@link User} and every cached collection of users, on every login.
   */
  private void invalidateUserQueryResults() {
    SessionImplementor session = getSession().unwrap(SessionImplementor.class);
    SessionFactoryImplementor factory = session.getFactory();

    if (!factory.getSessionFactoryOptions().isQueryCacheEnabled()) {
      return;
    }

    Serializable[] userTables = factory.getMetamodel().entityPersister(User.class).getQuerySpaces();
    TimestampsCache timestampsCache = factory.getCache().getTimestampsCache();

    timestampsCache.preInvalidate(userTables, session);
    session
        .getActionQueue()
        .registerProcess(
            (success, completedSession) ->
                timestampsCache.invalidate(userTables, completedSession));
  }

  @Override
  public User getUserByEmailVerificationToken(String token) {
    Query<User> query =
        getSession()
            .createQuery("from User u where u.emailVerificationToken like :token", User.class);
    query.setParameter("token", token + "%");
    return query.uniqueResult();
  }

  @Override
  public User getUserByVerifiedEmail(String email) {
    Query<User> query =
        getSession().createQuery("from User u where u.verifiedEmail = :email", User.class);
    query.setParameter("email", email);
    return query.uniqueResult();
  }

  @Override
  public List<User> getUsersWithOrgUnit(
      @Nonnull UserOrgUnitProperty orgUnitProperty, @Nonnull Set<UID> uids) {
    return getQuery(
            """
            select distinct u from User u
            left join fetch u.%s ous
            where ous.uid in :uids
            """
                .formatted(orgUnitProperty.getValue()))
        .setParameter("uids", UID.toValueList(uids))
        .getResultList();
  }

  /**
   * Creates the HQL for {@code order by} clause. Since properties used in order by must also occur
   * in the select list this is also used to create that list.
   */
  @CheckForNull
  private static String createOrderHql(
      @CheckForNull List<Order> orders, boolean direction, Schema userSchema) {
    if (orders == null || orders.isEmpty()) {
      return null;
    }
    List<Order> persistedOrders =
        orders.stream().filter(o -> userSchema.getProperty(o.getProperty()).isPersisted()).toList();
    if (persistedOrders.isEmpty()) {
      return null;
    }
    return persistedOrders.stream()
        .map(
            o -> {
              String property = o.getProperty();
              Property p = userSchema.getProperty(property);
              boolean ignoreCase = o.isIgnoreCase() && String.class == p.getKlass();
              String order =
                  ignoreCase ? "lower(u.%s)".formatted(property) : "u.%s".formatted(property);
              if (!direction) {
                return order;
              }
              return o.isAscending() ? order + " asc" : order + " desc";
            })
        .collect(joining(","));
  }

  @Override
  public int updateCatDimensionConstraintsCategoryRefs(
      Set<Long> sourceCategoryIds, long targetCategoryId) {
    if (sourceCategoryIds == null || sourceCategoryIds.isEmpty()) return 0;

    String sql =
        """
        UPDATE users_catdimensionconstraints
        SET dataelementcategoryid = :targetCategoryId
        WHERE (userid, dataelementcategoryid) IN (
            SELECT DISTINCT ON (userid) userid, dataelementcategoryid
            FROM users_catdimensionconstraints
            WHERE dataelementcategoryid IN (:sourceCategoryIds)
            ORDER BY userid, dataelementcategoryid
        )
        """;
    return nativeSynchronizedQuery(sql)
        // users_catdimensionconstraints is the User.catDimensionConstraints collection table.
        // Collection regions are keyed by the collection's element entity, so Category is what
        // reaches that region, not the owning User.
        .addSynchronizedEntityClass(Category.class)
        .setParameter("targetCategoryId", targetCategoryId)
        .setParameter("sourceCategoryIds", sourceCategoryIds)
        .setLockOptions(new LockOptions(PESSIMISTIC_WRITE).setTimeOut(5000))
        .executeUpdate();
  }

  @Override
  public int deleteRemainingCatDimensionConstraints(Set<Long> sourceCategoryIds) {
    if (sourceCategoryIds == null || sourceCategoryIds.isEmpty()) return 0;

    String sql =
        """
        DELETE FROM users_catdimensionconstraints
        WHERE dataelementcategoryid IN (:sourceCategoryIds)
        """;
    return nativeSynchronizedQuery(sql)
        // see updateCatDimensionConstraintsCategoryRefs
        .addSynchronizedEntityClass(Category.class)
        .setParameter("sourceCategoryIds", sourceCategoryIds)
        .setLockOptions(new LockOptions(PESSIMISTIC_WRITE).setTimeOut(5000))
        .executeUpdate();
  }

  @Override
  public int deleteCatDimensionConstraintsWhenUserHasTarget(
      Set<Long> sourceCategoryIds, long targetCategoryId) {
    if (sourceCategoryIds == null || sourceCategoryIds.isEmpty()) return 0;

    String sql =
        """
        DELETE FROM users_catdimensionconstraints
        WHERE dataelementcategoryid IN (:sourceCategoryIds)
        AND userid IN (
            SELECT userid FROM users_catdimensionconstraints
            WHERE dataelementcategoryid = :targetCategoryId
        )
        """;
    return nativeSynchronizedQuery(sql)
        // see updateCatDimensionConstraintsCategoryRefs
        .addSynchronizedEntityClass(Category.class)
        .setParameter("targetCategoryId", targetCategoryId)
        .setParameter("sourceCategoryIds", sourceCategoryIds)
        .setLockOptions(new LockOptions(PESSIMISTIC_WRITE).setTimeOut(5000))
        .executeUpdate();
  }

  @Override
  public int insertUserCopy(
      @Nonnull UID sourceUid,
      @Nonnull UID newUid,
      @Nonnull UUID newUuid,
      @Nonnull String username,
      @Nonnull String encodedPassword,
      @Nonnull UID actingUserUid) {
    long newId =
        Objects.requireNonNull(
            jdbcTemplate.queryForObject("SELECT nextval('hibernate_sequence')", Long.class));
    long actingUserId =
        Objects.requireNonNull(
            jdbcTemplate.queryForObject(
                "SELECT userinfoid FROM userinfo WHERE uid = ?",
                Long.class,
                actingUserUid.getValue()));

    return jdbcTemplate.update(
        """
        INSERT INTO userinfo (
          userinfoid,
          surname, firstname, email, phonenumber, uid, code,
          lastupdated, lastcheckedinterpretations, jobtitle, introduction, gender,
          birthday, nationality, employer, education, interests, languages, created,
          welcomemessage, whatsapp, skype, facebookmessenger, telegram, twitter,
          avatar, attributevalues, dataviewmaxorgunitlevel, lastupdatedby, creatoruserid,
          username, password, secret, externalauth, openid, ldapid, passwordlastupdated,
          lastlogin, restoretoken, restoreexpiry, selfregistered, invitation, disabled,
          uuid, accountexpiry, idtoken, verifiedemail, emailverificationtoken, twofactortype)
        SELECT
          ?,
          surname, firstname, email, phonenumber,
          ?,
          NULL,
          now(),
          NULL,
          jobtitle, introduction, gender, birthday, nationality, employer,
          education, interests, languages,
          now(),
          welcomemessage, whatsapp, skype, facebookmessenger, telegram, twitter,
          avatar, attributevalues, dataviewmaxorgunitlevel,
          ?,
          ?,
          ?,
          ?,
          NULL,
          false,
          NULL,
          NULL,
          now(),
          NULL,
          NULL,
          NULL,
          selfregistered,
          false,
          disabled,
          ?,
          accountexpiry,
          NULL,
          NULL,
          NULL,
          'NOT_ENABLED'
        FROM userinfo
        WHERE uid = ?
        """,
        newId,
        newUid.getValue(),
        actingUserId,
        actingUserId,
        username,
        encodedPassword,
        newUuid,
        sourceUid.getValue());
  }

  @Override
  public void copyOrgUnitMemberships(@Nonnull UID sourceUserUid, @Nonnull UID targetUserUid) {
    jdbcTemplate.update(
        """
        INSERT INTO usermembership (userinfoid, organisationunitid)
        SELECT (SELECT userinfoid FROM userinfo WHERE uid = ?), m.organisationunitid
        FROM usermembership m
        WHERE m.userinfoid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
        AND NOT EXISTS (
          SELECT 1 FROM usermembership
          WHERE userinfoid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
          AND organisationunitid = m.organisationunitid
        )
        """,
        targetUserUid.getValue(),
        sourceUserUid.getValue(),
        targetUserUid.getValue());
    jdbcTemplate.update(
        """
        INSERT INTO userdatavieworgunits (userinfoid, organisationunitid)
        SELECT (SELECT userinfoid FROM userinfo WHERE uid = ?), m.organisationunitid
        FROM userdatavieworgunits m
        WHERE m.userinfoid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
        AND NOT EXISTS (
          SELECT 1 FROM userdatavieworgunits
          WHERE userinfoid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
          AND organisationunitid = m.organisationunitid
        )
        """,
        targetUserUid.getValue(),
        sourceUserUid.getValue(),
        targetUserUid.getValue());
    jdbcTemplate.update(
        """
        INSERT INTO userteisearchorgunits (userinfoid, organisationunitid)
        SELECT (SELECT userinfoid FROM userinfo WHERE uid = ?), m.organisationunitid
        FROM userteisearchorgunits m
        WHERE m.userinfoid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
        AND NOT EXISTS (
          SELECT 1 FROM userteisearchorgunits
          WHERE userinfoid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
          AND organisationunitid = m.organisationunitid
        )
        """,
        targetUserUid.getValue(),
        sourceUserUid.getValue(),
        targetUserUid.getValue());
  }

  @Override
  public void copyDimensionConstraints(@Nonnull UID sourceUserUid, @Nonnull UID targetUserUid) {
    jdbcTemplate.update(
        """
        INSERT INTO users_cogsdimensionconstraints (userid, categoryoptiongroupsetid)
        SELECT (SELECT userinfoid FROM userinfo WHERE uid = ?), m.categoryoptiongroupsetid
        FROM users_cogsdimensionconstraints m
        WHERE m.userid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
        AND NOT EXISTS (
          SELECT 1 FROM users_cogsdimensionconstraints
          WHERE userid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
          AND categoryoptiongroupsetid = m.categoryoptiongroupsetid
        )
        """,
        targetUserUid.getValue(),
        sourceUserUid.getValue(),
        targetUserUid.getValue());
    jdbcTemplate.update(
        """
        INSERT INTO users_catdimensionconstraints (userid, dataelementcategoryid)
        SELECT (SELECT userinfoid FROM userinfo WHERE uid = ?), m.dataelementcategoryid
        FROM users_catdimensionconstraints m
        WHERE m.userid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
        AND NOT EXISTS (
          SELECT 1 FROM users_catdimensionconstraints
          WHERE userid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
          AND dataelementcategoryid = m.dataelementcategoryid
        )
        """,
        targetUserUid.getValue(),
        sourceUserUid.getValue(),
        targetUserUid.getValue());
  }

  @Override
  public void removeAttributeValues(@Nonnull UID userUid, @Nonnull Collection<UID> attributeUids) {
    for (UID attrUid : attributeUids) {
      jdbcTemplate.update(
          "UPDATE userinfo SET attributevalues = attributevalues - ? WHERE uid = ?",
          attrUid.getValue(),
          userUid.getValue());
    }
  }

  @Override
  public List<Integer> getActiveUserCounts(List<Date> sinceDates) {
    if (sinceDates.isEmpty()) {
      return List.of();
    }
    StringBuilder sql = new StringBuilder("select ");
    for (int i = 0; i < sinceDates.size(); i++) {
      if (i > 0) {
        sql.append(", ");
      }
      sql.append("count(*) filter (where lastlogin >= ?) as c").append(i);
    }
    sql.append(" from userinfo");
    return jdbcTemplate.query(
        sql.toString(),
        ps -> {
          for (int i = 0; i < sinceDates.size(); i++) {
            ps.setTimestamp(i + 1, new java.sql.Timestamp(sinceDates.get(i).getTime()));
          }
        },
        rs -> {
          rs.next();
          List<Integer> counts = new ArrayList<>(sinceDates.size());
          for (int i = 0; i < sinceDates.size(); i++) {
            counts.add(rs.getInt(i + 1));
          }
          return counts;
        });
  }

  @Override
  public void clearUserQueryCache() {
    getSession().getSessionFactory().getCache().evictQueryRegion(USERNAME_QUERY_CACHE_REGION);
  }
}
