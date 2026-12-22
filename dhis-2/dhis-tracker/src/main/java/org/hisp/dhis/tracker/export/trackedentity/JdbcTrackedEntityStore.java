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
package org.hisp.dhis.tracker.export.trackedentity;

import static java.util.Map.entry;
import static org.hisp.dhis.common.IdentifiableObjectUtils.getIdentifiers;
import static org.hisp.dhis.system.util.SqlUtils.quote;
import static org.hisp.dhis.tracker.acl.TrackerPermissionTokens.getTokens;
import static org.hisp.dhis.tracker.acl.TrackerPermissionTokens.isReadRestricted;
import static org.hisp.dhis.tracker.export.FilterJdbcPredicate.addPredicates;
import static org.hisp.dhis.tracker.export.JdbcAttributeOptionComboUid.READABLE_AOCS;
import static org.hisp.dhis.tracker.export.JdbcAttributeOptionComboUid.readableCondition;
import static org.hisp.dhis.tracker.export.OrgUnitQueryBuilder.buildOrgUnitModeClause;
import static org.hisp.dhis.tracker.export.OrgUnitQueryBuilder.buildOwnershipClause;
import static org.hisp.dhis.user.CurrentUserUtil.getCurrentUserDetails;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nonnull;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.attribute.AttributeValues;
import org.hisp.dhis.common.AssignedUserSelectionMode;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.commons.util.SqlHelper;
import org.hisp.dhis.event.EventStatus;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.security.acl.AccessControlStore;
import org.hisp.dhis.security.acl.DataReadableAocs;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.hisp.dhis.trackedentity.TrackedEntityType;
import org.hisp.dhis.tracker.Page;
import org.hisp.dhis.tracker.PageParams;
import org.hisp.dhis.tracker.export.Geometries;
import org.hisp.dhis.tracker.export.Order;
import org.hisp.dhis.tracker.export.OrderJdbcClause;
import org.hisp.dhis.tracker.export.UserInfoSnapshots;
import org.hisp.dhis.tracker.export.timeout.TrackerExportTimeoutConfig;
import org.hisp.dhis.tracker.model.TrackedEntity;
import org.hisp.dhis.user.UserDetails;
import org.hisp.dhis.util.DateUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

@Component("org.hisp.dhis.tracker.export.trackedentity.TrackedEntityStore")
@RequiredArgsConstructor
class JdbcTrackedEntityStore {

  private static final String MAIN_QUERY_ALIAS = "te";

  private static final String ENROLLMENT_ALIAS = "en";

  private static final String DEFAULT_ORDER = MAIN_QUERY_ALIAS + ".trackedentityid desc";

  private static final String PK_COLUMN = MAIN_QUERY_ALIAS + ".trackedentityid";

  private static final String ENROLLMENT_DATE_ALIAS = "en_enrollmentdate";

  private static final String ENROLLMENT_DATE_KEY = "enrollment.enrollmentDate";

  private static final String EVENT_ALIAS = "ev";

  private static final String INVALID_ORDER_FIELD_MESSAGE =
      "Cannot order by '%s'. Supported are tracked entity attributes and fields '%s'.";

  /** Columns for {@link #getTrackedEntityCount}, which only counts the subquery rows. */
  private static final String COUNT_BASE_SELECT = "select te.trackedentityid, te.uid";

  /**
   * Joins the subquery result back to {@code trackedentity} and its type and org unit to fetch the
   * wide columns. Applied after LIMIT/OFFSET so they are only read for the rows being returned.
   */
  // language=SQL
  private static final String HYDRATION_JOINS =
      """
      join trackedentity te_data on te_data.trackedentityid = te.trackedentityid \
      join trackedentitytype tet on te_data.trackedentitytypeid = tet.trackedentitytypeid \
      join organisationunit te_ou on te_data.organisationunitid = te_ou.organisationunitid""";

  /**
   * The wide columns themselves, selected from the tables {@link #HYDRATION_JOINS} brings in. The
   * {@code readpermission} column is only added when granular access control is enabled.
   */
  // language=SQL
  private static final String HYDRATION_COLUMNS =
      """
      te.trackedentityid, te.uid as te_uid, te_data.created, te_data.createdatclient, \
      te_data.createdbyuserinfo, te_data.lastupdated, te_data.lastupdatedatclient, \
      te_data.lastupdatedbyuserinfo, te_data.inactive, te_data.deleted, \
      te_data.potentialduplicate, ST_AsBinary(te_data.geometry) as geometry, \
      tet.trackedentitytypeid as tet_id, tet.uid as tet_uid, tet.code as tet_code, \
      tet.name as tet_name, tet.attributevalues as tet_attributevalues, \
      tet.allowauditlog as tet_allowauditlog, tet.enablechangelog as tet_enablechangelog, \
      te_ou.uid as ou_uid, te_ou.code as ou_code, te_ou.name as ou_name, \
      te_ou.path as ou_path, te_ou.attributevalues as ou_attributevalues""";

  /**
   * Tracked entities can be ordered by given fields which correspond to fields on {@link
   * TrackedEntity}. Maps fields to DB columns.
   */
  private static final Map<String, String> ORDERABLE_FIELDS =
      Map.ofEntries(
          entry("uid", "uid"),
          entry("created", "created"),
          entry("createdAtClient", "createdatclient"),
          entry("lastUpdated", "lastupdated"),
          entry("lastUpdatedAtClient", "lastupdatedatclient"),
          entry(ENROLLMENT_DATE_KEY, ENROLLMENT_DATE_ALIAS),
          entry("inactive", "inactive"));

  private final SystemSettingsProvider settingsProvider;

  private final AccessControlStore accessControlStore;

  private final DhisConfigurationProvider config;

  /** Export reads. Enforces the tracker export deadline. */
  @Qualifier(TrackerExportTimeoutConfig.TRACKER_EXPORT_JDBC_TEMPLATE)
  private final NamedParameterJdbcTemplate namedParameterJdbcTemplate;

  /**
   * The sync timestamp write. Kept on the primary template: it is a write, called by the data sync
   * job rather than by any export endpoint, so it must not be bounded by an export deadline.
   */
  @Qualifier("namedParameterJdbcTemplate")
  private final NamedParameterJdbcTemplate writeJdbcTemplate;

