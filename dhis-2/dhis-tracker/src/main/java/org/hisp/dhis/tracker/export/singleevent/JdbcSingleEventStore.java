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
package org.hisp.dhis.tracker.export.singleevent;

import static java.util.Map.entry;
import static org.hisp.dhis.common.IdentifiableObjectUtils.getIdentifiers;
import static org.hisp.dhis.system.util.SqlUtils.lower;
import static org.hisp.dhis.system.util.SqlUtils.quote;
import static org.hisp.dhis.tracker.export.FilterJdbcPredicate.addPredicates;
import static org.hisp.dhis.tracker.export.JdbcAttributeOptionComboUid.READABLE_AOCS;
import static org.hisp.dhis.tracker.export.JdbcAttributeOptionComboUid.readableCondition;
import static org.hisp.dhis.tracker.export.OrgUnitQueryBuilder.buildAccessLevelClauseForSingleEvents;
import static org.hisp.dhis.tracker.export.OrgUnitQueryBuilder.buildOrgUnitModeClause;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectReader;
import java.io.IOException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.attribute.AttributeValues;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.AssignedUserSelectionMode;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.commons.util.SqlHelper;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.event.EventStatus;
import org.hisp.dhis.eventdatavalue.EventDataValue;
import org.hisp.dhis.hibernate.jsonb.type.JsonBinaryType;
import org.hisp.dhis.hibernate.jsonb.type.JsonEventDataValueSetBinaryType;
import org.hisp.dhis.jsontree.JsonMixed;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.note.Note;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.program.ProgramType;
import org.hisp.dhis.security.acl.AccessControlStore;
import org.hisp.dhis.security.acl.DataReadableAocs;
import org.hisp.dhis.system.util.SqlUtils;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.hisp.dhis.tracker.Page;
import org.hisp.dhis.tracker.PageParams;
import org.hisp.dhis.tracker.TrackerIdScheme;
import org.hisp.dhis.tracker.TrackerIdSchemeParam;
import org.hisp.dhis.tracker.export.Geometries;
import org.hisp.dhis.tracker.export.JdbcAttributeOptionComboUid;
import org.hisp.dhis.tracker.export.JdbcNotes;
import org.hisp.dhis.tracker.export.Order;
import org.hisp.dhis.tracker.export.OrderJdbcClause;
import org.hisp.dhis.tracker.export.OrgUnitQueryBuilder;
import org.hisp.dhis.tracker.export.UserInfoSnapshots;
import org.hisp.dhis.tracker.export.timeout.TrackerExportTimeoutConfig;
import org.hisp.dhis.tracker.model.SingleEvent;
import org.hisp.dhis.user.CurrentUserUtil;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.hisp.dhis.util.DateUtils;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Slf4j
@Repository("org.hisp.dhis.tracker.export.singleevent.EventStore")
@RequiredArgsConstructor
class JdbcSingleEventStore {
  private static final String DEFAULT_ORDER = "ev_occurreddate desc, ev_id desc";

  private static final String PK_COLUMN = "ev_id";

  /**
   * Events can be ordered by given fields which correspond to fields on {@link SingleEvent}. Maps
   * fields to DB columns.
   */
  private static final Map<String, String> ORDERABLE_FIELDS =
      Map.ofEntries(
          entry("uid", "ev_uid"),
          // Order by program is here for backwards compatibility but program is mandatory in the
          // API
          entry("enrollment.program.uid", "p_uid"),
          entry("organisationUnit.uid", "orgunit_uid"),
          entry("occurredDate", "ev_occurreddate"),
          entry("status", "ev_status"),
          entry("lastUpdatedBy", "ev_lastupdatedbyuserinfo"),
          entry("createdBy", "ev_createdbyuserinfo"),
          entry("created", "ev_created"),
          entry("createdAtClient", "ev_createdatclient"),
          entry("lastUpdated", "ev_lastupdated"),
          entry("lastUpdatedAtClient", "ev_lastupdatedatclient"),
          entry("completedBy", "ev_completedby"),
          entry(JdbcAttributeOptionComboUid.ORDER_BY_UID, "coc_uid"),
          entry("completedDate", "ev_completeddate"),
          entry("deleted", "ev_deleted"),
          entry("assignedUser", "user_assigned_username"),
          entry("assignedUser.displayName", "user_assigned_name"));

  // Cannot use DefaultRenderService mapper. Does not work properly -
  // DHIS2-6102
  private static final ObjectReader eventDataValueJsonReader =
      JsonBinaryType.MAPPER.readerFor(new TypeReference<Map<String, EventDataValue>>() {});