  public List<TrackedEntity> getTrackedEntities(TrackedEntityQueryParams params) {
    // A te which is not enrolled can only be accessed by a user that is able to enroll it into a
    // tracker program. Return an empty result if there are no tracker programs or the user does
    // not have access to one.
    if (!params.hasEnrolledInTrackerProgram() && params.getAccessibleTrackerPrograms().isEmpty()) {
      return List.of();
    }

    validateMaxTeLimit(params);

    boolean granularAccessEnabled = isGranularAccessEnabled();
    final MapSqlParameterSource sqlParameters = new MapSqlParameterSource();
    String sql = getQuery(params, null, sqlParameters, granularAccessEnabled);
    return query(sql, sqlParameters, granularAccessEnabled);
  }

  public Page<TrackedEntity> getTrackedEntities(
      TrackedEntityQueryParams params, PageParams pageParams) {
    // A te which is not enrolled can only be accessed by a user that is able to enroll it into a
    // tracker program. Return an empty result if there are no tracker programs or the user does
    // not have access to one.
    if (!params.hasEnrolledInTrackerProgram() && params.getAccessibleTrackerPrograms().isEmpty()) {
      return Page.empty();
    }

    validateMaxTeLimit(params);

    boolean granularAccessEnabled = isGranularAccessEnabled();
    MapSqlParameterSource sqlParameters = new MapSqlParameterSource();
    String sql = getQuery(params, pageParams, sqlParameters, granularAccessEnabled);
    return new Page<>(
        query(sql, sqlParameters, granularAccessEnabled),
        pageParams,
        () -> getTrackedEntityCount(params));
  }

  /**
   * Maps the hydrated rows. The id is carried on the returned {@link TrackedEntity} so the
   * remaining fetches (attributes, enrollments, program owners) can key off it without a second
   * query for the ids.
   */
  private List<TrackedEntity> query(
      String sql, MapSqlParameterSource sqlParameters, boolean granularAccessEnabled) {
    List<TrackedEntity> trackedEntities = new ArrayList<>();
    namedParameterJdbcTemplate.query(
        sql,
        sqlParameters,
        rs -> {
          trackedEntities.add(mapTrackedEntity(rs, granularAccessEnabled));
        });
    return trackedEntities;
  }

  private boolean isGranularAccessEnabled() {
    return config.isEnabled(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED);
  }

  private static TrackedEntity mapTrackedEntity(ResultSet rs, boolean granularAccessEnabled)
      throws SQLException {
    TrackedEntity te = new TrackedEntity();
    te.setId(rs.getLong("trackedentityid"));
    te.setUid(rs.getString("te_uid"));

    TrackedEntityType trackedEntityType = new TrackedEntityType();
    trackedEntityType.setId(rs.getLong("tet_id"));
    trackedEntityType.setUid(rs.getString("tet_uid"));
    trackedEntityType.setCode(rs.getString("tet_code"));
    trackedEntityType.setName(rs.getString("tet_name"));
    trackedEntityType.setAttributeValues(AttributeValues.of(rs.getString("tet_attributevalues")));
    trackedEntityType.setAllowAuditLog(rs.getBoolean("tet_allowauditlog"));
    trackedEntityType.setEnableChangeLog(rs.getBoolean("tet_enablechangelog"));
    te.setTrackedEntityType(trackedEntityType);

    OrganisationUnit orgUnit = new OrganisationUnit();
    orgUnit.setUid(rs.getString("ou_uid"));
    orgUnit.setCode(rs.getString("ou_code"));
    orgUnit.setName(rs.getString("ou_name"));
    orgUnit.setPath(rs.getString("ou_path"));
    orgUnit.setAttributeValues(AttributeValues.of(rs.getString("ou_attributevalues")));
    te.setOrganisationUnit(orgUnit);

    te.setCreated(rs.getTimestamp("created"));
    te.setCreatedAtClient(rs.getTimestamp("createdatclient"));
    te.setCreatedByUserInfo(UserInfoSnapshots.fromJson(rs.getString("createdbyuserinfo")));
    te.setLastUpdated(rs.getTimestamp("lastupdated"));
    te.setLastUpdatedAtClient(rs.getTimestamp("lastupdatedatclient"));
    te.setLastUpdatedByUserInfo(UserInfoSnapshots.fromJson(rs.getString("lastupdatedbyuserinfo")));
    te.setInactive(rs.getBoolean("inactive"));
    te.setDeleted(rs.getBoolean("deleted"));
    te.setPotentialDuplicate(rs.getBoolean("potentialduplicate"));
    te.setGeometry(Geometries.fromWkb(rs.getBytes("geometry")));
    if (granularAccessEnabled) {
      Array readPermission = rs.getArray("readpermission");
      te.setReadPermission(
          readPermission == null ? new String[0] : (String[]) readPermission.getArray());
    } else {
      // read permission has no effect when granular access is disabled, so it is not selected
      te.setReadPermission(null);
    }

    return te;
  }

  private void validateMaxTeLimit(TrackedEntityQueryParams params) {
    if (!params.getQuerySearchScope().outsideCaptureScope()) {
      return;
    }

    int maxTeLimit = getMaxTeLimit(params);
    if (maxTeLimit > 0 && getTrackedEntityCountWithMaxLimit(params) > maxTeLimit) {
      throw new IllegalQueryException("maxteicountreached");
    }
  }

  public Set<String> getOrderableFields() {
    return ORDERABLE_FIELDS.keySet();
  }

  public void updateTrackedEntitiesSyncTimestamp(Set<UID> trackedEntities, Date lastSynchronized) {
    if (trackedEntities.isEmpty()) {
      return;
    }

    String sql =
        """
                      UPDATE trackedentity SET lastsynchronized = :lastSynchronized WHERE uid IN (:uids)
                      """;

    MapSqlParameterSource parameters =
        new MapSqlParameterSource()
            .addValue("lastSynchronized", new java.sql.Timestamp(lastSynchronized.getTime()))
            .addValue("uids", trackedEntities.stream().map(UID::toString).toList());

    writeJdbcTemplate.update(sql, parameters);
  }

  public Long getTrackedEntityCount(TrackedEntityQueryParams params) {
    // A te which is not enrolled can only be accessed by a user that is able to enroll it into a
    // tracker program. Return an empty result if there are no tracker programs or the user does
    // not have access to one.
    if (!params.hasEnrolledInTrackerProgram() && params.getAccessibleTrackerPrograms().isEmpty()) {
      return 0L;
    }

    final MapSqlParameterSource sqlParameters = new MapSqlParameterSource();
    String sql = getCountQuery(params, sqlParameters);
    return namedParameterJdbcTemplate.queryForObject(sql, sqlParameters, Long.class);
  }

  private int getTrackedEntityCountWithMaxLimit(TrackedEntityQueryParams params) {
    // A te which is not enrolled can only be accessed by a user that is able to enroll it into a
    // tracker program. Return an empty result if there are no tracker programs or the user does
    // not have access to one.
    if (!params.hasEnrolledInTrackerProgram() && params.getAccessibleTrackerPrograms().isEmpty()) {
      return 0;
    }

    MapSqlParameterSource sqlParameters = new MapSqlParameterSource();
    String sql = getCountQueryWithMaxTrackedEntityLimit(params, sqlParameters);
    Integer count = namedParameterJdbcTemplate.queryForObject(sql, sqlParameters, Integer.class);
    return count != null ? count : 0;
  }

  /**
   * Generates the TE query. The query shape is:
   *
   * <pre>{@code
   * select te.trackedentityid, te.uid, te_data.*, tet.*, te_ou.*  -- outer select (wide columns)
   * from (
   *   select [distinct [on (...)]] te.trackedentityid, ...    -- subquery select (narrow)
   *   from trackedentity te                                   -- subquery from
   *   [inner join program p ...]                              -- subquery joins
   *   [inner|left join trackedentityprogramowner po ...]
   *   inner join organisationunit ou ...
   *   [inner join enrollment en ...]
   *   [inner|left join trackedentityattributevalue ...]
   *   [where ...]                                             -- subquery where
   *   [order by ...]                                          -- subquery order
   *   [limit ... offset ...]                                  -- subquery limit
   * ) te
   * join trackedentity te_data on ...                         -- hydration joins
   * join trackedentitytype tet on ...
   * join organisationunit te_ou on ...
   * order by te....                                           -- outer order (alias qualified)
   * [limit ... offset ...]                                    -- outer limit (DISTINCT ON only)
   * }</pre>
   */
  private String getQuery(
      TrackedEntityQueryParams params,
      PageParams pageParams,
      MapSqlParameterSource sqlParameters,
      boolean granularAccessEnabled) {
    // The subquery narrows to the page's rows; the wide columns are then joined on so they are
    // only read for those rows and stay out of the subquery's DISTINCT. Order-by columns remain
    // in the subquery's select list, so the outer ORDER BY can still see them.
    StringBuilder sql = new StringBuilder("select ");
    sql.append(HYDRATION_COLUMNS);
    if (granularAccessEnabled) {
      sql.append(", te_data.readpermission");
    }
    sql.append(" from (");
    addSubqueryBody(sql, sqlParameters, params);
    sql.append(" ");
    if (needsDistinctOnForEnrolledAt(params)) {
      addDistinctOnOrderBy(sql, params);
    } else {
      addSubqueryOrderBy(sql, params);
      sql.append(" ");
      addLimitAndOffset(sql, pageParams);
    }
    sql.append(") ").append(MAIN_QUERY_ALIAS).append(" ");
    sql.append(HYDRATION_JOINS).append(" ");
    addOuterOrderBy(sql, params);
    // LIMIT must be in outer query for DISTINCT ON (applied after final ORDER BY)
    if (needsDistinctOnForEnrolledAt(params)) {
      sql.append(" ");
      addLimitAndOffset(sql, pageParams);
    }
    return sql.toString();
  }

  /** Wraps the TE ID query in a count, ignoring order and limit. */
  private String getCountQuery(
      TrackedEntityQueryParams params, MapSqlParameterSource sqlParameters) {
    StringBuilder sql = new StringBuilder("select count(trackedentityid) from (");
    addOuterSelect(sql, params);
    sql.append(" from (");
    addSubqueryBody(sql, sqlParameters, params);
    sql.append(") ").append(MAIN_QUERY_ALIAS).append(" ");
    sql.append(") tecount");
    return sql.toString();
  }

  /** Like {@link #getCountQuery} but caps results at the program/TET max TE limit. */
  private String getCountQueryWithMaxTrackedEntityLimit(
      TrackedEntityQueryParams params, MapSqlParameterSource sqlParameters) {
    StringBuilder sql = new StringBuilder("select count(trackedentityid) from (");
    addOuterSelect(sql, params);
    sql.append(" from (");
    addSubqueryBody(sql, sqlParameters, params);
    sql.append(") ").append(MAIN_QUERY_ALIAS).append(" ");
    sql.append("limit ").append(getMaxTeLimit(params) + 1);
    sql.append(" ) tecount");
    return sql.toString();
  }

  private void addOuterSelect(StringBuilder sql, TrackedEntityQueryParams params) {
    sql.append(COUNT_BASE_SELECT);
    if (isOrderingByEnrolledAt(params)) {
      sql.append(", ").append(ENROLLMENT_DATE_ALIAS);
    }
  }

  /** Builds the subquery SELECT, FROM, JOINs and WHERE. No ORDER BY or LIMIT. */
  private void addSubqueryBody(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    addSubquerySelect(sql, params);
    sql.append(" from trackedentity ").append(MAIN_QUERY_ALIAS).append(" ");
    addSubqueryJoins(sql, sqlParameters, params);
    addSubqueryWhere(sql, sqlParameters, params);
  }

  private void addSubqueryJoins(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    addJoinOnProgram(sql, sqlParameters, params);
    sql.append(" ");
    addJoinOnProgramOwner(sql, sqlParameters, params);
    sql.append(" ");
    addJoinOnOrgUnit(sql, sqlParameters, params);
    sql.append(" ");
    addJoinOnEnrollment(sql, sqlParameters, params);
    sql.append(" ");
    addJoinOnAttributes(sql, params);
    sql.append(" ");
  }