  /** Export reads. Enforces the tracker export deadline. */
  @Qualifier(TrackerExportTimeoutConfig.TRACKER_EXPORT_JDBC_TEMPLATE)
  private final NamedParameterJdbcTemplate jdbcTemplate;

  /**
   * The sync timestamp write. Kept on the primary template: it is a write, called by the data sync
   * job rather than by any export endpoint, so it must not be bounded by an export deadline.
   */
  @Qualifier("namedParameterJdbcTemplate")
  private final NamedParameterJdbcTemplate writeJdbcTemplate;

  private final AccessControlStore accessControlStore;

  /**
   * Returns whether a single event with the given UID exists and is not soft deleted, without
   * checking access. A probe of the unique index on {@code uid}.
   */
  public boolean exists(UID event) {
    return Boolean.TRUE.equals(
        jdbcTemplate.queryForObject(
            "select exists (select 1 from singleevent where uid = :uid and deleted is false)",
            Map.of("uid", event.getValue()),
            Boolean.class));
  }

  public List<SingleEvent> getEvents(SingleEventQueryParams queryParams) {
    return fetchEvents(queryParams, null);
  }

  public Page<SingleEvent> getEvents(SingleEventQueryParams queryParams, PageParams pageParams) {
    List<SingleEvent> events = fetchEvents(queryParams, pageParams);
    return new Page<>(events, pageParams, () -> getEventCount(queryParams));
  }