  private void addSubqueryWhere(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    SqlHelper sqlHelper = new SqlHelper(true);
    addAttributeFilterConditions(sql, sqlParameters, params, sqlHelper);
    addTrackedEntityConditions(sql, sqlParameters, params, sqlHelper);
    addReadPermissionCondition(sql, sqlParameters, sqlHelper);
    addEnrollmentAndEventExistsCondition(sql, sqlParameters, params, sqlHelper);
  }

  /**
   * Adds ORDER BY for DISTINCT ON queries. DISTINCT ON requires ORDER BY to start with the DISTINCT
   * columns (trackedentityid), followed by the enrollment date in the requested direction.
   */
  private void addDistinctOnOrderBy(StringBuilder sql, TrackedEntityQueryParams params) {
    sql.append("order by te.trackedentityid, ")
        .append(ENROLLMENT_ALIAS)
        .append(".enrollmentdate ")
        .append(getEnrolledAtOrder(params).getDirection().name());
  }

  /**
   * Adds the SELECT for the inner subquery. By default SELECTs only trackedentityid (the PK) and
   * uid to avoid expensive DISTINCT comparisons on all columns. When ORDER BY is used, those
   * columns must also be in the SELECT list because PostgreSQL requires it for SELECT DISTINCT.
   * Adding them does not affect deduplication since the PK already guarantees uniqueness.
   *
   * <p>The column names here must stay in sync with {@link #addJoinOnAttributes(StringBuilder,
   * TrackedEntityQueryParams)}, {@link #addJoinOnEnrollment(StringBuilder, MapSqlParameterSource,
   * TrackedEntityQueryParams)} and {@link #addOrderBy(StringBuilder, TrackedEntityQueryParams,
   * String)}.
   */
  private void addSubquerySelect(StringBuilder sql, TrackedEntityQueryParams params) {
    if (needsDistinctOnForEnrolledAt(params)) {
      // When ordering by enrolledAt and multiple enrollments per TE are possible,
      // use DISTINCT ON to pick one enrollment per TE.
      sql.append("select distinct on (te.trackedentityid) te.trackedentityid");
    } else if (isOrderingByEnrolledAt(params) || params.hasEnrolledInTrackerProgram()) {
      // No DISTINCT needed: either the program has onlyEnrollOnce=true (at most one enrollment
      // per TE, so the enrollment JOIN cannot produce duplicates) or
      // trackedentityprogramowner's unique index on (trackedentityid, programid) guarantees
      // one row per TE via EXISTS (addEnrollmentAndEventExistsCondition).
      sql.append("select te.trackedentityid");
    } else {
      // Without a program, the left join on trackedentityprogramowner can produce
      // multiple rows per TE (one per program enrollment). DISTINCT is needed.
      sql.append("select distinct te.trackedentityid");
    }

    // TE columns needed by the outer query
    sql.append(", te.uid");

    // Add order-by columns so they are available for ORDER BY (required for DISTINCT)
    for (Order order : params.getOrder()) {
      if (order.getField() instanceof String field) {
        if (!ORDERABLE_FIELDS.containsKey(field)) {
          throw new IllegalArgumentException(
              String.format(
                  INVALID_ORDER_FIELD_MESSAGE,
                  field,
                  String.join(", ", ORDERABLE_FIELDS.keySet().stream().sorted().toList())));
        }

        if (ENROLLMENT_DATE_KEY.equals(field)) {
          sql.append(", ")
              .append(ENROLLMENT_ALIAS)
              .append(".enrollmentdate as ")
              .append(ENROLLMENT_DATE_ALIAS);
        } else if (!"uid".equals(field)) {
          // TE column needed in SELECT for DISTINCT ORDER BY. uid is already selected above;
          // selecting it twice would make the outer query's te.uid reference ambiguous.
          sql.append(", te.").append(ORDERABLE_FIELDS.get(field));
        }
      } else if (order.getField() instanceof TrackedEntityAttribute tea) {
        sql.append(", ")
            .append(quote(tea.getUid()))
            .append(".value as ")
            .append(quote(tea.getUid()));
      } else {
        throw new IllegalArgumentException(
            String.format(
                INVALID_ORDER_FIELD_MESSAGE,
                order.getField(),
                String.join(", ", ORDERABLE_FIELDS.keySet().stream().sorted().toList())));
      }
    }
  }

  private void addJoinOnProgram(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    if (params.hasEnrolledInTrackerProgram()) {
      return;
    }

    sql.append("inner join program p on p.trackedentitytypeid = te.trackedentitytypeid");
    sql.append(" and p.programid in (:accessiblePrograms)");
    sqlParameters.addValue(
        "accessiblePrograms", getIdentifiers(params.getAccessibleTrackerPrograms()));
  }

  private void addJoinOnProgramOwner(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    if (params.hasEnrolledInTrackerProgram()) {
      sql.append(
          """
          inner join trackedentityprogramowner po \
           on po.programid = :enrolledInTrackerProgram\
           and po.trackedentityid = te.trackedentityid""");
      sqlParameters.addValue(
          "enrolledInTrackerProgram", params.getEnrolledInTrackerProgram().getId());
      return;
    }

    sql.append(
        """
        left join trackedentityprogramowner po \
        on po.trackedentityid = te.trackedentityid \
        and p.programid = po.programid""");
  }

  /**
   * Adds an INNER JOIN for organisation units.
   *
   * <p>If a program is specified, the join is based on program ownership (po). If no program is
   * specified, the join is based either on program ownership or the tracked entity's registering
   * unit.
   *
   * <p>The specific JOIN conditions depend on the {@code ouMode}:
   *
   * <ul>
   *   <li>{@code DESCENDANTS} – matches organisation units using the org unit's PATH
   *   <li>{@code CHILDREN} – matches the org unit's PATH or any of its immediate children
   *   <li>{@code SELECTED} – matches the specified org unit UID directly
   *   <li>{@code ALL} – no org unit constraints are applied
   * </ul>
   *
   * <p>If the org unit mode is not {@code ALL} the method also ensures that the tracked entity
   * owner falls within the appropriate access scope (either search or capture). This validation,
   * besides making sure the user has ownership access to the te, also covers the case where the org
   * unit is {@code ACCESSIBLE} or {@code CAPTURE}.
   */
  private void addJoinOnOrgUnit(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    String orgUnitTableAlias = "ou";

    sql.append("inner join organisationunit ");
    sql.append(orgUnitTableAlias);
    sql.append(" on ou.organisationunitid = ");
    if (params.hasEnrolledInTrackerProgram()) {
      sql.append("po.organisationunitid ");
    } else {
      sql.append("coalesce(po.organisationunitid, te.organisationunitid) ");
    }

    if (params.hasOrganisationUnits()) {
      buildOrgUnitModeClause(
          sql,
          sqlParameters,
          params.getOrgUnits(),
          params.getOrgUnitMode(),
          orgUnitTableAlias,
          "and ");
    }

    if (params.hasEnrolledInTrackerProgram()) {
      buildOwnershipClause(
          sql,
          sqlParameters,
          params.getEnrolledInTrackerProgram(),
          params.getQuerySearchScope(),
          orgUnitTableAlias,
          MAIN_QUERY_ALIAS,
          () -> "and ");
    } else {
      buildOwnershipClause(
          sql,
          sqlParameters,
          params.getOrgUnitMode(),
          "p",
          orgUnitTableAlias,
          MAIN_QUERY_ALIAS,
          () -> "and ");
    }
  }

  /**
   * Adds an INNER JOIN on enrollments when ordering by {@code enrolledAt}.
   *
   * <p>Query strategy depends on enrollment usage:
   *
   * <ul>
   *   <li>No enrollment filters, no order by enrolledAt: no enrollment table needed
   *   <li>Enrollment filters, no order by enrolledAt: EXISTS subquery via {@link
   *       #addEnrollmentAndEventExistsCondition} (short-circuits, avoids duplicates)
   *   <li>Order by enrolledAt: JOIN with DISTINCT ON (this method)
   * </ul>
   *
   * <p>When ordering by enrolledAt, filters must be in the JOIN (not EXISTS) to ensure ordering
   * uses a matching enrollment. A TE can have multiple enrollments, so DISTINCT ON
   * (te.trackedentityid) picks one row per TE. DISTINCT ON requires ORDER BY to start with the
   * DISTINCT columns, so inner query must order by (trackedentityid, enrollmentdate) - not the
   * user's requested order. Outer query applies the user's order (enrollmentdate), so LIMIT must be
   * in outer query (after final ORDER BY).
   *
   * <p>Potential optimization: using DISTINCT ON (te.uid) instead would allow LIMIT in inner query
   * when user orders by (uid, enrolledAt), since inner ORDER BY would match. But users rarely order
   * by uid,enrolledAt together, so not worth the added complexity.
   */
  private void addJoinOnEnrollment(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    if (!isOrderingByEnrolledAt(params)) {
      return;
    }
    if (!params.hasEnrolledInTrackerProgram()) {
      throw new IllegalArgumentException(
          "Program is required when ordering by enrollment.enrollmentDate");
    }

    sql.append("inner join enrollment ")
        .append(ENROLLMENT_ALIAS)
        .append(" on ")
        .append(ENROLLMENT_ALIAS)
        .append(".trackedentityid = te.trackedentityid");

    sql.append(" and ").append(ENROLLMENT_ALIAS).append(".programid = :enrolledInTrackerProgram");
    sqlParameters.addValue(
        "enrolledInTrackerProgram", params.getEnrolledInTrackerProgram().getId());

    addEnrollmentFilterConditions(sql, sqlParameters, params);
    if (params.hasFilterForEvents()) {
      sql.append(" and exists (");
      addEventExistsForEnrollmentJoin(sql, sqlParameters, params);
      sql.append(")");
    }
  }

  /** Appends enrollment filter conditions to SQL. Used by both JOIN and EXISTS paths. */
  private void addEnrollmentFilterConditions(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    if (params.hasEnrollmentStatus()) {
      sql.append(" and ").append(ENROLLMENT_ALIAS).append(".status = :enrollmentStatus");
      sqlParameters.addValue("enrollmentStatus", params.getEnrollmentStatus().name());
    }
    if (params.hasFollowUp()) {
      sql.append(" and ").append(ENROLLMENT_ALIAS).append(".followup = :followUp");
      sqlParameters.addValue("followUp", params.getFollowUp());
    }
    if (params.hasProgramEnrollmentStartDate()) {
      sql.append(" and ")
          .append(ENROLLMENT_ALIAS)
          .append(".enrollmentdate >= :enrollmentStartDate");
      sqlParameters.addValue(
          "enrollmentStartDate", timestampParameter(params.getProgramEnrollmentStartDate()));
    }
    if (params.hasProgramEnrollmentEndDate()) {
      sql.append(" and ").append(ENROLLMENT_ALIAS).append(".enrollmentdate <= :enrollmentEndDate");
      sqlParameters.addValue(
          "enrollmentEndDate", timestampParameter(params.getProgramEnrollmentEndDate()));
    }
    if (params.hasProgramIncidentStartDate()) {
      sql.append(" and ").append(ENROLLMENT_ALIAS).append(".occurreddate >= :occurredStartDate");
      sqlParameters.addValue(
          "occurredStartDate", timestampParameter(params.getProgramIncidentStartDate()));
    }
    if (params.hasProgramIncidentEndDate()) {
      sql.append(" and ").append(ENROLLMENT_ALIAS).append(".occurreddate <= :occurredEndDate");
      sqlParameters.addValue(
          "occurredEndDate", timestampParameter(params.getProgramIncidentEndDate()));
    }
    if (!params.isIncludeDeleted()) {
      sql.append(" and ").append(ENROLLMENT_ALIAS).append(".deleted is false ");
    }

    addEnrollmentAttributeOptionComboCondition(sql, sqlParameters);
  }