  private List<SingleEvent> fetchEvents(SingleEventQueryParams queryParams, PageParams pageParams) {
    if (queryParams.getProgram() == null && queryParams.getAccessibleProgramStages().isEmpty()) {
      return List.of();
    }

    Map<String, SingleEvent> eventsByUid;
    if (pageParams == null) {
      eventsByUid = new HashMap<>();
    } else {
      eventsByUid =
          new HashMap<>(
              pageParams.getPageSize() + 1); // get extra event to determine if there is a nextPage
    }
    List<SingleEvent> events = new ArrayList<>();

    final MapSqlParameterSource sqlParameters = new MapSqlParameterSource();
    if (!addDataReadableAocs(sqlParameters, CurrentUserUtil.getCurrentUserDetails())) {
      return List.of();
    }
    String sql = buildSql(queryParams, pageParams, sqlParameters);
    Map<Long, CategoryOptionCombo> attributeOptionCombos = new HashMap<>();

    TrackerIdSchemeParam dataElementIdScheme =
        queryParams.getIdSchemeParams().getDataElementIdScheme();

    return jdbcTemplate.query(
        sql,
        sqlParameters,
        resultSet -> {
          // data elements per event
          Map<String, Set<String>> dataElementUids = new HashMap<>();

          while (resultSet.next()) {
            if (resultSet.getString("ev_uid") == null) {
              continue;
            }

            String eventUid = resultSet.getString("ev_uid");

            SingleEvent event;
            if (eventsByUid.containsKey(eventUid)) {
              event = eventsByUid.get(eventUid);
            } else {
              event = new SingleEvent();
              event.setUid(eventUid);
              eventsByUid.put(eventUid, event);
              dataElementUids.put(eventUid, new HashSet<>());

              event.setStatus(EventStatus.valueOf(resultSet.getString("ev_status")));

              OrganisationUnit orgUnit = new OrganisationUnit();
              orgUnit.setUid(resultSet.getString("orgunit_uid"));
              orgUnit.setCode(resultSet.getString("orgunit_code"));
              orgUnit.setName(resultSet.getString("orgunit_name"));
              orgUnit.setAttributeValues(
                  AttributeValues.of(resultSet.getString("orgunit_attributevalues")));
              event.setOrganisationUnit(orgUnit);

              if (queryParams.getProgram() != null) {
                Program program = new Program();
                Program queryProgram = queryParams.getProgram();
                program.setUid(queryProgram.getUid());
                program.setCode(queryProgram.getCode());
                program.setName(queryProgram.getName());
                program.setAttributeValues(queryProgram.getAttributeValues());
                program.setProgramType(ProgramType.WITHOUT_REGISTRATION);

                ProgramStage ps = new ProgramStage();
                ProgramStage queryProgramStage = queryParams.getProgramStage();
                ps.setUid(queryProgramStage.getUid());
                ps.setCode(queryProgramStage.getCode());
                ps.setName(queryProgramStage.getName());
                ps.setAttributeValues(queryProgramStage.getAttributeValues());
                ps.setProgram(program);

                event.setProgramStage(ps);
              } else {
                ProgramType programType = ProgramType.fromValue(resultSet.getString("p_type"));
                Program program = new Program();
                program.setUid(resultSet.getString("p_uid"));
                program.setCode(resultSet.getString("p_code"));
                program.setName(resultSet.getString("p_name"));
                program.setAttributeValues(
                    AttributeValues.of(resultSet.getString("p_attributevalues")));
                program.setProgramType(programType);

                ProgramStage ps = new ProgramStage();
                ps.setUid(resultSet.getString("ps_uid"));
                ps.setCode(resultSet.getString("ps_code"));
                ps.setName(resultSet.getString("ps_name"));
                ps.setAttributeValues(
                    AttributeValues.of(resultSet.getString("ps_attributevalues")));
                ps.setProgram(program);

                event.setProgramStage(ps);
              }

              event.setDeleted(resultSet.getBoolean("ev_deleted"));

              // a placeholder with the id; the service loads each distinct option combo once
              event.setAttributeOptionCombo(
                  attributeOptionCombos.computeIfAbsent(
                      resultSet.getLong("coc_id"), JdbcAttributeOptionComboUid::placeholder));

              event.setOccurredDate(resultSet.getTimestamp("ev_occurreddate"));
              event.setCreated(resultSet.getTimestamp("ev_created"));
              event.setCreatedAtClient(resultSet.getTimestamp("ev_createdatclient"));
              event.setCreatedByUserInfo(
                  UserInfoSnapshots.fromJson(resultSet.getString("ev_createdbyuserinfo")));
              event.setLastUpdated(resultSet.getTimestamp("ev_lastupdated"));
              event.setLastUpdatedAtClient(resultSet.getTimestamp("ev_lastupdatedatclient"));
              event.setLastUpdatedByUserInfo(
                  UserInfoSnapshots.fromJson(resultSet.getString("ev_lastupdatedbyuserinfo")));

              event.setCompletedBy(resultSet.getString("ev_completedby"));
              event.setCompletedDate(resultSet.getTimestamp("ev_completeddate"));

              event.setGeometry(Geometries.fromWkb(resultSet.getBytes("ev_geometry")));

              if (resultSet.getObject("user_assigned") != null) {
                User eventUser = new User();
                eventUser.setUid(resultSet.getString("user_assigned"));
                eventUser.setUsername(resultSet.getString("user_assigned_username"));
                eventUser.setName(resultSet.getString("user_assigned_name"));
                eventUser.setFirstName(resultSet.getString("user_assigned_first_name"));
                eventUser.setSurname(resultSet.getString("user_assigned_surname"));
                event.setAssignedUser(eventUser);
              }

              if (TrackerIdScheme.UID == dataElementIdScheme.getIdScheme()
                  && !StringUtils.isEmpty(resultSet.getString("ev_eventdatavalues"))) {
                event
                    .getEventDataValues()
                    .addAll(
                        convertEventDataValueJsonIntoSet(
                            resultSet.getString("ev_eventdatavalues")));
              }

              if (queryParams.isIncludeNotes()) {
                List<Note> notes = JdbcNotes.fromJson(resultSet.getString("notes"));
                if (notes != null) {
                  event.getNotes().addAll(notes);
                }
              }

              events.add(event);
            }

            if (TrackerIdScheme.UID != dataElementIdScheme.getIdScheme()) {
              // We get one row per eventdatavalue for idSchemes other than UID due to the
              // need to
              // join on the dataelement table to get idScheme information. There can only
              // be one
              // data value per data element. The same data element can be in the result set
              // multiple times if the event also has notes.
              String dataElementUid = resultSet.getString("de_uid");
              if (!dataElementUids.get(eventUid).contains(dataElementUid)) {
                EventDataValue eventDataValue = parseEventDataValue(dataElementIdScheme, resultSet);
                if (eventDataValue != null) {
                  event.getEventDataValues().add(eventDataValue);
                  dataElementUids.get(eventUid).add(dataElementUid);
                }
              }
            }
          }

          return events;
        });
  }

  /**
   * Adds the attribute option combos the user may read data of as a parameter, unless the user is
   * not restricted.
   *
   * @return false when the user may read no attribute option combo, so no event at all
   */
  private boolean addDataReadableAocs(MapSqlParameterSource sqlParams, UserDetails user) {
    // on the export template, so the lookup is bounded by the export deadline
    DataReadableAocs readable =
        accessControlStore.getDataReadableAttributeOptionCombos(jdbcTemplate, user, null);
    if (readable.isUnrestricted()) {
      return true;
    }
    sqlParams.addValue(READABLE_AOCS, readable.ids());
    return !readable.isNone();
  }

  public void updateEventsSyncTimestamp(List<String> eventUids, Date lastSynchronized) {
    if (eventUids.isEmpty()) {
      return;
    }

    String sql =
        """
                UPDATE singleevent SET lastsynchronized = :lastSynchronized WHERE uid IN (:uids)
                """;

    MapSqlParameterSource parameters =
        new MapSqlParameterSource()
            .addValue("lastSynchronized", new java.sql.Timestamp(lastSynchronized.getTime()))
            .addValue("uids", eventUids);

    writeJdbcTemplate.update(sql, parameters);
  }