  /**
   * Restricts enrollments to those of attribute option combos the user may read data of, as the
   * enrollment and event exports do ({@link
   * AccessControlStore#getDataReadableAttributeOptionCombos}).
   */
  private void addEnrollmentAttributeOptionComboCondition(
      StringBuilder sql, MapSqlParameterSource sqlParameters) {
    if (!sqlParameters.hasValue(READABLE_AOCS)) {
      // on the export template, so the lookup is bounded by the export deadline
      DataReadableAocs readable =
          accessControlStore.getDataReadableAttributeOptionCombos(
              namedParameterJdbcTemplate, getCurrentUserDetails(), null);
      if (readable.isUnrestricted()) {
        return;
      }
      sqlParameters.addValue(READABLE_AOCS, readable.ids());
    }
    sql.append(" and ").append(readableCondition(ENROLLMENT_ALIAS + ".attributeoptioncomboid"));
  }

  /**
   * Adds an EXISTS subquery for event filters to be used in the enrollment JOIN condition. This
   * ensures we only consider enrollments that have matching events when ordering by enrolledAt.
   */
  private void addEventExistsForEnrollmentJoin(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    sql.append("select 1 from trackerevent ")
        .append(EVENT_ALIAS)
        .append(" where ")
        .append(EVENT_ALIAS)
        .append(".enrollmentid = ")
        .append(ENROLLMENT_ALIAS)
        .append(".enrollmentid");

    addEventFilterConditions(sql, sqlParameters, params);
  }

  /** Appends event date range condition to SQL. Reusable across EXISTS subquery and JOIN paths. */
  private void addEventDateRangeCondition(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    String dateColumn =
        EVENT_ALIAS
            + "."
            + switch (params.getEventStatus()) {
              case COMPLETED, VISITED, ACTIVE -> "occurreddate";
              case SCHEDULE, OVERDUE, SKIPPED -> "scheduleddate";
            };
    sql.append(dateColumn)
        .append(" >= :eventStartDate and ")
        .append(dateColumn)
        .append(" <= :eventEndDate");
    sqlParameters.addValue("eventStartDate", timestampParameter(params.getEventStartDate()));
    sqlParameters.addValue("eventEndDate", timestampParameter(params.getEventEndDate()));
  }

  /** Appends event status condition to SQL. Reusable across EXISTS subquery and JOIN paths. */
  private void addEventStatusCondition(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    if (params.isEventStatus(EventStatus.COMPLETED)) {
      sql.append(EVENT_ALIAS).append(".status = :eventStatus");
      sqlParameters.addValue("eventStatus", EventStatus.COMPLETED.name());
    } else if (params.isEventStatus(EventStatus.VISITED)
        || params.isEventStatus(EventStatus.ACTIVE)) {
      sql.append(EVENT_ALIAS).append(".status = :eventStatus");
      sqlParameters.addValue("eventStatus", EventStatus.ACTIVE.name());
    } else if (params.isEventStatus(EventStatus.SKIPPED)) {
      sql.append(EVENT_ALIAS).append(".status = :eventStatus");
      sqlParameters.addValue("eventStatus", EventStatus.SKIPPED.name());
    } else if (params.isEventStatus(EventStatus.SCHEDULE)) {
      sql.append(EVENT_ALIAS)
          .append(".status != :skippedStatus")
          .append(" and ")
          .append(EVENT_ALIAS)
          .append(".occurreddate is null and date(now()) <= date(")
          .append(EVENT_ALIAS)
          .append(".scheduleddate)");
      sqlParameters.addValue("skippedStatus", EventStatus.SKIPPED.name());
    } else if (params.isEventStatus(EventStatus.OVERDUE)) {
      sql.append(EVENT_ALIAS)
          .append(".status != :skippedStatus")
          .append(" and ")
          .append(EVENT_ALIAS)
          .append(".occurreddate is null and date(now()) > date(")
          .append(EVENT_ALIAS)
          .append(".scheduleddate)");
      sqlParameters.addValue("skippedStatus", EventStatus.SKIPPED.name());
    }
  }

  /**
   * Adds joins on tracked entity attribute values for filtering and sorting. Attributes with
   * non-null filters use INNER JOIN (the WHERE clause eliminates NULLs anyway), which lets the
   * planner use the join as a filter. Order-only attributes and attributes with a {@code null}
   * operator filter use LEFT JOIN to preserve rows without a value.
   *
   * <p>Attribute filtering is handled in {@link #addAttributeFilterConditions(StringBuilder,
   * MapSqlParameterSource, TrackedEntityQueryParams, SqlHelper)}.
   */
  private void addJoinOnAttributes(StringBuilder sql, TrackedEntityQueryParams params) {
    for (TrackedEntityAttribute attribute : params.getInnerJoinAttributes()) {
      addAttributeJoin(sql, "inner", attribute);
    }
    for (TrackedEntityAttribute attribute : params.getLeftJoinAttributes()) {
      addAttributeJoin(sql, "left", attribute);
    }
  }

  private void addAttributeJoin(
      StringBuilder sql, String joinType, TrackedEntityAttribute attribute) {
    String col = quote(attribute.getUid());
    sql.append(" ")
        .append(joinType)
        .append(" join trackedentityattributevalue as ")
        .append(col)
        .append(" on ")
        .append(col)
        .append(".trackedentityid = te.trackedentityid and ")
        .append(col)
        .append(".trackedentityattributeid = ")
        .append(attribute.getId())
        .append(" ");
  }

  /** Adds the WHERE-clause conditions related to the user provided filters. */
  private void addAttributeFilterConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParameters,
      TrackedEntityQueryParams params,
      SqlHelper hlp) {
    if (params.getFilters().isEmpty()) {
      return;
    }

    sql.append(hlp.whereAnd());
    addPredicates(sql, sqlParameters, params.getFilters());
    sql.append(" ");
  }

  /** Adds the WHERE-clause conditions related to tracked entities. */
  private void addTrackedEntityConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParameters,
      TrackedEntityQueryParams params,
      SqlHelper whereAnd) {
    if (params.hasTrackedEntities()) {
      sql.append(whereAnd.whereAnd()).append("te.uid IN (:trackedEntities) ");
      sqlParameters.addValue("trackedEntities", UID.toValueSet(params.getTrackedEntities()));
    }

    if (params.hasTrackedEntityType()) {
      sql.append(whereAnd.whereAnd()).append("te.trackedentitytypeid = :trackedEntityTypeId ");
      sqlParameters.addValue("trackedEntityTypeId", params.getTrackedEntityType().getId());
    } else if (params.hasEnrolledInTrackerProgram()) {
      sql.append(whereAnd.whereAnd()).append("te.trackedentitytypeid = :trackedEntityTypeId ");
      sqlParameters.addValue(
          "trackedEntityTypeId",
          params.getEnrolledInTrackerProgram().getTrackedEntityType().getId());
    } else {
      sql.append(whereAnd.whereAnd()).append("te.trackedentitytypeid in (:trackedEntityTypeIds) ");
      sqlParameters.addValue(
          "trackedEntityTypeIds", getIdentifiers(params.getTrackedEntityTypes()));
    }

    if (params.hasLastUpdatedDuration()) {
      sql.append(whereAnd.whereAnd()).append(" te.lastupdated >= :lastUpdatedDuration ");
      sqlParameters.addValue(
          "lastUpdatedDuration",
          timestampParameter(DateUtils.nowMinusDuration(params.getLastUpdatedDuration())));
    } else {
      if (params.hasLastUpdatedStartDate()) {
        sql.append(whereAnd.whereAnd()).append(" te.lastupdated >= :lastUpdatedStartDate ");
        sqlParameters.addValue(
            "lastUpdatedStartDate", timestampParameter(params.getLastUpdatedStartDate()));
      }
      if (params.hasLastUpdatedEndDate()) {
        sql.append(whereAnd.whereAnd()).append(" te.lastupdated <= :lastUpdatedEndDate ");
        sqlParameters.addValue(
            "lastUpdatedEndDate", timestampParameter(params.getLastUpdatedEndDate()));
      }
    }

    if (params.isSynchronizationQuery()) {
      sql.append(whereAnd.whereAnd()).append(" te.lastupdated >= te.lastsynchronized ");

      if (params.getSkipChangedBefore() != null && params.getSkipChangedBefore().getTime() != 0L) {
        sql.append(" AND te.lastupdated >= :skipChangedBefore ");
        sqlParameters.addValue(
            "skipChangedBefore", timestampParameter(params.getSkipChangedBefore()));
      }
    }

    if (!params.isIncludeDeleted()) {
      sql.append(whereAnd.whereAnd()).append("te.deleted is false ");
    }

    if (params.hasPotentialDuplicateFilter()) {
      sql.append(whereAnd.whereAnd()).append("te.potentialduplicate = :potentialDuplicate ");
      sqlParameters.addValue("potentialDuplicate", params.getPotentialDuplicate());
    }
  }

  /**
   * Restricts the result to tracked entities the user was granted read permission to, if granular
   * access control of tracker data is enabled. The overlap ({@code &&}) of the {@code
   * readpermission} array with the user's tokens can use the GIN index on {@code readpermission}.
   */
  private void addReadPermissionCondition(
      StringBuilder sql, MapSqlParameterSource sqlParameters, SqlHelper whereAnd) {
    UserDetails user = getCurrentUserDetails();
    if (isReadRestricted(user, config)) {
      sql.append(whereAnd.whereAnd())
          .append("te.readpermission && array[:readPermissionTokens]::text[] ");
      sqlParameters.addValue("readPermissionTokens", getTokens(user));
    }
  }

  /**
   * Adds an EXISTS condition for enrollment (and event if specified). The EXIST will allow us to
   * filter by enrollments with a low overhead. This condition only applies when a program is
   * specified.
   *
   * <p>When ordering by enrolledAt, the enrollment JOIN already includes all filters, so this
   * EXISTS is skipped to avoid redundant checks.
   */
  private void addEnrollmentAndEventExistsCondition(
      StringBuilder sql,
      MapSqlParameterSource sqlParameters,
      TrackedEntityQueryParams params,
      SqlHelper whereAnd) {
    if (!params.hasEnrolledInTrackerProgram()) {
      return;
    }
    // When ordering by enrolledAt, the enrollment JOIN already includes all filters
    if (isOrderingByEnrolledAt(params)) {
      return;
    }

    sql.append(whereAnd.whereAnd())
        .append("exists (")
        .append("select 1 ")
        .append("from enrollment en ");

    if (params.hasFilterForEvents()) {
      sql.append("inner join trackerevent ")
          .append(EVENT_ALIAS)
          .append(" on ")
          .append(EVENT_ALIAS)
          .append(".enrollmentid = en.enrollmentid");
      addEventFilterConditions(sql, sqlParameters, params);
      sql.append(" ");
    }

    sql.append(
        "where en.trackedentityid = te.trackedentityid and en.programid = :enrolledInTrackerProgram");
    sqlParameters.addValue(
        "enrolledInTrackerProgram", params.getEnrolledInTrackerProgram().getId());

    addEnrollmentFilterConditions(sql, sqlParameters, params);

    sql.append(")");
  }

  /**
   * Appends event filter conditions as {@code " and ..."} fragments. Used by both the EXISTS
   * subquery path ({@link #addEnrollmentAndEventExistsCondition}) and the enrollment JOIN path
   * ({@link #addEventExistsForEnrollmentJoin}).
   */
  private void addEventFilterConditions(
      StringBuilder sql, MapSqlParameterSource sqlParameters, TrackedEntityQueryParams params) {
    if (params.hasEventStatus()) {
      sql.append(" and ");
      addEventDateRangeCondition(sql, sqlParameters, params);
      sql.append(" and ");
      addEventStatusCondition(sql, sqlParameters, params);
    }

    if (params.hasProgramStage()) {
      sql.append(" and ").append(EVENT_ALIAS).append(".programstageid = :programStageId");
      sqlParameters.addValue("programStageId", params.getProgramStage().getId());
    }

    if (AssignedUserSelectionMode.NONE == params.getAssignedUserQueryParam().getMode()) {
      sql.append(" and ").append(EVENT_ALIAS).append(".assigneduserid is null");
    }

    if (AssignedUserSelectionMode.ANY == params.getAssignedUserQueryParam().getMode()) {
      sql.append(" and ").append(EVENT_ALIAS).append(".assigneduserid is not null");
    }

    if (params.getAssignedUserQueryParam().hasAssignedUsers()) {
      Set<UID> assignedUsers = params.getAssignedUserQueryParam().getAssignedUsers();
      sql.append(" and ").append(EVENT_ALIAS);
      if (assignedUsers.size() == 1) {
        // Use = for a single user so PostgreSQL can use the assigneduserid index
        sql.append(
            ".assigneduserid = (select userinfoid from userinfo where uid = :assignedUserUid)");
        sqlParameters.addValue("assignedUserUid", assignedUsers.iterator().next().getValue());
      } else {
        sql.append(
            ".assigneduserid in (select userinfoid from userinfo where uid in (:assignedUserUids))");
        sqlParameters.addValue("assignedUserUids", UID.toValueSet(assignedUsers));
      }
    }

    if (!params.isIncludeDeleted()) {
      sql.append(" and ").append(EVENT_ALIAS).append(".deleted is false");
    }
  }

  /**
   * Adds the subquery ORDER BY, which gets the right tracked entities before LIMIT. Columns are
   * left unqualified: {@code enrollment.enrollmentDate} and attribute orders resolve to aliases
   * defined in the subquery's own select list, which cannot be qualified with the table alias.
   */
  private void addSubqueryOrderBy(StringBuilder sql, TrackedEntityQueryParams params) {
    addOrderBy(sql, params, "");
  }

  /**
   * Adds the outer ORDER BY, which returns the results in the requested order. Columns are
   * qualified with the subquery alias because {@link #HYDRATION_JOINS} brings in tables carrying
   * the same column names, which would otherwise make the reference ambiguous.
   */
  private void addOuterOrderBy(StringBuilder sql, TrackedEntityQueryParams params) {
    addOrderBy(sql, params, MAIN_QUERY_ALIAS + ".");
  }

  /** Adds the ORDER BY clause, prefixing each resolved column with {@code prefix}. */
  private void addOrderBy(StringBuilder sql, TrackedEntityQueryParams params, String prefix) {
    List<OrderJdbcClause.SqlOrder> orderFields = new ArrayList<>();
    for (Order order : params.getOrder()) {
      if (order.getField() instanceof String field) {
        if (!ORDERABLE_FIELDS.containsKey(field)) {
          throw new IllegalArgumentException(
              String.format(
                  INVALID_ORDER_FIELD_MESSAGE,
                  field,
                  String.join(", ", ORDERABLE_FIELDS.keySet().stream().sorted().toList())));
        }

        orderFields.add(OrderJdbcClause.SqlOrder.of(prefix + ORDERABLE_FIELDS.get(field), order));
      } else if (order.getField() instanceof TrackedEntityAttribute tea) {
        orderFields.add(OrderJdbcClause.SqlOrder.of(prefix + quote(tea.getUid()), order));
      } else {
        throw new IllegalArgumentException(
            String.format(
                INVALID_ORDER_FIELD_MESSAGE,
                order.getField(),
                String.join(", ", ORDERABLE_FIELDS.keySet().stream().sorted().toList())));
      }
    }

    sql.append(OrderJdbcClause.of(orderFields, DEFAULT_ORDER, PK_COLUMN));
  }

  /**
   * Adds the LIMIT and OFFSET clause. Normally placed in the subquery so outer joins have fewer
   * rows to consider. For DISTINCT ON queries the LIMIT is placed in the outer query instead (see
   * {@link #getQuery}).
   *
   * <p>If page parameters are set, uses page size and offset. The validation in {@link
   * TrackedEntityOperationParamsMapper} guarantees the page size is within the system limit.
   * Otherwise, falls back to the system-wide max TE limit.
   */
  private void addLimitAndOffset(StringBuilder sql, PageParams pageParams) {
    int systemMaxLimit = settingsProvider.getCurrentSettings().getTrackedEntityMaxLimit();

    if (pageParams != null) {
      sql.append("limit ")
          .append(pageParams.getPageSize() + 1) // get extra te to determine if there is a nextPage
          .append(" offset ")
          .append(pageParams.getOffset());
    } else if (systemMaxLimit > 0) {
      sql.append("limit ").append(systemMaxLimit);
    }
  }

  /** Returns the maximum te retrieval limit. 0 no limit. */
  private int getMaxTeLimit(TrackedEntityQueryParams params) {
    if (params.hasTrackedEntityType()) {
      return params.getTrackedEntityType().getMaxTeiCountToReturn();
    } else if (params.hasEnrolledInTrackerProgram()) {
      return params.getEnrolledInTrackerProgram().getMaxTeiCountToReturn();
    }

    return 0;
  }

  @Nonnull
  private static SqlParameterValue timestampParameter(Date date) {
    return new SqlParameterValue(Types.TIMESTAMP, date);
  }

  /** Returns true if ordering by enrolledAt (enrollment.enrollmentDate). */
  private static boolean isOrderingByEnrolledAt(TrackedEntityQueryParams params) {
    return getEnrolledAtOrder(params) != null;
  }

  /**
   * Returns true if ordering by enrolledAt requires DISTINCT ON to deduplicate rows. Programs with
   * {@code onlyEnrollOnce = true} guarantee at most one enrollment per tracked entity, so DISTINCT
   * ON is unnecessary and can be skipped, allowing PG to stop early via LIMIT instead of sorting
   * all enrollment rows.
   */
  private static boolean needsDistinctOnForEnrolledAt(TrackedEntityQueryParams params) {
    return isOrderingByEnrolledAt(params)
        && !Boolean.TRUE.equals(params.getEnrolledInTrackerProgram().getOnlyEnrollOnce());
  }

  /** Returns the Order for enrolledAt, or null if not ordering by it. */
  private static Order getEnrolledAtOrder(TrackedEntityQueryParams params) {
    return params.getOrder().stream()
        .filter(o -> o.getField() instanceof String)
        .filter(o -> ENROLLMENT_DATE_KEY.equals(o.getField()))
        .findFirst()
        .orElse(null);
  }
}