  private EventDataValue parseEventDataValue(
      TrackerIdSchemeParam dataElementIdScheme, ResultSet resultSet) throws SQLException {
    String dataValueResult = resultSet.getString("ev_eventdatavalue");
    if (StringUtils.isEmpty(dataValueResult)) {
      return null;
    }
    String dataElement = getDataElementIdentifier(dataElementIdScheme, resultSet);
    if (StringUtils.isEmpty(dataElement)) {
      return null;
    }

    EventDataValue eventDataValue = new EventDataValue();
    eventDataValue.setDataElement(dataElement);
    JsonObject dataValueJson = JsonMixed.of(dataValueResult).asObject();
    eventDataValue.setValue(dataValueJson.getString("value").string(""));
    eventDataValue.setProvidedElsewhere(
        dataValueJson.getBoolean("providedElsewhere").booleanValue(false));

    eventDataValue.setCreated(DateUtils.parseDate(dataValueJson.getString("created").string("")));
    eventDataValue.setCreatedByUserInfo(
        UserInfoSnapshots.from(dataValueJson.getObject("createdByUserInfo")));

    eventDataValue.setLastUpdated(
        DateUtils.parseDate(dataValueJson.getString("lastUpdated").string("")));
    eventDataValue.setLastUpdatedByUserInfo(
        UserInfoSnapshots.from(dataValueJson.getObject("lastUpdatedByUserInfo")));

    return eventDataValue;
  }

  private String getDataElementIdentifier(
      TrackerIdSchemeParam dataElementIdScheme, ResultSet resultSet) throws SQLException {
    switch (dataElementIdScheme.getIdScheme()) {
      case CODE:
        return resultSet.getString("de_code");
      case NAME:
        return resultSet.getString("de_name");
      case ATTRIBUTE:
        String attributeValuesString = resultSet.getString("de_attributevalues");
        if (StringUtils.isEmpty(attributeValuesString)) {
          return null;
        }
        JsonObject attributeValuesJson = JsonMixed.of(attributeValuesString).asObject();
        String attributeUid = dataElementIdScheme.getAttributeUid();
        AttributeValues attributeValues = AttributeValues.of(attributeValuesJson.toJson());
        return attributeValues.get(attributeUid);
      default:
        return resultSet.getString("de_uid");
    }
  }

  public Set<String> getOrderableFields() {
    return ORDERABLE_FIELDS.keySet();
  }

  public long getEventCount(SingleEventQueryParams params) {
    UserDetails currentUser = CurrentUserUtil.getCurrentUserDetails();
    MapSqlParameterSource sqlParams = new MapSqlParameterSource();
    if (!addDataReadableAocs(sqlParams, currentUser)) {
      return 0L;
    }
    String sql = getCountQuery(params, sqlParams);
    Long count = jdbcTemplate.queryForObject(sql, sqlParams, Long.class);
    return count != null ? count : 0L;
  }

  /**
   * Builds the count query with only the joins needed for filtering:
   *
   * <ul>
   *   <li>{@code organisationunit} - always needed (org unit mode and access level filtering)
   *   <li>{@code programstage} + {@code program} - only when no specific program is given (needed
   *       for {@code p.accesslevel} in the access level clause). When a program is known, its
   *       conditions use {@code ev.programstageid} directly and both joins are skipped.
   * </ul>
   *
   * <p>Always skips: {@code userinfo} (au) which is only used in SELECT.
   */
  private String getCountQuery(SingleEventQueryParams params, MapSqlParameterSource sqlParams) {
    boolean needsProgramJoin = params.getProgram() == null;

    StringBuilder sql = new StringBuilder();
    sql.append("select count(*) from singleevent ev ");
    if (needsProgramJoin) {
      addJoinOnProgramStage(sql);
      addJoinOnProgram(sql);
    }
    addJoinOnOrgUnit(sql);
    addCountWhereConditions(sql, sqlParams, params, needsProgramJoin);

    return sql.toString();
  }

  private void addCountWhereConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      boolean hasProgramJoin) {
    SqlHelper hlp = new SqlHelper(true);
    addDataElementConditions(sql, sqlParams, params, hlp);
    if (hasProgramJoin) {
      addProgramConditions(sql, sqlParams, params, hlp);
    } else {
      addCountProgramConditions(sql, sqlParams, params, hlp);
    }
    addLastUpdatedConditions(sql, sqlParams, params, hlp);
    addCategoryOptionComboConditions(sql, sqlParams, params, hlp);
    addOrgUnitConditions(sql, sqlParams, params, hlp);
    addOccurredDateConditions(sql, sqlParams, params, hlp);
    addSyncConditions(sql, sqlParams, params, hlp);
    addEventStatusConditions(sql, sqlParams, params, hlp);
    addEventConditions(sql, sqlParams, params, hlp);
    addAssignedUserConditions(sql, sqlParams, params, hlp);
    addDeletedCondition(sql, params, hlp);
  }

  /**
   * Program conditions for the count query when the program is known. Uses {@code
   * ev.programstageid} directly instead of joining the program and programstage tables.
   */
  private void addCountProgramConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (params.getProgram() != null) {
      sqlParams.addValue("programstageid", params.getProgramStage().getId());
      sql.append(hlp.whereAnd()).append(" ev.programstageid = :programstageid ");
    }
  }

  /**
   * Query is based on three sub queries on event, data value and note, which are joined using event
   * id. The purpose of the separate queries is to be able to page properly on events.
   */
  private String buildSql(
      SingleEventQueryParams queryParams,
      PageParams pageParams,
      MapSqlParameterSource mapSqlParameterSource) {
    StringBuilder sqlBuilder = new StringBuilder("select event.*");
    if (queryParams.isIncludeNotes()) {
      sqlBuilder.append(", notes.jsonnotes as notes");
    }
    if (TrackerIdScheme.UID
        != queryParams.getIdSchemeParams().getDataElementIdScheme().getIdScheme()) {
      sqlBuilder.append(
          ", eventdatavalue.value as ev_eventdatavalue, de.uid as de_uid, de.code as"
              + " de_code, de.name as de_name, de.attributevalues as de_attributevalues");
    }
    sqlBuilder.append(" from (");

    sqlBuilder.append(getQuery(queryParams, mapSqlParameterSource));

    sqlBuilder.append(getOrderQuery(queryParams));

    if (pageParams != null) {
      sqlBuilder.append(getLimitAndOffsetClause(pageParams));
    }

    sqlBuilder.append(") as event ");

    if (queryParams.isIncludeNotes()) {
      sqlBuilder.append(JdbcNotes.leftJoinLateral("singleeventid", "event.ev_id"));
    }

    if (TrackerIdScheme.UID
        != queryParams.getIdSchemeParams().getDataElementIdScheme().getIdScheme()) {
      sqlBuilder.append(
"""
left join
    lateral jsonb_each(
        coalesce(event.ev_eventdatavalues, '{}')
    ) as eventdatavalue(dataelement_uid, value)
    on true
left join dataelement de on de.uid = eventdatavalue.dataelement_uid
""");
    }

    sqlBuilder.append(getOrderQuery(queryParams));

    return sqlBuilder.toString();
  }

  /**
   * Builds the inner event query:
   *
   * <pre>
   * select ...
   * from singleevent ev
   *   inner join programstage ps on ...    -- conditional
   *   inner join program p on ...          -- conditional
   *   inner join organisationunit ou on ...
   *   left join userinfo au on ...
   * where ...
   * </pre>
   */
  private String getQuery(SingleEventQueryParams params, MapSqlParameterSource sqlParams) {
    StringBuilder sql = new StringBuilder();
    addSelect(sql, params, sqlParams);
    sql.append(" from singleevent ev ");
    if (params.getProgram() == null) {
      addJoinOnProgramStage(sql);
      addJoinOnProgram(sql);
    }
    addJoinOnOrgUnit(sql);
    addLeftJoinOnAssignedUser(sql);
    addWhereConditions(sql, sqlParams, params);
    return sql.toString();
  }

  private void addSelect(
      StringBuilder sql, SingleEventQueryParams params, MapSqlParameterSource sqlParams) {
    if (params.getProgram() != null) {
      // program and programstage columns are not needed; the RowMapper
      // reuses the already loaded Program and ProgramStage entities instead
      sql.append(
          """
            select ev.uid as ev_uid,
            ou.uid as orgunit_uid, ou.code as orgunit_code, ou.name as orgunit_name,
            ou.attributevalues as orgunit_attributevalues,
            ev.eventid as ev_id, ev.status as ev_status,
            ev.occurreddate as ev_occurreddate,\s""");
    } else {
      sql.append(
          """
            select ev.uid as ev_uid,
            ou.uid as orgunit_uid, ou.code as orgunit_code, ou.name as orgunit_name,
            ou.attributevalues as orgunit_attributevalues,
            p.uid as p_uid, p.code as p_code, p.name as p_name,
            p.attributevalues as p_attributevalues, p.type as p_type,
            ps.uid as ps_uid, ps.code as ps_code, ps.name as ps_name,
            ps.attributevalues as ps_attributevalues,
            ev.eventid as ev_id, ev.status as ev_status,
            ev.occurreddate as ev_occurreddate,\s""");
    }
    sql.append(getEventDataValuesProjectionForSelectClause(params, sqlParams));
    sql.append(
        """
            \s as ev_eventdatavalues,
            ev.completedby as ev_completedby,
            ev.created as ev_created, ev.createdatclient as ev_createdatclient,
            ev.createdbyuserinfo as ev_createdbyuserinfo,
            ev.lastupdated as ev_lastupdated, ev.lastupdatedatclient as ev_lastupdatedatclient,
            ev.lastupdatedbyuserinfo as ev_lastupdatedbyuserinfo,
            ev.completeddate as ev_completeddate, ev.deleted as ev_deleted,
            ST_AsBinary(ev.geometry) as ev_geometry,
            au.uid as user_assigned,
            (au.firstName || ' ' || au.surName) as user_assigned_name,
            au.firstName as user_assigned_first_name, au.surName as user_assigned_surname,
            au.username as user_assigned_username, \s""");
    addOrderFieldsToSelect(sql, params.getOrder());
    sql.append(" ev.attributeoptioncomboid as coc_id");
    if (JdbcAttributeOptionComboUid.isOrderedByUid(params.getOrder())) {
      sql.append(", ")
          .append(JdbcAttributeOptionComboUid.uidSubquery("ev.attributeoptioncomboid"))
          .append(" as coc_uid");
    }
  }

  private void addOrderFieldsToSelect(StringBuilder sql, List<Order> orders) {
    for (Order order : orders) {
      if (order.getField() instanceof TrackedEntityAttribute tea) {
        sql.append(quote(tea.getUid()))
            .append(".value AS ")
            .append(tea.getUid())
            .append("_value, ");
      } else if (order.getField() instanceof DataElement de) {
        final String dataValueValueSql = "ev.eventdatavalues #>> '{" + de.getUid() + ", value}'";
        sql.append(
                de.getValueType().isNumeric()
                    ? SqlUtils.castToNumeric(dataValueValueSql)
                    : lower(dataValueValueSql))
            .append(" as ")
            .append(de.getUid())
            .append(", ");
      }
    }
  }

  private void addJoinOnProgramStage(StringBuilder sql) {
    sql.append(" inner join programstage ps on ps.programstageid = ev.programstageid ");
  }

  private void addJoinOnProgram(StringBuilder sql) {
    sql.append(" inner join program p on p.programid = ps.programid ");
  }

  private void addJoinOnOrgUnit(StringBuilder sql) {
    sql.append(" inner join organisationunit ou on ou.organisationunitid = ev.organisationunitid ");
  }

  private void addLeftJoinOnAssignedUser(StringBuilder sql) {
    sql.append(" left join userinfo au on au.userinfoid = ev.assigneduserid ");
  }

  private void addWhereConditions(
      StringBuilder sql, MapSqlParameterSource sqlParams, SingleEventQueryParams params) {
    SqlHelper hlp = new SqlHelper(true);
    addDataElementConditions(sql, sqlParams, params, hlp);
    addProgramConditions(sql, sqlParams, params, hlp);
    addLastUpdatedConditions(sql, sqlParams, params, hlp);
    addCategoryOptionComboConditions(sql, sqlParams, params, hlp);
    addOrgUnitConditions(sql, sqlParams, params, hlp);
    addOccurredDateConditions(sql, sqlParams, params, hlp);
    addSyncConditions(sql, sqlParams, params, hlp);
    addEventStatusConditions(sql, sqlParams, params, hlp);
    addEventConditions(sql, sqlParams, params, hlp);
    addAssignedUserConditions(sql, sqlParams, params, hlp);
    addDeletedCondition(sql, params, hlp);
  }

  private void addDataElementConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (!params.getDataElements().isEmpty()) {
      sql.append(hlp.whereAnd());
      addPredicates(sql, sqlParams, params.getDataElements());
      sql.append(" ");
    }
  }

  private void addProgramConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (params.getProgram() != null) {
      sqlParams.addValue("programstageid", params.getProgramStage().getId());
      sql.append(hlp.whereAnd()).append(" ev.programstageid = :programstageid ");
    } else {
      sqlParams.addValue(
          "programstageid",
          params.getAccessibleProgramStages().isEmpty()
              ? null
              : getIdentifiers(params.getAccessibleProgramStages()));
      sql.append(hlp.whereAnd()).append(" ev.programstageid in (:programstageid) ");
    }
  }

  private void addLastUpdatedConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (params.hasUpdatedAtDuration()) {
      sqlParams.addValue(
          "lastUpdated",
          DateUtils.offSetDateTimeFrom(DateUtils.nowMinusDuration(params.getUpdatedAtDuration())),
          Types.TIMESTAMP_WITH_TIMEZONE);
      sql.append(hlp.whereAnd()).append(" ev.lastupdated >= ").append(":lastUpdated ");
    } else {
      if (params.hasUpdatedAtStartDate()) {
        sqlParams.addValue("lastUpdatedStart", params.getUpdatedAtStartDate(), Types.TIMESTAMP);
        sql.append(hlp.whereAnd()).append(" ev.lastupdated >= ").append(":lastUpdatedStart ");
      }

      if (params.hasUpdatedAtEndDate()) {
        sqlParams.addValue("lastUpdatedEnd", params.getUpdatedAtEndDate(), Types.TIMESTAMP);
        sql.append(hlp.whereAnd()).append(" ev.lastupdated <= ").append(":lastUpdatedEnd ");
      }
    }
  }

  private void addCategoryOptionComboConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (params.getCategoryOptionCombo() != null) {
      sqlParams.addValue("attributeoptioncomboid", params.getCategoryOptionCombo().getId());
      sql.append(hlp.whereAnd())
          .append(" ev.attributeoptioncomboid = ")
          .append(":attributeoptioncomboid ");
    }
    if (sqlParams.hasValue(READABLE_AOCS)) {
      sql.append(hlp.whereAnd()).append(readableCondition("ev.attributeoptioncomboid"));
    }
  }

  private void addOrgUnitConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (params.getOrgUnit() != null) {
      buildOrgUnitModeClause(
          sql,
          sqlParams,
          Set.of(params.getOrgUnit()),
          params.getOrgUnitMode(),
          "ou",
          hlp.whereAnd());
    }

    if (params.getProgram() == null) {
      buildAccessLevelClauseForSingleEvents(
          sql, sqlParams, params.getOrgUnitMode(), "p", "ou", hlp::whereAnd);
    } else {
      OrgUnitQueryBuilder.buildAccessLevelClauseForSingleEvents(
          sql, sqlParams, params.getProgram(), params.getQuerySearchScope(), "ou", hlp::whereAnd);
    }
  }

  private void addOccurredDateConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (params.getOccurredStartDate() != null) {
      sqlParams.addValue("startOccurredDate", params.getOccurredStartDate(), Types.TIMESTAMP);
      sql.append(hlp.whereAnd()).append(" ev.occurreddate >= :startOccurredDate ");
    }

    if (params.getOccurredEndDate() != null) {
      sqlParams.addValue("endOccurredDate", params.getOccurredEndDate(), Types.TIMESTAMP);
      sql.append(hlp.whereAnd()).append(" ev.occurreddate <= :endOccurredDate ");
    }
  }

  private void addSyncConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (params.isSynchronizationQuery()) {
      sql.append(hlp.whereAnd()).append(" ev.lastupdated > ev.lastsynchronized ");
    }

    if (params.getSkipChangedBefore() != null && params.getSkipChangedBefore().getTime() > 0) {
      sqlParams.addValue("skipChangedBefore", params.getSkipChangedBefore(), Types.TIMESTAMP);
      sql.append(hlp.whereAnd()).append(" ev.lastupdated >= ").append(":skipChangedBefore ");
    }
  }

  private void addEventStatusConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (params.getEventStatus() != null) {
      if (params.getEventStatus() == EventStatus.VISITED) {
        sqlParams.addValue("ev_status", EventStatus.ACTIVE.name());
        sql.append(hlp.whereAnd())
            .append(" ev.status = :ev_status")
            .append(" and ev.occurreddate is not null ");
      } else {
        sqlParams.addValue("ev_status", params.getEventStatus().name());
        sql.append(hlp.whereAnd()).append(" ev.status = ").append(":ev_status ");
      }
    }
  }

  private void addEventConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (!params.getEvents().isEmpty()) {
      sqlParams.addValue("ev_uid", UID.toValueSet(params.getEvents()));
      sql.append(hlp.whereAnd()).append(" (ev.uid in (").append(":ev_uid").append(")) ");
    }
  }

  private void addAssignedUserConditions(
      StringBuilder sql,
      MapSqlParameterSource sqlParams,
      SingleEventQueryParams params,
      SqlHelper hlp) {
    if (params.getAssignedUserQueryParam().hasAssignedUsers()) {
      Set<UID> assignedUsers = params.getAssignedUserQueryParam().getAssignedUsers();
      sql.append(hlp.whereAnd());
      if (assignedUsers.size() == 1) {
        sqlParams.addValue("au_uid", assignedUsers.iterator().next().getValue());
        sql.append(" ev.assigneduserid = (select userinfoid from userinfo where uid = :au_uid) ");
      } else {
        sqlParams.addValue("au_uid", UID.toValueSet(assignedUsers));
        sql.append(
            " ev.assigneduserid in (select userinfoid from userinfo where uid in (:au_uid)) ");
      }
    }

    if (AssignedUserSelectionMode.NONE == params.getAssignedUserQueryParam().getMode()) {
      sql.append(hlp.whereAnd()).append(" (ev.assigneduserid is null) ");
    }

    if (AssignedUserSelectionMode.ANY == params.getAssignedUserQueryParam().getMode()) {
      sql.append(hlp.whereAnd()).append(" (ev.assigneduserid is not null) ");
    }
  }

  private void addDeletedCondition(
      StringBuilder sql, SingleEventQueryParams params, SqlHelper hlp) {
    if (!params.isIncludeDeleted()) {
      sql.append(hlp.whereAnd()).append(" ev.deleted is false ");
    }
  }

  private String getLimitAndOffsetClause(final PageParams pageParams) {
    // get extra event to determine if there is a nextPage
    return " limit " + (pageParams.getPageSize() + 1) + " offset " + pageParams.getOffset() + " ";
  }

  private String getOrderQuery(SingleEventQueryParams params) {
    List<OrderJdbcClause.SqlOrder> orderFields = new ArrayList<>();

    for (Order order : params.getOrder()) {
      if (order.getField() instanceof String field) {
        if (!ORDERABLE_FIELDS.containsKey(field)) {
          throw new IllegalArgumentException(
              String.format(
                  "Cannot order by '%s'. Supported are data elements, tracked entity attributes and"
                      + " fields '%s'.",
                  field, String.join(", ", ORDERABLE_FIELDS.keySet().stream().sorted().toList())));
        }

        orderFields.add(OrderJdbcClause.SqlOrder.of(ORDERABLE_FIELDS.get(field), order));
      } else if (order.getField() instanceof TrackedEntityAttribute tea) {
        orderFields.add(OrderJdbcClause.SqlOrder.of(tea.getUid() + "_value", order));
      } else if (order.getField() instanceof DataElement de) {
        orderFields.add(OrderJdbcClause.SqlOrder.of(de.getUid(), order));
      } else {
        throw new IllegalArgumentException(
            String.format(
                "Cannot order by '%s'. Supported are data elements, tracked entity attributes and"
                    + " fields '%s'.",
                order.getField(),
                String.join(", ", ORDERABLE_FIELDS.keySet().stream().sorted().toList())));
      }
    }

    return OrderJdbcClause.of(orderFields, DEFAULT_ORDER, PK_COLUMN);
  }

  private Set<EventDataValue> convertEventDataValueJsonIntoSet(String jsonString) {
    try {
      Map<String, EventDataValue> data = eventDataValueJsonReader.readValue(jsonString);
      return JsonEventDataValueSetBinaryType.convertEventDataValuesMapIntoSet(data);
    } catch (IOException e) {
      log.error("Parsing EventDataValues json string failed, string value: '{}'", jsonString);
      throw new IllegalArgumentException(e);
    }
  }

  /**
   * Returns either the original event data values or a filtered version, depending on the "skip
   * synchronization" configuration of the ProgramStageDataElements. This logic applies only during
   * single event synchronization.
   */
  private String getEventDataValuesProjectionForSelectClause(
      SingleEventQueryParams params, MapSqlParameterSource sqlParameters) {
    if (!params.isSynchronizationQuery()
        || params.getSkipSyncDataElementsByProgramStage() == null
        || params.getSkipSyncDataElementsByProgramStage().isEmpty()) {

      return "ev.eventdatavalues";
    }

    StringBuilder caseStatement = new StringBuilder("case ");

    int caseCounter = 0;
    for (Map.Entry<String, Set<String>> entry :
        params.getSkipSyncDataElementsByProgramStage().entrySet()) {
      String programStageUid = entry.getKey();
      Set<String> dataElementUids = entry.getValue();

      if (!dataElementUids.isEmpty()) {
        String paramName = "filter_de_" + caseCounter++;
        sqlParameters.addValue(paramName, dataElementUids);

        caseStatement
            .append("when ps.uid = '")
            .append(programStageUid)
            .append("' then ")
            .append("(select jsonb_object_agg(key, value) ")
            .append("from jsonb_each(ev.eventdatavalues) ")
            .append("where key not in (:")
            .append(paramName)
            .append(")) ");
      }
    }

    caseStatement.append("else ev.eventdatavalues end");

    return caseStatement.toString();
  }
}
