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
package org.hisp.dhis.analytics.event.data;

import static org.apache.commons.lang3.StringUtils.countMatches;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.endsWith;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.CoreMatchers.startsWith;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hisp.dhis.analytics.DataType.NUMERIC;
import static org.hisp.dhis.analytics.QueryKey.NV;
import static org.hisp.dhis.common.DimensionConstants.DATA_X_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.OPTION_SEP;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.PERIOD_DIM_ID;
import static org.hisp.dhis.common.DimensionalObjectUtils.getList;
import static org.hisp.dhis.common.QueryOperator.EQ;
import static org.hisp.dhis.common.QueryOperator.IN;
import static org.hisp.dhis.common.QueryOperator.NEQ;
import static org.hisp.dhis.common.RequestTypeAware.EndpointAction.AGGREGATE;
import static org.hisp.dhis.common.RequestTypeAware.EndpointAction.QUERY;
import static org.hisp.dhis.external.conf.ConfigurationKey.ANALYTICS_DATABASE;
import static org.hisp.dhis.test.TestBase.createDataElement;
import static org.hisp.dhis.test.TestBase.createOrganisationUnit;
import static org.hisp.dhis.test.TestBase.createOrganisationUnitGroup;
import static org.hisp.dhis.test.TestBase.createPeriodDimensions;
import static org.hisp.dhis.test.TestBase.createProgram;
import static org.hisp.dhis.test.TestBase.createProgramIndicator;
import static org.hisp.dhis.test.TestBase.getDate;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.AnalyticsAggregationType;
import org.hisp.dhis.analytics.DataQueryParams;
import org.hisp.dhis.analytics.DataType;
import org.hisp.dhis.analytics.EventOutputType;
import org.hisp.dhis.analytics.TimeField;
import org.hisp.dhis.analytics.analyze.ExecutionPlanStore;
import org.hisp.dhis.analytics.event.EventQueryParams;
import org.hisp.dhis.analytics.event.data.ou.TrackerOrgUnitDimension;
import org.hisp.dhis.analytics.event.data.programindicator.DefaultProgramIndicatorSubqueryBuilder;
import org.hisp.dhis.analytics.event.data.programindicator.disag.PiDisagInfoInitializer;
import org.hisp.dhis.analytics.event.data.programindicator.disag.PiDisagQueryGenerator;
import org.hisp.dhis.analytics.event.data.queryitem.DateFilterHandler;
import org.hisp.dhis.analytics.event.data.stage.DefaultStageDatePeriodBucketSqlRenderer;
import org.hisp.dhis.analytics.event.data.stage.DefaultStageOrgUnitSqlService;
import org.hisp.dhis.analytics.event.data.stage.DefaultStageQueryItemClassifier;
import org.hisp.dhis.analytics.event.data.stage.DefaultStageQuerySqlFacade;
import org.hisp.dhis.analytics.event.data.stage.StageQuerySqlFacade;
import org.hisp.dhis.analytics.table.EventAnalyticsColumnName;
import org.hisp.dhis.common.BaseDimensionalItemObject;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.GridHeader;
import org.hisp.dhis.common.OrganisationUnitSelectionMode;
import org.hisp.dhis.common.QueryFilter;
import org.hisp.dhis.common.QueryItem;
import org.hisp.dhis.common.QueryOperator;
import org.hisp.dhis.common.RequestTypeAware.EndpointItem;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataelement.DataElementService;
import org.hisp.dhis.db.sql.AnalyticsSqlBuilder;
import org.hisp.dhis.db.sql.ClickHouseAnalyticsSqlBuilder;
import org.hisp.dhis.db.sql.DorisAnalyticsSqlBuilder;
import org.hisp.dhis.db.sql.PostgreSqlAnalyticsSqlBuilder;
import org.hisp.dhis.eventvisualization.Value;
import org.hisp.dhis.external.conf.DefaultDhisConfigurationProvider;
import org.hisp.dhis.option.OptionSet;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.PeriodDimension;
import org.hisp.dhis.period.PeriodTypeEnum;
import org.hisp.dhis.program.AnalyticsType;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramIndicator;
import org.hisp.dhis.program.ProgramIndicatorService;
import org.hisp.dhis.program.ProgramType;
import org.hisp.dhis.relationship.RelationshipConstraint;
import org.hisp.dhis.relationship.RelationshipEntity;
import org.hisp.dhis.relationship.RelationshipType;
import org.hisp.dhis.setting.SystemSettings;
import org.hisp.dhis.setting.SystemSettingsService;
import org.hisp.dhis.system.grid.ListGrid;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * @author Luciano Fiandesio
 */
@MockitoSettings(strictness = Strictness.LENIENT)
@ExtendWith(MockitoExtension.class)
class EventAnalyticsManagerTest extends EventAnalyticsTest {
  @Mock private JdbcTemplate jdbcTemplate;

  @Mock private ExecutionPlanStore executionPlanStore;

  @Mock private OrganisationUnitResolver organisationUnitResolver;

  @Mock private DataElementService dataElementService;

  @Mock private PiDisagInfoInitializer piDisagInfoInitializer;

  @Mock private PiDisagQueryGenerator piDisagQueryGenerator;

  @Mock private ProgramIndicatorService programIndicatorService;

  private QueryItemFilterBuilder filterBuilder;

  @Spy private PostgreSqlAnalyticsSqlBuilder sqlBuilder = new PostgreSqlAnalyticsSqlBuilder();

  private JdbcEventAnalyticsManager subject;

  @Captor private ArgumentCaptor<String> sql;

  private static final String TABLE_NAME = "analytics_event";

  @Mock private SystemSettingsService systemSettingsService;

  @Mock private DefaultDhisConfigurationProvider config;

  @Mock private SystemSettings mockSettings;

  @Spy
  private PostgreSqlAnalyticsSqlBuilder analyticsSqlBuilder = new PostgreSqlAnalyticsSqlBuilder();

  private static final String BASE_COLUMNS =
      "event,ps,occurreddate,storedby,"
          + "createdbydisplayname,lastupdatedbydisplayname,"
          + "lastupdated,created,completeddate,scheduleddate";

  private static final String REGISTRATION_COLUMNS =
      ",enrollmentdate,enrollmentoccurreddate,trackedentity,enrollment";

  private static final String GEO_AND_OU_COLUMNS =
      ",ST_AsGeoJSON(coalesce(ax.\"eventgeometry\",ax.\"enrollmentgeometry\","
          + "ax.\"tegeometry\",ax.\"ougeometry\"), 6) as geometry,"
          + "ST_AsGeoJSON(coalesce(ax.enrollmentgeometry), 6) as enrollmentgeometry,"
          + "longitude,latitude,ouname,ounamehierarchy,oucode,enrollmentstatus,eventstatus";

  private static final String DEFAULT_COLUMNS_WITH_REGISTRATION =
      BASE_COLUMNS + REGISTRATION_COLUMNS + GEO_AND_OU_COLUMNS;

  private static final String DEFAULT_COLUMNS_WITHOUT_REGISTRATION =
      BASE_COLUMNS + GEO_AND_OU_COLUMNS;

  @BeforeEach
  public void setUp() {
    filterBuilder = new QueryItemFilterBuilder(organisationUnitResolver, sqlBuilder);

    subject = createEventAnalyticsManager(sqlBuilder, "postgresql");

    when(jdbcTemplate.queryForRowSet(anyString())).thenReturn(this.rowSet);
    when(config.getPropertyOrDefault(ANALYTICS_DATABASE, "")).thenReturn("postgresql");
    when(systemSettingsService.getCurrentSettings()).thenReturn(mockSettings);
  }

  @Test
  void verifyGetEventSqlWithProgramWithNoRegistration() {
    mockEmptyRowSet();

    this.programA.setProgramType(ProgramType.WITHOUT_REGISTRATION);

    subject.getEvents(createRequestParams(), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "select "
            + DEFAULT_COLUMNS_WITHOUT_REGISTRATION
            + ",ax.\"quarterly\" as quarterly,ax.\"ou\" as ou  from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA') limit 101";

    assertThat(sql.getValue(), is(expected));
  }

  @Test
  void verifyGetEventQueryWithUnlimitedAnalyticsPageSizeAndPageSize50() {
    mockGivenRowsRowSet(101);
    EventQueryParams requestParams =
        createRequestParamsBuilder().withEndpointAction(QUERY).withPageSize(100).build();
    Grid events = subject.getEvents(requestParams, createGrid(), 0);
    assertThat(events.getRows(), hasSize(100));
    assertThat(events.hasLastDataRow(), is(false));
  }

  @Test
  void verifyGetEventQueryWithUnlimitedAnalyticsPageSizeAndNoPageSize() {
    mockGivenRowsRowSet(101);
    EventQueryParams requestParams =
        createRequestParamsBuilder().withEndpointAction(QUERY).withPageSize(null).build();
    Grid events = subject.getEvents(requestParams, createGrid(), 0);
    assertThat(events.getRows(), hasSize(101));
    assertThat(events.hasLastDataRow(), is(true));
  }

  @Test
  void verifyGetEventAggregateIsNotPaginatedAndIsLastPageTrue() {
    mockGivenRowsRowSet(500);
    EventQueryParams requestParams =
        createRequestParamsBuilder().withEndpointAction(AGGREGATE).withPageSize(100).build();
    Grid events = subject.getEvents(requestParams, createGrid(), 0);
    assertThat(events.getRows(), hasSize(500));
    assertThat(events.hasLastDataRow(), is(true));
  }

  @Test
  void verifyGetEventSqlWithOrgUnitTypeDataElement() {
    mockEmptyRowSet();

    DataElement dataElement = createDataElement('a');
    QueryItem queryItem =
        new QueryItem(
            dataElement,
            this.programA,
            null,
            ValueType.ORGANISATION_UNIT,
            AggregationType.SUM,
            null);

    subject.getEvents(createRequestParams(queryItem), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "select "
            + DEFAULT_COLUMNS_WITH_REGISTRATION
            + ",ax.\"quarterly\" as quarterly,ax.\"ou\" as ou,\""
            + dataElement.getUid()
            + "_name"
            + "\"  from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA')"
            + " limit 101";

    assertThat(sql.getValue(), is(expected));
  }

  @Test
  void verifyGetEventSqlWithProgram() {
    Grid grid = createGrid();
    int unlimited = 0;

    mockEmptyRowSet();

    subject.getEvents(createRequestParams(), grid, unlimited);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "ax.\"quarterly\" as quarterly,ax.\"ou\" as ou  from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA') ";

    assertSql(expected, sql.getValue());
    assertTrue(grid.hasLastDataRow());
  }

  @Test
  void verifyGetEventSqlAndsPeriodFilterWithDateFieldPeriodDimension() {
    mockEmptyRowSet();

    PeriodDimension lastUpdatedPeriod =
        createPeriodDimensions("2017").get(0).setDateField("LAST_UPDATED");
    PeriodDimension filterPeriod = createPeriodDimensions("2022").get(0);

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(QUERY)
            .withOutputType(EventOutputType.EVENT)
            .withPeriods(List.of(lastUpdatedPeriod), "yearly")
            .addFilter(new BaseDimensionalObject("pe", DimensionType.PERIOD, List.of(filterPeriod)))
            .withStartEndDatesForPeriods()
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertThat(
        sql.getValue(),
        containsString(
            "((ax.\"lastupdated\" >= '2017-01-01' and ax.\"lastupdated\" < '2018-01-01')) "
                + "and ((ax.\"occurreddate\" >= '2022-01-01' and ax.\"occurreddate\" < '2023-01-01'))"));
  }

  @Test
  void verifyGetEventSqlKeepsNonStageTimeFiltersWithStageSpecificEventDate() {
    mockEmptyRowSet();

    QueryItem stageEventDateItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME),
            programA,
            null,
            ValueType.DATE,
            AggregationType.NONE,
            null);
    stageEventDateItem.setProgramStage(programStage);
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.GE, "2026-01-01"));
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.LT, "2027-01-01"));

    PeriodDimension createdPeriod = createPeriodDimensions("2017").get(0).setDateField("CREATED");
    PeriodDimension lastUpdatedPeriod =
        createPeriodDimensions("2022").get(0).setDateField("LAST_UPDATED");

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(QUERY)
            .withOutputType(EventOutputType.EVENT)
            .withPeriods(List.of(createdPeriod, lastUpdatedPeriod), "yearly")
            .addItem(stageEventDateItem)
            .withStartEndDatesForPeriods()
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertThat(sql.getValue(), containsString("ax.\"created\" >= '2017-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"created\" < '2018-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"lastupdated\" >= '2022-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"lastupdated\" < '2023-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"occurreddate\" >= '2026-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"occurreddate\" < '2027-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyGetEventSqlKeepsExplicitLastUpdatedTimeFieldWithStageSpecificEventDate() {
    mockEmptyRowSet();

    QueryItem stageEventDateItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME),
            programA,
            null,
            ValueType.DATE,
            AggregationType.NONE,
            null);
    stageEventDateItem.setProgramStage(programStage);
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.GE, "2026-01-01"));
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.LT, "2027-01-01"));

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(QUERY)
            .withOutputType(EventOutputType.EVENT)
            .withStartDate(getDate(2017, 1, 1))
            .withEndDate(getDate(2017, 12, 31))
            .withTimeField(TimeField.LAST_UPDATED.name())
            .addItem(stageEventDateItem)
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertThat(sql.getValue(), containsString("ax.\"lastupdated\" >= '2017-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"lastupdated\" < '2018-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"occurreddate\" >= '2026-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"occurreddate\" < '2027-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyGetEventSqlKeepsExplicitScheduledDateTimeFieldWithStageSpecificEventDate() {
    mockEmptyRowSet();

    QueryItem stageEventDateItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME),
            programA,
            null,
            ValueType.DATE,
            AggregationType.NONE,
            null);
    stageEventDateItem.setProgramStage(programStage);
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.GE, "2026-01-01"));
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.LT, "2027-01-01"));

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(QUERY)
            .withOutputType(EventOutputType.EVENT)
            .withStartDate(getDate(2017, 1, 1))
            .withEndDate(getDate(2017, 12, 31))
            .withTimeField(TimeField.SCHEDULED_DATE.name())
            .addItem(stageEventDateItem)
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertThat(sql.getValue(), containsString("ax.\"scheduleddate\" >= '2017-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"scheduleddate\" < '2018-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"occurreddate\" >= '2026-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"occurreddate\" < '2027-01-01'"));
    assertThat(sql.getValue(), containsString("ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyExperimentalQueryDoesNotDuplicateStageSpecificDateCondition() {
    mockEmptyRowSet();
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);

    QueryItem stageEventDateItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME),
            programA,
            null,
            ValueType.DATE,
            AggregationType.NONE,
            null);
    stageEventDateItem.setProgramStage(programStage);
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.GE, "2026-01-01"));
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.LE, "2026-12-31"));

    PeriodDimension createdPeriod = createPeriodDimensions("2017").get(0).setDateField("CREATED");
    PeriodDimension lastUpdatedPeriod =
        createPeriodDimensions("2022").get(0).setDateField("LAST_UPDATED");

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(QUERY)
            .withOutputType(EventOutputType.EVENT)
            .withPeriods(List.of(createdPeriod, lastUpdatedPeriod), "yearly")
            .addItem(stageEventDateItem)
            .withStartEndDatesForPeriods()
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertEquals(1, countMatches(sql.getValue(), "ax.\"created\" >= '2017-01-01'"));
    assertEquals(1, countMatches(sql.getValue(), "ax.\"lastupdated\" >= '2022-01-01'"));
    assertEquals(1, countMatches(sql.getValue(), "ax.\"occurreddate\" >= '2026-01-01'"));
    assertEquals(1, countMatches(sql.getValue(), "ax.\"occurreddate\" <= '2026-12-31'"));
    assertEquals(1, countMatches(sql.getValue(), "ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyExperimentalQueryWithoutPagingIsLimitedByMaxLimit() {
    mockEmptyRowSet();
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);

    subject.getEvents(createRequestParams(), createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    assertThat(sql.getValue(), endsWith(" limit 200001"));
  }

  @Test
  void verifyExperimentalQueryKeepsScheduledDateWithStageSpecificEventDate() {
    mockEmptyRowSet();
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);

    QueryItem stageEventDateItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME),
            programA,
            null,
            ValueType.DATE,
            AggregationType.NONE,
            null);
    stageEventDateItem.setProgramStage(programStage);
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.GE, "2026-01-01"));
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.LE, "2026-12-31"));

    PeriodDimension scheduledDatePeriod =
        createPeriodDimensions("2022").get(0).setDateField(TimeField.SCHEDULED_DATE.name());

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(QUERY)
            .withOutputType(EventOutputType.EVENT)
            .withPeriods(List.of(scheduledDatePeriod), "yearly")
            .addItem(stageEventDateItem)
            .withStartEndDatesForPeriods()
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertEquals(1, countMatches(sql.getValue(), "ax.\"scheduleddate\" >= '2022-01-01'"));
    assertEquals(1, countMatches(sql.getValue(), "ax.\"scheduleddate\" < '2023-01-01'"));
    assertEquals(1, countMatches(sql.getValue(), "ax.\"occurreddate\" >= '2026-01-01'"));
    assertEquals(1, countMatches(sql.getValue(), "ax.\"occurreddate\" <= '2026-12-31'"));
    assertEquals(1, countMatches(sql.getValue(), "ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyGetEventsSqlWithProgramAndProgramStage() {
    mockEmptyRowSet();

    subject.getEvents(createRequestParams(programStage), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "ax.\"quarterly\" as quarterly,ax.\"ou\" as ou  from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA') and ax.\"ps\" = '"
            + programStage.getUid()
            + "' limit 101";

    assertSql(expected, sql.getValue());
  }

  @Test
  void verifyGetEventsSqlWithOrgUnitsAtDifferentLevelsKeepsLevelConditionsTogether() {
    mockEmptyRowSet();
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);

    OrganisationUnit district = createOrganisationUnit('A');
    district.setPath("/" + district.getUid());
    OrganisationUnit facility = createOrganisationUnit('B', district);
    facility.setPath(district.getPath() + "/" + facility.getUid());

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams(programStage))
            .withOrganisationUnits(List.of(district, facility))
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        " as ax where (ax.\"quarterly\" in ('2000Q1') ) and (ax.\"uidlevel1\" in ('ouabcdefghA') or ax.\"uidlevel2\" in ('ouabcdefghB') ) and ax.\"ps\" = '"
            + programStage.getUid()
            + "'";

    assertThat(sql.getValue(), containsString(expected));
  }

  @Test
  void verifyGetEventsWithProgramStageAndNumericDataElement() {
    mockEmptyRowSet();

    subject.getEvents(createRequestParams(programStage, ValueType.INTEGER), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "ax.\"quarterly\" as quarterly,ax.\"ou\" as ou,ax.\"fWIAEtYVEGk\"  from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA') and ax.\"ps\" = '"
            + programStage.getUid()
            + "' limit 101";

    assertSql(expected, sql.getValue());
  }

  @Test
  void verifyGetEventsWithProgramStageAndNumericDataElementAndFilter() {
    mockEmptyRowSet();

    subject.getEvents(
        createRequestParamsWithFilter(programStage, ValueType.INTEGER), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "ax.\"quarterly\" as quarterly,ax.\"ou\" as ou,ax.\"fWIAEtYVEGk\"  from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA') and ax.\"ps\" = '"
            + programStage.getUid()
            + "' and ax.\"fWIAEtYVEGk\" > '10' limit 101";

    assertSql(expected, sql.getValue());
  }

  @Test
  void verifyGetEventsWithProgramStatusAndEventStatusParams() {
    mockEmptyRowSet();

    subject.getEvents(createRequestParamsWithStatuses(), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "ax.\"quarterly\" as quarterly,ax.\"ou\" as ou  from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA')"
            + " and ax.\"enrollmentstatus\" in ('ACTIVE','COMPLETED') and eventstatus in ('SCHEDULE') limit 101";

    assertSql(expected, sql.getValue());
  }

  @Test
  void verifyGetEventsWithScheduledDateTimeFieldParam() {
    mockEmptyRowSet();

    subject.getEvents(createRequestParamsWithTimeField("SCHEDULED_DATE"), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "ps.\"quarterly\" as quarterly,ax.\"ou\" as ou  from "
            + getTable(programA.getUid())
            + " as ax left join analytics_rs_dateperiodstructure as ps on cast(ax.\"scheduleddate\" as date) = ps.\"dateperiod\" "
            + "where (ps.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" "
            + "in ('ouabcdefghA') and ax.\"enrollmentstatus\" in ('ACTIVE','COMPLETED') limit 101";

    assertSql(expected, sql.getValue());
  }

  @Test
  void verifyGetEventsWithLastUpdatedTimeFieldParam() {
    mockEmptyRowSet();

    subject.getEvents(createRequestParamsWithTimeField("LAST_UPDATED"), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "ax.\"quarterly\" as quarterly,ax.\"ou\" as ou  from "
            + getTable(programA.getUid())
            + " as ax "
            + "where ((( ax.\"lastupdated\" >= '2000-01-01' and ax.\"lastupdated\" < '2000-04-01') )) and ax.\"uidlevel1\" "
            + "in ('ouabcdefghA') and ax.\"enrollmentstatus\" in ('ACTIVE','COMPLETED') limit 101";

    assertSql(expected, sql.getValue());
  }

  @Test
  void verifyGetEventsWithMissingValueEqFilter() {
    String expected = "ax.\"fWIAEtYVEGk\" is null";
    testIt(
        EQ,
        NV,
        Collections.singleton((capturedSql) -> assertThat(capturedSql, containsString(expected))));
  }

  @Test
  void verifyGetEventsWithMissingValueNeqFilter() {
    String expected = "ax.\"fWIAEtYVEGk\" is not null";
    testIt(
        NEQ,
        NV,
        Collections.singleton((capturedSql) -> assertThat(capturedSql, containsString(expected))));
  }

  @Test
  void verifyGetEventsWithMissingValueAndNumericValuesInFilter() {
    String numericValues = String.join(OPTION_SEP, "10", "11", "12");
    String expected =
        "(ax.\"fWIAEtYVEGk\" in ("
            + String.join(",", numericValues.split(OPTION_SEP))
            + ") or ax.\"fWIAEtYVEGk\" is null )";
    testIt(
        IN,
        numericValues + OPTION_SEP + NV,
        Collections.singleton((capturedSql) -> assertThat(capturedSql, containsString(expected))));
  }

  @Test
  void verifyGetEventsWithoutMissingValueAndNumericValuesInFilter() {
    String numericValues = String.join(OPTION_SEP, "10", "11", "12");
    String expected =
        "ax.\"fWIAEtYVEGk\" in (" + String.join(",", numericValues.split(OPTION_SEP)) + ")";
    testIt(
        IN,
        numericValues,
        Collections.singleton((capturedSql) -> assertThat(capturedSql, containsString(expected))));
  }

  @Test
  void verifyGetEventsWithOnlyMissingValueInFilter() {
    String expected = "ax.\"fWIAEtYVEGk\" is null";
    String unexpected = "(ax.\"fWIAEtYVEGk\" in (";
    testIt(
        IN,
        NV,
        List.of(
            (capturedSql) -> assertThat(capturedSql, containsString(expected)),
            (capturedSql) -> assertThat(capturedSql, not(containsString(unexpected)))));
  }

  @Test
  void verifyGetEventsWithOptionSetNoValueFilter() {
    mockEmptyRowSet();

    DataElement dataElement = createDataElement('a');
    QueryItem queryItem =
        new QueryItem(
            dataElement, programA, null, ValueType.TEXT, AggregationType.NONE, new OptionSet());
    queryItem.addFilter(new QueryFilter(QueryOperator.EQ, "D2__NOVALUE"));

    subject.getEvents(createRequestParams(queryItem), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    assertThat(sql.getValue(), containsString("\"" + dataElement.getUid() + "\" is null"));
  }

  @Test
  void verifyGetEventsWithOptionSetNvFilterIsLiteral() {
    mockEmptyRowSet();

    DataElement dataElement = createDataElement('a');
    QueryItem queryItem =
        new QueryItem(
            dataElement, programA, null, ValueType.TEXT, AggregationType.NONE, new OptionSet());
    queryItem.addFilter(new QueryFilter(QueryOperator.EQ, "NV"));

    subject.getEvents(createRequestParams(queryItem), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    assertThat(sql.getValue(), containsString("= 'NV'"));
  }

  @ParameterizedTest
  @CsvSource(
      delimiter = '|',
      quoteCharacter = '`',
      value = {
        "LIKE   | NV   | and %1$s like '%%NV%%'",
        "ILIKE  | NV   | and %1$s ilike '%%NV%%'",
        "SW     | NV   | and %1$s like 'NV%%'",
        "EW     | NV   | and %1$s like '%%NV'",
        "ILIKE  | a;NV | and %1$s ilike '%%a;NV%%'",
        "NLIKE  | NV   | (coalesce(%1$s, '') = '' or %1$s not like '%%NV%%')",
        "NILIKE | NV   | (coalesce(%1$s, '') = '' or %1$s not ilike '%%NV%%')",
        "IEQ    | NV   | and lower(%1$s) = 'nv'",
        "IEQ    | nv   | and lower(%1$s) = 'nv'",
        "NIEQ   | NV   | (coalesce(lower(%1$s), '') = '' or lower(%1$s) != 'nv')",
        "EQ     | nv   | and %1$s = 'nv'",
        "EQ     | NV   | and %1$s is null",
        "NEQ    | NV   | and %1$s is not null",
        "NEQ    | nv   | (coalesce(%1$s, '') = '' or %1$s != 'nv')"
      })
  void verifyGetEventsWithNvTextFilter(QueryOperator operator, String filter, String expected) {
    mockEmptyRowSet();

    subject.getEvents(
        createRequestParamsWithFilter(programStage, ValueType.TEXT, operator, filter),
        createGrid(),
        100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    assertThat(sql.getValue(), containsString(expected.formatted("ax.\"fWIAEtYVEGk\"")));
  }

  private void testIt(
      QueryOperator operator, String filter, Collection<Consumer<String>> assertions) {
    mockEmptyRowSet();

    subject.getEvents(
        createRequestParamsWithFilter(programStage, ValueType.INTEGER, operator, filter),
        createGrid(),
        100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertions.forEach(consumer -> consumer.accept(sql.getValue()));
  }

  @Test
  void verifyGetEventsWithProgramStageAndTextDataElement() {
    mockEmptyRowSet();

    subject.getEvents(createRequestParams(programStage, ValueType.TEXT), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "ax.\"quarterly\" as quarterly,ax.\"ou\" as ou,ax.\"fWIAEtYVEGk\"  from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA') and ax.\"ps\" = '"
            + programStage.getUid()
            + "' limit 101";

    assertSql(expected, sql.getValue());
  }

  @Test
  void verifyGetEventsWithProgramStageAndTextDataElementAndFilter() {
    mockEmptyRowSet();

    subject.getEvents(
        createRequestParamsWithFilter(programStage, ValueType.TEXT), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "ax.\"quarterly\" as quarterly,ax.\"ou\" as ou,ax.\"fWIAEtYVEGk\"  from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA') and ax.\"ps\" = '"
            + programStage.getUid()
            + "' and ax.\"fWIAEtYVEGk\" > '10' limit 101";

    assertSql(expected, sql.getValue());
  }

  @Test
  void verifyGetAggregatedEventQuery() {
    mockRowSet();

    when(rowSet.getString("fWIAEtYVEGk")).thenReturn("2000");
    when(rowSet.getString("ax.\"fWIAEtYVEGk\"")).thenReturn("2000");
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    Grid resultGrid =
        subject.getAggregatedEventData(
            createRequestParams(programStage, ValueType.INTEGER), createGrid(), 200000);

    assertThat(resultGrid.getRows(), hasSize(1));
    assertThat(resultGrid.getRow(0), hasSize(4));
    assertThat(resultGrid.getRow(0).get(0), is("2000"));
    assertThat(resultGrid.getRow(0).get(1), is("2017Q1"));
    assertThat(resultGrid.getRow(0).get(2), is("Sierra Leone"));
    assertThat(resultGrid.getRow(0).get(3), is(100));

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String expected =
        "select count(ax.\"event\") as value,ax.\"quarterly\" as quarterly,ax.\"ou\" as ou,ax.\"fWIAEtYVEGk\" from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA') and ax.\"ps\" = '"
            + programStage.getUid()
            + "' group by ax.\"quarterly\", ax.\"ou\", ax.\"fWIAEtYVEGk\" limit 200001";

    assertThat(sql.getValue(), is(expected));
  }

  @Test
  void verifyGetAggregatedEventQueryWithFilter() {

    when(rowSet.getString("fWIAEtYVEGk")).thenReturn("2000");
    when(rowSet.getString("ax.\"fWIAEtYVEGk\"")).thenReturn("2000");
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    mockRowSet();

    Grid resultGrid =
        subject.getAggregatedEventData(
            createRequestParamsWithFilter(programStage, ValueType.TEXT), createGrid(), 200000);

    assertThat(resultGrid.getRows(), hasSize(1));
    assertThat(resultGrid.getRow(0), hasSize(4));
    assertThat(resultGrid.getRow(0).get(0), is("2000"));
    assertThat(resultGrid.getRow(0).get(1), is("2017Q1"));
    assertThat(resultGrid.getRow(0).get(2), is("Sierra Leone"));
    assertThat(resultGrid.getRow(0).get(3), is(100));

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    String expected =
        "select count(ax.\"event\") as value,ax.\"quarterly\" as quarterly,ax.\"ou\" as ou,ax.\"fWIAEtYVEGk\" from "
            + getTable(programA.getUid())
            + " as ax where (ax.\"quarterly\" in ('2000Q1') ) and ax.\"uidlevel1\" in ('ouabcdefghA') and ax.\"ps\" = '"
            + programStage.getUid()
            + "' and ax.\"fWIAEtYVEGk\" > '10'"
            + " group by ax.\"quarterly\", ax.\"ou\", ax.\"fWIAEtYVEGk\" limit 200001";
    assertThat(sql.getValue(), is(expected));
  }

  @Test
  void verifyGetAggregatedEventQueryWithOrgUnitFilterPerLevelKeepsEveryLevel() {
    mockEmptyRowSet();
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    subject.getAggregatedEventData(
        createRequestParamsWithOrgUnitFilterPerLevel(programStage), createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertThat(
        sql.getValue(),
        containsString(
            "and (ax.\"uidlevel1\" in ('ouabcdefghA')  or ax.\"uidlevel2\" in ('ouabcdefghB') ) and ax.\"ps\" = '"
                + programStage.getUid()
                + "'"));
  }

  @Test
  void verifyExperimentalAggregatedEventQueryIncludesStageDateFilters() {
    mockEmptyRowSet();
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    QueryItem stageEventDateItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME),
            programA,
            null,
            ValueType.DATE,
            AggregationType.NONE,
            null);
    stageEventDateItem.setProgramStage(programStage);
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.GE, "2021-03-01"));
    stageEventDateItem.addFilter(new QueryFilter(QueryOperator.LE, "2021-05-31"));

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(AGGREGATE)
            .withOutputType(EventOutputType.EVENT)
            .withAggregateData(true)
            .addItem(stageEventDateItem)
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertThat(sql.getValue(), containsString("ax.\"occurreddate\" >= '2021-03-01'"));
    assertThat(sql.getValue(), containsString("ax.\"occurreddate\" <= '2021-05-31'"));
    assertThat(sql.getValue(), containsString("ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void aggregateStageScheduledDateUsesOnlyRequestedQuarters() {
    mockEmptyRowSet();
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);
    QueryItem date =
        stageScopedItem(EventAnalyticsColumnName.SCHEDULED_DATE_COLUMN_NAME, ValueType.DATE);
    new DateFilterHandler().applyPeriods(date, List.of("2022Q3", "2022Q1"));
    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(AGGREGATE)
            .addItem(date)
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    String where = sql.getValue();
    assertThat(
        where,
        containsString(
            "(ax.\"scheduleddate\" >= '2022-01-01' and ax.\"scheduleddate\" < '2022-04-01'"
                + " or ax.\"scheduleddate\" >= '2022-07-01' and ax.\"scheduleddate\" < '2022-10-01')"));
    assertThat(where, containsString("ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyAggregatedEventQueryRestrictsStageForStageEventStatusWithoutItems() {
    mockEmptyRowSet();
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(AGGREGATE)
            .withOutputType(EventOutputType.EVENT)
            .withAggregateData(true)
            .addItem(
                stageScopedItem(EventAnalyticsColumnName.EVENT_STATUS_COLUMN_NAME, ValueType.TEXT))
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertEquals(1, countMatches(sql.getValue(), "ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyAggregatedEventQueryRestrictsStageOnceForStageEventStatusWithItems() {
    mockEmptyRowSet();
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    QueryItem stageEventStatusItem =
        stageScopedItem(EventAnalyticsColumnName.EVENT_STATUS_COLUMN_NAME, ValueType.TEXT);
    stageEventStatusItem.addFilter(new QueryFilter(QueryOperator.IN, "ACTIVE;COMPLETED"));

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(AGGREGATE)
            .withOutputType(EventOutputType.EVENT)
            .withAggregateData(true)
            .addItem(stageEventStatusItem)
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertEquals(1, countMatches(sql.getValue(), "ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyEventQueryRestrictsStageForStageEventDateWithoutItems() {
    mockEmptyRowSet();

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(QUERY)
            .withOutputType(EventOutputType.EVENT)
            .addItem(
                stageScopedItem(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME, ValueType.DATE))
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertEquals(1, countMatches(sql.getValue(), "ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyAggregatedEventQueryRestrictsStageForStageDataElementWithoutItems() {
    mockEmptyRowSet();
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(AGGREGATE)
            .withOutputType(EventOutputType.EVENT)
            .withAggregateData(true)
            .addItem(stageScopedDataElementItem())
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertEquals(1, countMatches(sql.getValue(), "ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyEventQueryRestrictsStageForStageDataElementWithoutItems() {
    mockEmptyRowSet();

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(QUERY)
            .withOutputType(EventOutputType.EVENT)
            .addItem(stageScopedDataElementItem())
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertEquals(1, countMatches(sql.getValue(), "ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyEventCountRestrictsStageForStageDataElementWithoutItems() {
    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(QUERY)
            .withOutputType(EventOutputType.EVENT)
            .addItem(stageScopedDataElementItem())
            .build();

    subject.getEventCount(params);

    verify(jdbcTemplate).queryForObject(sql.capture(), eq(Long.class));

    assertEquals(1, countMatches(sql.getValue(), "ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyAggregatedEventQueryRestrictsStageOnceForFilteredStageDataElement() {
    mockEmptyRowSet();
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    QueryItem stageDataElementItem = stageScopedDataElementItem();
    stageDataElementItem.addFilter(new QueryFilter(QueryOperator.GT, "5"));

    EventQueryParams params =
        createRequestParamsBuilder()
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(AGGREGATE)
            .withOutputType(EventOutputType.EVENT)
            .withAggregateData(true)
            .addItem(stageDataElementItem)
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertEquals(1, countMatches(sql.getValue(), "ax.\"ps\" = '" + programStage.getUid() + "'"));
  }

  @Test
  void verifyFirstAggregationTypeSubquery() {
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);
    verifyFirstOrLastAggregationTypeSubquery(AnalyticsAggregationType.FIRST);
  }

  @Test
  void verifyLastAggregationTypeSubquery() {
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);
    verifyFirstOrLastAggregationTypeSubquery(AnalyticsAggregationType.LAST);
  }

  @ParameterizedTest
  @CsvSource({
    "FIRST,occurreddate,false",
    "FIRST,occurreddate,true",
    "LAST,occurreddate,false",
    "LAST,occurreddate,true",
    "FIRST,scheduleddate,false",
    "FIRST,scheduleddate,true",
    "LAST,scheduleddate,false",
    "LAST,scheduleddate,true"
  })
  void verifyFirstOrLastAggregationResolvesEndDateFromStageDateItem(
      AggregationType aggregationType, String dateColumn, boolean dateAsFilter) {
    mockEmptyRowSet();
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    QueryItem stageDateItem = createFebruaryStageDateItem(dateColumn);
    EventQueryParams params =
        createStageDateAggregateQuery(aggregationType, stageDateItem, dateAsFilter)
            .withAggregateData(true)
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    assertThat(
        sql.getValue(),
        containsString(
            "where ax.\"occurreddate\" >= '2016-02-28' and ax.\"occurreddate\" <= '2026-02-28'"));
    assertNull(params.getStartDate());
    assertNull(params.getEndDate());
  }

  @ParameterizedTest
  @EnumSource(
      value = AggregationType.class,
      names = {
        "FIRST", "FIRST_AVERAGE_ORG_UNIT", "FIRST_FIRST_ORG_UNIT",
        "LAST", "LAST_AVERAGE_ORG_UNIT", "LAST_LAST_ORG_UNIT"
      })
  void verifyStagePeriodFirstOrLastAggregation(AggregationType aggregationType) {
    verifyStagePeriodFirstOrLastAggregation(aggregationType, "occurreddate", false);
  }

  @ParameterizedTest
  @CsvSource({
    "FIRST,occurreddate,true", "LAST,occurreddate,true",
    "FIRST,scheduleddate,false", "LAST,scheduleddate,false",
    "FIRST,scheduleddate,true", "LAST,scheduleddate,true"
  })
  void verifyStagePeriodFirstOrLastAggregation(
      AggregationType aggregationType, String dateColumn, boolean dateAsFilter) {
    mockEmptyRowSet();
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    QueryItem dateItem = createFebruaryStageDateItem(dateColumn);
    EventQueryParams params =
        createStageDateAggregateQuery(aggregationType, dateItem, dateAsFilter)
            .withFirstOrLastStagePeriod(dateItem, PeriodDimension.of("202602"))
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);
    verify(jdbcTemplate).queryForRowSet(sql.capture());
    String query = sql.getValue();
    String innerQuery = query.substring(query.indexOf("row_number()"), query.indexOf(") as ax"));
    assertThat(innerQuery, containsString("ax.\"ps\" = '" + programStage.getUid() + "'"));
    assertThat(innerQuery, containsString("ax.\"" + dateColumn + "\" >= '2016-02-28'"));
    assertThat(innerQuery, containsString("ax.\"" + dateColumn + "\" < '2026-03-01'"));
    String order = aggregationType.isFirst() ? "asc" : "desc";
    assertThat(innerQuery, containsString("order by ax.\"" + dateColumn + "\" " + order));
    assertThat(query, not(containsString("2026-02-01")));
    assertThat(query, not(containsString("dps_stage")));
    if (!dateAsFilter) {
      assertThat(query, containsString("'202602'::text as \"" + dateColumn + "\""));
    }
    assertNull(params.getStartDate());
    assertNull(params.getEndDate());
    assertEquals(2, dateItem.getFilters().size());
  }

  @ParameterizedTest
  @EnumSource(
      value = AggregationType.class,
      names = {"FIRST", "LAST"})
  void verifyFirstOrLastSubqueryRanksAndCutsOffByPeriodDateField(AggregationType aggregationType) {
    mockEmptyRowSet();
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    List<PeriodDimension> months =
        Stream.of(
                "202201", "202202", "202203", "202204", "202205", "202206", "202207", "202208",
                "202209", "202210", "202211", "202212")
            .map(iso -> PeriodDimension.of(iso).setDateField(TimeField.ENROLLMENT_DATE.name()))
            .toList();
    EventQueryParams allMonths =
        new EventQueryParams.Builder(createFirstOrLastValueQuery())
            .withPeriods(months, "monthly")
            .withStartEndDatesForPeriods()
            .build();
    EventQueryParams march =
        new EventQueryParams.Builder(allMonths)
            .withPeriods(List.of(months.get(2)), "monthly")
            .withAggregationType(AnalyticsAggregationType.fromAggregationType(aggregationType))
            .build();

    subject.getAggregatedEventData(march, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    String query = sql.getValue();
    String innerQuery = query.substring(query.indexOf("row_number()"), query.indexOf(") as ax"));
    String order = aggregationType.isFirst() ? "asc" : "desc";
    assertThat(innerQuery, containsString("order by ax.\"enrollmentdate\" " + order));
    assertThat(
        innerQuery,
        containsString(
            "ax.\"enrollmentdate\" >= '2012-03-31' and ax.\"enrollmentdate\" < '2022-04-01'"));
  }

  @Test
  void verifyFirstOrLastSubquerySelectsStageOrgUnitLevelColumns() {
    mockEmptyRowSet();
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    QueryItem stageOuItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OU_COLUMN_NAME),
            programA,
            null,
            ValueType.ORGANISATION_UNIT,
            AggregationType.NONE,
            null);
    stageOuItem.setProgramStage(programStage);
    stageOuItem.addFilter(new QueryFilter(IN, "USER_ORGUNIT"));

    when(organisationUnitResolver.resolveOrgUnitsGroupedByLevel(
            any(EventQueryParams.class), eq(stageOuItem)))
        .thenReturn(
            Map.of(
                1, List.of(createOrganisationUnit('A')), 3, List.of(createOrganisationUnit('C'))));
    when(organisationUnitResolver.buildStageOuCteContext(
            eq(stageOuItem), any(EventQueryParams.class), any()))
        .thenReturn(new OrganisationUnitResolver.StageOuCteContext("ax.\"uidlevel3\"", "", ""));

    EventQueryParams params =
        new EventQueryParams.Builder(createFirstOrLastValueQuery()).addItem(stageOuItem).build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    String subquerySelect = getFirstOrLastSubquerySelect(sql.getValue());
    assertThat(subquerySelect, containsString("\"uidlevel1\""));
    assertThat(subquerySelect, containsString("\"uidlevel3\""));
  }

  @ParameterizedTest
  @CsvSource({
    "ENROLLMENT_OU,false",
    "ENROLLMENT_OU,true",
    "REGISTRATION_OU,false",
    "REGISTRATION_OU,true"
  })
  void verifyFirstOrLastSubquerySelectsTrackerOrgUnitColumn(
      TrackerOrgUnitDimension dimension, boolean asFilter) {
    mockEmptyRowSet();
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    List<OrganisationUnit> orgUnits = List.of(createOrganisationUnit('A'));
    EventQueryParams.Builder builder = new EventQueryParams.Builder(createFirstOrLastValueQuery());
    switch (dimension) {
      case ENROLLMENT_OU ->
          builder =
              asFilter
                  ? builder.withEnrollmentOuFilter(orgUnits)
                  : builder.withEnrollmentOuDimension(orgUnits);
      case REGISTRATION_OU ->
          builder =
              asFilter
                  ? builder.withRegistrationOuFilter(orgUnits)
                  : builder.withRegistrationOuDimension(orgUnits);
    }

    subject.getAggregatedEventData(builder.build(), createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    assertThat(
        getFirstOrLastSubquerySelect(sql.getValue()),
        containsString("\"" + dimension.getAnalyticsColumn() + "\""));
  }

  @Test
  void verifyLastLastOrgUnitAggregationTypeSubquery() {
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    DataElement deX = createDataElement('X');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withOrganisationUnits(List.of(createOrganisationUnit('A')))
            .withPeriods(createPeriodDimensions("202201"), PeriodTypeEnum.MONTHLY.getName())
            .addDimension(
                new BaseDimensionalObject(
                    "jkYhtGth12t",
                    DimensionType.ORGANISATION_UNIT_GROUP_SET,
                    "Facility type",
                    List.of(createOrganisationUnitGroup('A'))))
            .withOrganisationUnitMode(OrganisationUnitSelectionMode.SELECTED)
            .withValue(new Value(deX))
            .withProgram(programA)
            .withTableName(getTable(programA.getUid()))
            .withAggregationType(
                new AnalyticsAggregationType(AggregationType.LAST, AggregationType.LAST))
            .withAggregateData(true)
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String subquery =
        "from (select \"event\",ax.\"deabcdefghX\",\"ou\","
            + "\"monthly\",\"jkYhtGth12t\","
            + "row_number() over (partition by ax.\"ou\",ax.\"jkYhtGth12t\" "
            + "order by ax.\"occurreddate\" desc, ax.\"created\" desc) as pe_rank "
            + "from analytics_event_prabcdefghA as ax "
            + "where ax.\"occurreddate\" >= '2012-01-31' and ax.\"occurreddate\" <= '2022-01-31' "
            + "and ax.\"deabcdefghX\" is not null)";

    assertThat(params.isAggregationType(AggregationType.LAST), is(true));
    assertThat(sql.getValue(), containsString(subquery));
  }

  @Test
  void verifySortClauseHandlesProgramIndicators() {
    Program program = createProgram('P');
    ProgramIndicator piA = createProgramIndicator('A', program, ".", ".");
    piA.setUid("TLKx7vllb1I");

    ProgramIndicator piB = createProgramIndicator('B', program, ".", ".");
    piA.setUid("CCKx3gllb2P");

    OrganisationUnit ouA = createOrganisationUnit('A');
    List<PeriodDimension> periods = createPeriodDimensions("201501");

    DataElement deA = createDataElement('A');
    deA.setUid("ZE4cgllb2P");

    DataQueryParams params =
        DataQueryParams.newBuilder()
            .withDataType(DataType.NUMERIC)
            .withTableName("analytics")
            .withPeriodType(PeriodTypeEnum.QUARTERLY.getName())
            .withAggregationType(
                AnalyticsAggregationType.fromAggregationType(AggregationType.DEFAULT))
            .addDimension(
                new BaseDimensionalObject(
                    DATA_X_DIM_ID, DimensionType.PROGRAM_INDICATOR, getList(piA, piB)))
            .addFilter(
                new BaseDimensionalObject(
                    ORGUNIT_DIM_ID, DimensionType.ORGANISATION_UNIT, getList(ouA)))
            .addDimension(new BaseDimensionalObject(PERIOD_DIM_ID, DimensionType.DATA_X, periods))
            .addDimension(new BaseDimensionalObject(PERIOD_DIM_ID, DimensionType.PERIOD, periods))
            .build();

    EventQueryParams.Builder eventQueryParamsBuilder =
        new EventQueryParams.Builder(params)
            .withProgram(program)
            .addAscSortItem(new QueryItem(piA))
            .addDescSortItem(new QueryItem(piB))
            .addAscSortItem(new QueryItem(deA));

    String sql = subject.getAggregatedEnrollmentsSql(eventQueryParamsBuilder.build(), 100);

    assertThat(
        sql,
        containsString(
            "order by \""
                + piA.getUid()
                + "\" asc nulls last,\""
                + deA.getUid()
                + "\" asc nulls last,\""
                + piB.getUid()
                + "\""));
  }

  @Test
  void verifyGetAggregatedEventQueryWithMeasureCriteria() {

    when(rowSet.getString("fWIAEtYVEGk")).thenReturn("2000");
    when(rowSet.getString("ax.\"fWIAEtYVEGk\"")).thenReturn("2000");
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    mockRowSet();

    Grid resultGrid =
        subject.getAggregatedEventData(
            createRequestParamsMeasureCriteria(programStage, ValueType.TEXT), createGrid(), 200000);

    assertThat(resultGrid.getRows(), hasSize(1));
    assertThat(resultGrid.getRow(0), hasSize(4));
    assertThat(resultGrid.getRow(0).get(0), is("2000"));
    assertThat(resultGrid.getRow(0).get(1), is("2017Q1"));
    assertThat(resultGrid.getRow(0).get(2), is("Sierra Leone"));
    assertThat(resultGrid.getRow(0).get(3), is(100));

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    // Verify that the Measure criteria is applied to the query
    assertThat(sql.getValue().trim(), containsString("having"));
    assertThat(
        sql.getValue().trim(),
        containsString("round(count(ax.\"event\"), 10) > ('10.0')::numeric(38,10)"));
    assertThat(
        sql.getValue().trim(),
        containsString("round(count(ax.\"event\"), 10) < ('20.0')::numeric(38,10)"));
  }

  @Test
  void verifyGetAggregatedEventQueryUsesDatePeriodStructureForNonDefaultMonthlyPeriodDimension() {
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    mockEmptyRowSet();

    List<PeriodDimension> periods = createPeriodDimensions("202001");
    periods.forEach(period -> period.setDateField(TimeField.ENROLLMENT_DATE.name()));

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams(programStage, ValueType.INTEGER))
            .withPeriods(periods, "monthly")
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertThat(
        sql.getValue(),
        containsString(
            "(select \"monthly\" from analytics_rs_dateperiodstructure as dps_period where dps_period.\"dateperiod\" = date_trunc('month', ax.\"enrollmentdate\")::date) as \"monthly\""));
    assertThat(
        sql.getValue(),
        containsString(
            "group by (select \"monthly\" from analytics_rs_dateperiodstructure as dps_period where dps_period.\"dateperiod\" = date_trunc('month', ax.\"enrollmentdate\")::date), ax.\"ou\", ax.\"fWIAEtYVEGk\""));
  }

  @Test
  void verifyGetAggregatedEventQueryProjectsMultipleStaticDatePeriodDimensions() {
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    mockEmptyRowSet();

    List<PeriodDimension> periods = createPeriodDimensions("202001");
    periods.get(0).setDateField(TimeField.SCHEDULED_DATE.name());
    PeriodDimension lastUpdatedPeriod = createPeriodDimensions("202001").get(0);
    lastUpdatedPeriod.setDateField(TimeField.LAST_UPDATED.name());

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams(programStage, ValueType.INTEGER))
            .withPeriods(List.of(periods.get(0), lastUpdatedPeriod), "monthly")
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    // Both bucket expressions in SELECT
    assertThat(
        sql.getValue(),
        containsString(
            "(select \"monthly\" from analytics_rs_dateperiodstructure as dps_period where dps_period.\"dateperiod\" = date_trunc('month', ax.\"scheduleddate\")::date) as \"scheduleddate\""));
    assertThat(
        sql.getValue(),
        containsString(
            "(select \"monthly\" from analytics_rs_dateperiodstructure as dps_period where dps_period.\"dateperiod\" = date_trunc('month', ax.\"lastupdated\")::date) as \"lastupdated\""));
    // Both in GROUP BY
    assertThat(sql.getValue(), containsString("group by"));
    assertThat(
        sql.getValue(),
        containsString(
            "(select \"monthly\" from analytics_rs_dateperiodstructure as dps_period where dps_period.\"dateperiod\" = date_trunc('month', ax.\"scheduleddate\")::date)"));
    // Both date field bucket expressions appear in GROUP BY
    assertThat(
        sql.getValue(),
        containsString(
            "(select \"monthly\" from analytics_rs_dateperiodstructure as dps_period where dps_period.\"dateperiod\" = date_trunc('month', ax.\"lastupdated\")::date)"));
  }

  @Test
  void verifyGetAggregatedEventQueryUsesJoinBasedPeriodLookupForDoris() {
    DorisAnalyticsSqlBuilder dorisBuilder =
        new DorisAnalyticsSqlBuilder("internal", "doris-jdbc.jar");
    JdbcEventAnalyticsManager dorisSubject = createEventAnalyticsManager(dorisBuilder, "doris");

    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    mockEmptyRowSet();

    List<PeriodDimension> periods = createPeriodDimensions("202001");
    periods.forEach(period -> period.setDateField(TimeField.ENROLLMENT_DATE.name()));

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams(programStage, ValueType.INTEGER))
            .withPeriods(periods, "monthly")
            .build();

    dorisSubject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertThat(
        sql.getValue(),
        containsString(
            "left join analytics_rs_dateperiodstructure as dps_period_ax_enrollmentdate on dps_period_ax_enrollmentdate.`dateperiod` = cast(date_trunc(cast(ax.`enrollmentdate` as date), 'month') as date)"));
    assertThat(
        sql.getValue(), containsString("dps_period_ax_enrollmentdate.`monthly` as `monthly`"));
    assertThat(
        sql.getValue(),
        containsString(
            "group by dps_period_ax_enrollmentdate.`monthly`, ax.`ou`, ax.`fWIAEtYVEGk`"));
  }

  @ParameterizedTest
  @CsvSource({"doris,FIRST", "doris,LAST", "clickhouse,FIRST", "clickhouse,LAST"})
  void verifyFirstOrLastQueryOmitsJoinBasedPeriodLookup(
      String database, AggregationType aggregationType) {
    AnalyticsSqlBuilder joinLookupBuilder =
        "doris".equals(database)
            ? new DorisAnalyticsSqlBuilder("internal", "doris-jdbc.jar")
            : new ClickHouseAnalyticsSqlBuilder("dhis2");
    JdbcEventAnalyticsManager joinLookupSubject =
        createEventAnalyticsManager(joinLookupBuilder, database);

    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    mockEmptyRowSet();

    PeriodDimension period =
        PeriodDimension.of("202202").setDateField(TimeField.ENROLLMENT_DATE.name());

    EventQueryParams params =
        new EventQueryParams.Builder(createFirstOrLastValueQuery())
            .withPeriods(List.of(period), "monthly")
            .withAggregationType(AnalyticsAggregationType.fromAggregationType(aggregationType))
            .build();

    joinLookupSubject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    assertThat(sql.getValue(), not(containsString("dps_period")));
  }

  @Test
  void verifyAggregatedTextDimensionWrapsEmptyStringAsNullForClickHouse() {
    ClickHouseAnalyticsSqlBuilder clickHouseBuilder = new ClickHouseAnalyticsSqlBuilder("dhis2");
    JdbcEventAnalyticsManager clickHouseSubject =
        createEventAnalyticsManager(clickHouseBuilder, "clickhouse");
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);
    mockEmptyRowSet();

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams(programStage, ValueType.TEXT)).build();

    clickHouseSubject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    // SELECT and GROUP BY must both reference the nullif-wrapped column so '' folds into NULL.
    assertThat(countMatches(generatedSql, "nullif(ax.\"fwiaetyvegk\", '')"), is(2));
    // The SELECT column must keep an alias matching the item name so the row builder can read it.
    assertThat(generatedSql, containsString("nullif(ax.\"fwiaetyvegk\", '') as \"fwiaetyvegk\""));
  }

  @Test
  void verifyAggregatedTextDimensionKeepsRawColumnForPostgres() {
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);
    mockEmptyRowSet();

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams(programStage, ValueType.TEXT)).build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, not(containsString("nullif(ax.\"fwiaetyvegk\"")));
  }

  @Test
  void verifyNoValueInFilterMatchesEmptyStringForClickHouse() {
    ClickHouseAnalyticsSqlBuilder clickHouseBuilder = new ClickHouseAnalyticsSqlBuilder("dhis2");
    JdbcEventAnalyticsManager clickHouseSubject =
        createEventAnalyticsManager(clickHouseBuilder, "clickhouse");
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);
    mockEmptyRowSet();

    clickHouseSubject.getAggregatedEventData(
        optionSetNoValueParams(QueryOperator.IN), createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("nullif(ax.\"fwiaetyvegk\", '') is null"));
  }

  @Test
  void verifyNoValueEqFilterMatchesEmptyStringForClickHouse() {
    ClickHouseAnalyticsSqlBuilder clickHouseBuilder = new ClickHouseAnalyticsSqlBuilder("dhis2");
    JdbcEventAnalyticsManager clickHouseSubject =
        createEventAnalyticsManager(clickHouseBuilder, "clickhouse");
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);
    mockEmptyRowSet();

    clickHouseSubject.getAggregatedEventData(
        optionSetNoValueParams(QueryOperator.EQ), createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("nullif(ax.\"fwiaetyvegk\", '') is null"));
  }

  @Test
  void verifyNoValueInFilterKeepsRawColumnForPostgres() {
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);
    mockEmptyRowSet();

    subject.getAggregatedEventData(optionSetNoValueParams(QueryOperator.IN), createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("ax.\"fwiaetyvegk\" is null"));
    assertThat(generatedSql, not(containsString("nullif(ax.\"fwiaetyvegk\", '') is null")));
  }

  @Test
  void verifyGetEventsNoValueFilterMatchesEmptyStringForClickHouse() {
    ClickHouseAnalyticsSqlBuilder clickHouseBuilder = new ClickHouseAnalyticsSqlBuilder("dhis2");
    JdbcEventAnalyticsManager clickHouseSubject =
        createEventAnalyticsManager(clickHouseBuilder, "clickhouse");
    mockEmptyRowSet();

    clickHouseSubject.getEvents(optionSetNoValueParams(QueryOperator.IN), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("nullif(ax.\"fwiaetyvegk\", '') is null"));
  }

  /** Builds an aggregated event query whose option set item is filtered by the no-value keyword. */
  private EventQueryParams optionSetNoValueParams(QueryOperator operator) {
    EventQueryParams params = createRequestParams(programStage, ValueType.TEXT);
    QueryItem queryItem = params.getItems().get(0);
    queryItem.setOptionSet(new OptionSet());
    queryItem.addFilter(new QueryFilter(operator, "D2__NOVALUE"));

    return new EventQueryParams.Builder(params).build();
  }

  @Test
  void verifyGetAggregatedEventQueryUsesJoinBasedPeriodLookupForClickHouse() {
    ClickHouseAnalyticsSqlBuilder clickHouseBuilder = new ClickHouseAnalyticsSqlBuilder("dhis2");
    JdbcEventAnalyticsManager clickHouseSubject =
        createEventAnalyticsManager(clickHouseBuilder, "clickhouse");

    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    mockEmptyRowSet();

    List<PeriodDimension> periods = createPeriodDimensions("202001");
    periods.forEach(period -> period.setDateField(TimeField.ENROLLMENT_DATE.name()));

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams(programStage, ValueType.INTEGER))
            .withPeriods(periods, "monthly")
            .build();

    clickHouseSubject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    // ClickHouse cannot resolve correlated scalar subqueries that reference non-constant outer
    // columns; the period-bucket lookup is therefore emitted as a LEFT JOIN, mirroring Doris but
    // using ClickHouse identifier quoting and date functions.
    assertThat(
        sql.getValue(),
        containsString(
            "left join analytics_rs_dateperiodstructure as dps_period_ax_enrollmentdate "
                + "on dps_period_ax_enrollmentdate.\"dateperiod\" = "
                + "toDate(date_trunc('month', toDate(ax.\"enrollmentdate\")))"));
    assertThat(
        sql.getValue(), containsString("dps_period_ax_enrollmentdate.\"monthly\" as \"monthly\""));
    assertThat(
        sql.getValue(),
        containsString(
            "group by dps_period_ax_enrollmentdate.\"monthly\", ax.\"ou\", ax.\"fWIAEtYVEGk\""));

    // Postgres-only constructs must not leak into the ClickHouse SQL.
    assertThat(sql.getValue(), not(containsString("::date")));
    assertThat(sql.getValue(), not(containsString(" interval ")));
    assertThat(sql.getValue(), not(containsString("make_date")));
  }

  @Test
  void verifyEventProgramIndicatorCountUsesEventKeyedCte() {
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(false);
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    mockEmptyRowSet();
    ProgramIndicator programIndicator =
        createEventProgramIndicator("piEventCount", AggregationType.COUNT, "ou");
    stubProgramIndicatorExpression(programIndicator, "ou", "ou");
    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams(programIndicator, null))
            .withProgramStage(programStage)
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("with event_pi_candidates as ("));
    assertTrue(
        generatedSql.indexOf("event_pi_candidates as") < generatedSql.indexOf("pieventcount as"),
        "Candidate event CTE must be declared before EVENT PI CTEs: " + sql.getValue());
    assertThat(
        generatedSql,
        containsString(
            "pieventcount as ( select subax.event as event, count(ou) as value from "
                + "event_pi_candidates"
                + " as subax group by subax.event )"));
    String candidateSql = extractCte(generatedSql, "event_pi_candidates");
    assertThat(
        candidateSql,
        containsString("select ax.* from " + getTable(programA.getUid()).toLowerCase() + " as ax"));
    assertThat(candidateSql, containsString("ax.\"quarterly\" in ('2000q1')"));
    assertThat(candidateSql, containsString("ax.\"uidlevel1\" in ('ouabcdefgha')"));
    assertThat(
        candidateSql, containsString("and ax.\"ps\" = '" + programStage.getUid().toLowerCase()));
    assertThat(generatedSql, containsString(" left join pieventcount "));
    assertThat(generatedSql, containsString(".event = ax.event"));
    assertTrue(
        generatedSql.matches("(?s).*coalesce\\([a-z]{5}\\.value, 0\\) as pieventcount.*"),
        "EVENT count PI select should coalesce missing joined rows to zero: " + sql.getValue());
    assertThat(generatedSql, not(containsString("where event = ax.event")));
  }

  @Test
  void verifyEventProgramIndicatorFilterOnlyCountUsesEventKeyedCte() {
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(false);
    mockEmptyRowSet();
    EventQueryParams params = createEventProgramIndicatorFilterParams();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("with event_pi_candidates as"));
    assertThat(generatedSql, containsString("pieventfilter as"));
    assertThat(generatedSql, containsString("from event_pi_candidates as subax"));
    assertThat(
        extractCte(generatedSql, "event_pi_candidates"), not(containsString("pieventfilter")));
    assertThat(generatedSql, containsString(" left join pieventfilter "));
    assertTrue(
        generatedSql.matches("(?s).*coalesce\\([a-z]{5}\\.value, 0\\) >= 0.*"),
        "EVENT count PI filter should coalesce missing joined rows to zero: " + sql.getValue());
  }

  @Test
  void verifyEventProgramIndicatorCandidatesNotEmittedWithoutEligibleEventPiCte() {
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(false);
    mockEmptyRowSet();

    subject.getEvents(createRequestParams(), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    assertThat(sql.getValue().toLowerCase(), not(containsString("event_pi_candidates")));
  }

  @Test
  void verifyEventCountAppliesEnrollmentProgramIndicatorConditionThroughCte() {
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(true);
    ProgramIndicator programIndicator =
        createEventProgramIndicator("piEnrollCount", AggregationType.SUM, "complex");
    programIndicator.setAnalyticsType(AnalyticsType.ENROLLMENT);
    String psdePlaceholder = psdePlaceholder("piEnrollCount");
    when(programIndicatorService.getAnalyticsSqlDeferRelationshipCount(
            anyString(), eq(NUMERIC), eq(programIndicator), any(), any(), eq("subax")))
        .thenReturn(psdePlaceholder);
    when(programIndicatorService.getAnalyticsSql(
            anyString(), eq(NUMERIC), eq(programIndicator), any(), any()))
        .thenReturn(psdePlaceholder);
    QueryItem queryItem = createProgramIndicatorQueryItem(programIndicator);
    queryItem.addFilter(new QueryFilter(QueryOperator.GT, "5"));
    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams()).addItem(queryItem).build();

    subject.getEventCount(params);

    verify(jdbcTemplate).queryForObject(sql.capture(), eq(Long.class));

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, startsWith("with "));
    assertThat(generatedSql, containsString("pienrollcount as ("));
    assertThat(generatedSql, containsString("select count(1) "));
    assertTrue(
        generatedSql.matches("(?s).*[a-z]{5}\\.value > 5.*"),
        "The count must apply the condition to the joined PI CTE value: " + sql.getValue());
    assertThat(generatedSql, not(containsString("func_cte_var(")));
    assertThat(generatedSql, not(containsString("__psde_cte_placeholder__")));
    assertThat(generatedSql, not(containsString("__d2func__(")));
  }

  @Test
  void verifyEventCountDeclaresProgramIndicatorCandidatesCte() {
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(false);
    EventQueryParams params = createEventProgramIndicatorFilterParams();

    subject.getEventCount(params);

    verify(jdbcTemplate).queryForObject(sql.capture(), eq(Long.class));

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("with event_pi_candidates as"));
    assertThat(generatedSql, containsString("from event_pi_candidates as subax"));
    assertThat(generatedSql, containsString("select count(1) "));
    assertThat(generatedSql, containsString(" left join pieventfilter "));
    assertTrue(
        generatedSql.matches("(?s).*coalesce\\([a-z]{5}\\.value, 0\\) >= 0.*"),
        "The count must apply the condition to the joined PI CTE value: " + sql.getValue());
  }

  /** Placeholder the expression parser leaves for a stage data element of a program indicator. */
  private static String psdePlaceholder(String programIndicatorUid) {
    return "__PSDE_CTE_PLACEHOLDER__(psUid='PgmStgUid1', deUid='DataElmUid1', offset='0', boundaryHash='noboundaries', piUid='"
        + programIndicatorUid
        + "', replaceNulls='true')";
  }

  /** Event query filtered by an EVENT program indicator with the condition {@code >= 0}. */
  private EventQueryParams createEventProgramIndicatorFilterParams() {
    ProgramIndicator programIndicator =
        createEventProgramIndicator("piEventFilter", AggregationType.COUNT, "ou");
    stubProgramIndicatorExpression(programIndicator, "ou", "ou");
    QueryItem filterItem = createProgramIndicatorQueryItem(programIndicator);
    filterItem.addFilter(new QueryFilter(QueryOperator.GE, "0"));
    return new EventQueryParams.Builder(createRequestParams()).addItemFilter(filterItem).build();
  }

  @Test
  void verifyEventItemSelectColumnsKeepRequestOrderWhenMixingCteAndInlineItems() {
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    // On ClickHouse (no correlated subquery support) program indicators are rendered as CTEs while
    // plain data elements stay inline. The SELECT must keep the items in request order so the
    // positionally-read rows align with the grid headers, which are built in items order.
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(false);
    mockEmptyRowSet();

    ProgramIndicator programIndicator =
        createEventProgramIndicator("piFirstItem", AggregationType.SUM, "ou");
    stubProgramIndicatorExpression(programIndicator, "ou", "ou");

    QueryItem inlineDataElement =
        new QueryItem(dataElementA, programA, null, ValueType.INTEGER, AggregationType.SUM, null);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .addItem(createProgramIndicatorQueryItem(programIndicator)) // request item 0
            .addItem(inlineDataElement) // request item 1
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    int piSelectPos = generatedSql.indexOf("as pifirstitem");
    int inlineSelectPos = generatedSql.indexOf(dataElementA.getUid().toLowerCase());

    assertTrue(
        piSelectPos >= 0 && inlineSelectPos >= 0,
        "Both item columns must be present: " + sql.getValue());
    assertTrue(
        piSelectPos < inlineSelectPos,
        "Program indicator column must keep its request-order position before the inline data "
            + "element column: "
            + sql.getValue());
  }

  @Test
  void verifyEventQueryEnrollmentProgramIndicatorUsesCtePathToExpandPlaceholders() {
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(true);
    mockEmptyRowSet();
    ProgramIndicator programIndicator =
        createEventProgramIndicator("piEnrollComplex", AggregationType.SUM, "complex");
    programIndicator.setAnalyticsType(AnalyticsType.ENROLLMENT);

    String variablePlaceholder =
        "FUNC_CTE_VAR( type='vCreationDate', column='created', piUid='piEnrollComplex', psUid='null', offset='0')";
    String psdePlaceholder = psdePlaceholder("piEnrollComplex");
    String d2Placeholder =
        "__D2FUNC__(func='countIfValue', ps='PgmStgUid1', de='DataElmUid2', argType='val64', arg64='NQ==', hash='noboundaries', pi='piEnrollComplex')__";

    when(programIndicatorService.getAnalyticsSqlDeferRelationshipCount(
            anyString(), eq(NUMERIC), eq(programIndicator), any(), any(), eq("subax")))
        .thenReturn(variablePlaceholder + " + " + psdePlaceholder + " + " + d2Placeholder);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .addItem(createProgramIndicatorQueryItem(programIndicator))
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("pienrollcomplex as ( select sum("));
    assertThat(
        generatedSql,
        containsString("from analytics_enrollment_" + programA.getUid().toLowerCase()));
    assertThat(generatedSql, containsString("cross join pienrollcomplex"));
    assertTrue(
        generatedSql.matches("(?s).*coalesce\\([a-z]{5}\\.value, 0\\) as pienrollcomplex.*"),
        "ENROLLMENT PI select should read the joined PI CTE value: " + sql.getValue());
    assertThat(generatedSql, containsString("row_number() over (partition by enrollment"));
    assertThat(generatedSql, containsString("count(\"dataelmuid2\") as value"));
    assertThat(generatedSql, not(containsString("func_cte_var(")));
    assertThat(generatedSql, not(containsString("__psde_cte_placeholder__")));
    assertThat(generatedSql, not(containsString("__d2func__(")));
  }

  @Test
  void verifyPostgresEventProgramIndicatorKeepsInlineCorrelatedSubquery() {
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(true);
    mockEmptyRowSet();
    ProgramIndicator programIndicator =
        createEventProgramIndicator("piEventInline", AggregationType.COUNT, "1");
    stubProgramIndicatorExpression(programIndicator, "1", "1");

    subject.getEvents(createRequestParams(programIndicator, null), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, not(containsString("pieventinline as")));
    assertThat(generatedSql, not(containsString("event_pi_candidates")));
    assertThat(generatedSql, containsString("(select count(1) from analytics_event_"));
    assertThat(generatedSql, containsString("where event = ax.event"));
  }

  @Test
  void verifyEventProgramIndicatorWithInlineStageDataElementFilterUsesEventKeyedCte() {
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(false);
    mockEmptyRowSet();
    ProgramIndicator programIndicator =
        createEventProgramIndicator("rxNjqzJ7dkK", AggregationType.COUNT, "distinct ou");
    programIndicator.setFilter("#{edqlbukwRfQ.nhW3SZX9JaN} == 'Ongoing'");
    stubProgramIndicatorExpression(programIndicator, "distinct ou", "distinct ou");
    when(programIndicatorService.getAnalyticsSqlDeferRelationshipCount(
            eq("#{edqlbukwRfQ.nhW3SZX9JaN} == 'Ongoing'"),
            eq(org.hisp.dhis.analytics.DataType.BOOLEAN),
            eq(programIndicator),
            any(),
            any(),
            eq("subax")))
        .thenReturn(
            "coalesce(toString(case when subax.\"ps\" = 'edqlbukwRfQ' then \"nhW3SZX9JaN\" else null end), '') = 'Ongoing'");

    QueryItem queryItem = createProgramIndicatorQueryItem(programIndicator);
    queryItem.addFilter(new QueryFilter(QueryOperator.GE, "0"));
    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams()).addItem(queryItem).build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("with event_pi_candidates as"));
    assertThat(generatedSql, containsString("rxnjqzj7dkk as"));
    assertThat(
        generatedSql, containsString("select subax.event as event, count(distinct ou) as value"));
    assertThat(generatedSql, containsString("from event_pi_candidates as subax"));
    assertThat(generatedSql, containsString("case when subax.\"ps\" = 'edqlbukwrfq'"));
    assertThat(generatedSql, containsString(" left join rxnjqzj7dkk "));
    assertThat(generatedSql, containsString(".event = ax.event"));
    assertTrue(
        generatedSql.matches("(?s).*coalesce\\([a-z]{5}\\.value, 0\\) >= 0.*"),
        "EVENT count PI query-item filter should use the joined CTE value: " + sql.getValue());
    assertThat(generatedSql, not(containsString("where event = ax.event")));
  }

  @Test
  void verifyEventProgramIndicatorAverageWithInlineStageDataElementFilterUsesEventKeyedCte() {
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(false);
    mockEmptyRowSet();
    ProgramIndicator programIndicator =
        createEventProgramIndicator(
            "GxdhnY5wmHq",
            AggregationType.AVERAGE,
            "(#{A03MvHHogjR.UXz7xuGCEhU} + #{ZzYYXq4fJie.GQY2lXrypjO}) / V{event_count}");
    programIndicator.setFilter("V{event_count} > 0");

    String renderedExpression =
        "(coalesce(toFloat64(case when subax.\"ps\" = 'A03MvHHogjR' then \"UXz7xuGCEhU\" else null end), 0) "
            + "+ coalesce(toFloat64(case when subax.\"ps\" = 'ZzYYXq4fJie' then \"GQY2lXrypjO\" else null end), 0)) "
            + "/ nullif(cast((case when \"GQY2lXrypjO\" is not null then 1 else 0 end "
            + "+ case when \"UXz7xuGCEhU\" is not null then 1 else 0 end) as Float64), 0)";
    String renderedFilter =
        "nullif(cast((case when \"GQY2lXrypjO\" is not null then 1 else 0 end "
            + "+ case when \"UXz7xuGCEhU\" is not null then 1 else 0 end) as Float64), 0) > toFloat64(0)";
    stubProgramIndicatorExpression(
        programIndicator, programIndicator.getExpression(), renderedExpression);
    when(programIndicatorService.getAnalyticsSqlDeferRelationshipCount(
            eq(programIndicator.getFilter()),
            eq(org.hisp.dhis.analytics.DataType.BOOLEAN),
            eq(programIndicator),
            any(),
            any(),
            eq("subax")))
        .thenReturn(renderedFilter);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .addItem(createProgramIndicatorQueryItem(programIndicator))
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("with event_pi_candidates as"));
    assertThat(generatedSql, containsString("gxdhny5wmhq as"));
    assertThat(
        generatedSql,
        containsString("select subax.event as event, avg((coalesce(tofloat64(case when subax."));
    assertThat(generatedSql, containsString("from event_pi_candidates as subax"));
    assertThat(generatedSql, containsString(" where nullif(cast((case when \"gqy2lxrypjo\""));
    assertThat(generatedSql, containsString(" group by subax.event"));
    assertThat(generatedSql, containsString(" left join gxdhny5wmhq "));
    assertThat(generatedSql, containsString(".event = ax.event"));
    assertThat(generatedSql, containsString(".value as gxdhny5wmhq"));
    assertFalse(
        generatedSql.matches("(?s).*coalesce\\([a-z]{5}\\.value, 0\\).*"),
        "EVENT avg PI select should not coalesce the joined CTE value: " + sql.getValue());
    assertThat(generatedSql, not(containsString("where event = ax.event")));
  }

  @Test
  void verifyEventProgramIndicatorNonCountFilterDoesNotCoalesce() {
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(sqlBuilder.supportsCorrelatedSubquery()).thenReturn(false);
    mockEmptyRowSet();
    ProgramIndicator programIndicator =
        createEventProgramIndicator("piEventSum", AggregationType.SUM, "1");
    stubProgramIndicatorExpression(programIndicator, "1", "1");

    QueryItem filterItem = createProgramIndicatorQueryItem(programIndicator);
    filterItem.addFilter(new QueryFilter(QueryOperator.GE, "0"));
    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams()).addItemFilter(filterItem).build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("with event_pi_candidates as"));
    assertThat(generatedSql, containsString("pieventsum as"));
    assertThat(generatedSql, containsString("from event_pi_candidates as subax"));
    assertThat(generatedSql, containsString(".value >= 0"));
    assertFalse(
        generatedSql.matches("(?s).*coalesce\\([a-z]{5}\\.value, 0\\).*"),
        "Non-count EVENT PI filter should not coalesce its CTE value: " + sql.getValue());
  }

  @Test
  void verifyCoordinatesOnlyFilterTreatsEmptyStringAsNullForClickHouse() {
    // ClickHouse stores a missing coordinate as '' (not NULL), so a plain
    // "coalesce(col) is not null" filter matches every row. The column must be wrapped in
    // nullif(col, '') so empty strings are treated as NULL, matching Postgres.
    ClickHouseAnalyticsSqlBuilder clickHouseBuilder = new ClickHouseAnalyticsSqlBuilder("dhis2");
    JdbcEventAnalyticsManager clickHouseSubject =
        createEventAnalyticsManager(clickHouseBuilder, "clickhouse");
    mockEmptyRowSet();

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withCoordinatesOnly(true)
            .withCoordinateFields(List.of("eventgeometry"))
            .build();

    clickHouseSubject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(
        generatedSql, containsString("nullif(coalesce(ax.\"eventgeometry\"), '') is not null"));
  }

  @Test
  void verifyCoordinatesOnlyFilterKeepsPlainCoalesceForPostgres() {
    mockEmptyRowSet();

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withCoordinatesOnly(true)
            .withCoordinateFields(List.of("eventgeometry"))
            .build();

    subject.getEvents(params, createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue().toLowerCase();
    assertThat(generatedSql, containsString("coalesce(ax.\"eventgeometry\") is not null"));
    assertThat(generatedSql, not(containsString("nullif(coalesce(")));
  }

  @Test
  void verifyRelationshipEventProgramIndicatorKeepsInlineRelationshipPredicate() {
    when(mockSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    mockEmptyRowSet();
    ProgramIndicator programIndicator =
        createEventProgramIndicator("piRelEvent", AggregationType.COUNT, "1");
    stubProgramIndicatorExpression(programIndicator, "1", "1");
    RelationshipType relationshipType =
        createRelationshipType(
            RelationshipEntity.PROGRAM_STAGE_INSTANCE, RelationshipEntity.PROGRAM_STAGE_INSTANCE);

    subject.getEvents(createRequestParams(programIndicator, relationshipType), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String generatedSql = sql.getValue();
    assertThat(generatedSql, not(containsString("with pirelevent as")));
    assertThat(generatedSql, containsString("select count(1) from"));
    assertThat(
        generatedSql, containsString("where rty.relationshiptypeid = " + relationshipType.getId()));
    assertThat(generatedSql, containsString("ev2.uid = ax.event"));
  }

  private JdbcEventAnalyticsManager createEventAnalyticsManager(
      AnalyticsSqlBuilder builder, String analyticsDatabase) {
    when(config.getPropertyOrDefault(ANALYTICS_DATABASE, "")).thenReturn(analyticsDatabase);

    EventTimeFieldSqlRenderer timeCoordinateSelector = new EventTimeFieldSqlRenderer(builder);
    DefaultProgramIndicatorSubqueryBuilder programIndicatorSubqueryBuilder =
        new DefaultProgramIndicatorSubqueryBuilder(
            programIndicatorService, systemSettingsService, builder, dataElementService);
    programIndicatorSubqueryBuilder.init();
    filterBuilder = new QueryItemFilterBuilder(organisationUnitResolver, builder);
    StageQuerySqlFacade stageQuerySqlFacade =
        new DefaultStageQuerySqlFacade(
            new DefaultStageQueryItemClassifier(),
            new DefaultStageDatePeriodBucketSqlRenderer(builder),
            new DefaultStageOrgUnitSqlService(organisationUnitResolver, builder),
            builder);

    return new JdbcEventAnalyticsManager(
        jdbcTemplate,
        programIndicatorService,
        programIndicatorSubqueryBuilder,
        piDisagInfoInitializer,
        piDisagQueryGenerator,
        timeCoordinateSelector,
        executionPlanStore,
        systemSettingsService,
        config,
        builder,
        organisationUnitResolver,
        filterBuilder,
        stageQuerySqlFacade,
        new DateFieldPeriodBucketColumnResolver(builder),
        new FirstOrLastValueSubqueryRenderer(
            builder, timeCoordinateSelector, programIndicatorService, organisationUnitResolver));
  }

  private ProgramIndicator createEventProgramIndicator(
      String uid, AggregationType aggregationType, String expression) {
    ProgramIndicator programIndicator = new ProgramIndicator();
    programIndicator.setUid(uid);
    programIndicator.setProgram(programA);
    programIndicator.setAnalyticsType(AnalyticsType.EVENT);
    programIndicator.setAggregationType(aggregationType);
    programIndicator.setExpression(expression);
    return programIndicator;
  }

  private QueryItem createProgramIndicatorQueryItem(ProgramIndicator programIndicator) {
    return new QueryItem(
        programIndicator,
        programIndicator.getProgram(),
        null,
        ValueType.NUMBER,
        programIndicator.getAggregationType(),
        null);
  }

  private void stubProgramIndicatorExpression(
      ProgramIndicator programIndicator, String expression, String renderedSql) {
    when(programIndicatorService.getAnalyticsSqlDeferRelationshipCount(
            eq(expression), eq(NUMERIC), eq(programIndicator), any(), any(), eq("subax")))
        .thenReturn(renderedSql);
    when(programIndicatorService.getAnalyticsSql(
            eq(expression), eq(NUMERIC), eq(programIndicator), any(), any(), eq("subax")))
        .thenReturn(renderedSql);
  }

  private RelationshipType createRelationshipType(
      RelationshipEntity fromEntity, RelationshipEntity toEntity) {
    RelationshipType relationshipType = new RelationshipType();
    relationshipType.setId(12L);

    RelationshipConstraint from = new RelationshipConstraint();
    from.setRelationshipEntity(fromEntity);
    RelationshipConstraint to = new RelationshipConstraint();
    to.setRelationshipEntity(toEntity);

    relationshipType.setFromConstraint(from);
    relationshipType.setToConstraint(to);
    return relationshipType;
  }

  private String extractCte(String sql, String cteName) {
    String marker = cteName.toLowerCase() + " as (";
    int start = sql.indexOf(marker);
    assertTrue(start >= 0, "Expected CTE not found: " + cteName + " in " + sql);

    int openParen = sql.indexOf('(', start);
    int depth = 0;
    for (int i = openParen; i < sql.length(); i++) {
      char current = sql.charAt(i);
      if (current == '(') {
        depth++;
      } else if (current == ')') {
        depth--;
        if (depth == 0) {
          return sql.substring(start, i + 1);
        }
      }
    }

    throw new AssertionError("Could not parse CTE: " + cteName + " in " + sql);
  }

  private void verifyFirstOrLastAggregationTypeSubquery(
      AnalyticsAggregationType analyticsAggregationType) {
    DataElement deU = createDataElement('U');

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParamsWithFilter(ValueType.TEXT))
            .withValue(new Value(deU))
            .withAggregationType(analyticsAggregationType)
            .withAggregateData(true)
            .build();

    subject.getAggregatedEventData(params, createGrid(), 200000);

    verify(jdbcTemplate).queryForRowSet(sql.capture());

    String order = (analyticsAggregationType == AnalyticsAggregationType.LAST) ? "desc" : "asc";

    String expectedFirstOrLastSubquery =
        "from (select \"event\",ax.\""
            + deU.getUid()
            + "\",\"quarterly\",\"ou\",\"fWIAEtYVEGk\","
            + "row_number() over (partition by ax.\"ou\",ax.\"ao\" order by ax.\"occurreddate\" "
            + order
            + ", ax.\"created\" "
            + order
            + ") as pe_rank "
            + "from "
            + getTable(programA.getUid())
            + " as ax where ax.\"occurreddate\" >= '1990-03-31' "
            + "and ax.\"occurreddate\" <= '2000-03-31' and ax.\""
            + deU.getUid()
            + "\" is not null)";

    assertThat(sql.getValue(), containsString(expectedFirstOrLastSubquery));
  }

  @Test
  void verifyGetAggregatedEventDataRendersTimestampForDateQueryItem() {
    // Given: a QueryItem with DATE value type
    DataElement dateElement = createDataElement('D');
    dateElement.setUid("dateElement1");
    dateElement.setValueType(ValueType.DATE);

    QueryItem dateQueryItem =
        new QueryItem(dateElement, programA, null, ValueType.DATE, AggregationType.NONE, null);
    dateQueryItem.setProgramStage(programStage);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withPeriods(createPeriodDimensions("2000Q1"), "quarterly")
            .withOrganisationUnits(List.of(createOrganisationUnit('A')))
            .withProgram(programA)
            .withProgramStage(programStage)
            .withTableName(getTable(programA.getUid()))
            .addItem(dateQueryItem)
            .build();

    // Mock row set with a date value
    when(rowSet.next()).thenReturn(true).thenReturn(false);
    when(rowSet.getString("dateElement1")).thenReturn("2024-01-15");
    when(rowSet.getString("quarterly")).thenReturn("2024Q1");
    when(rowSet.getString("ou")).thenReturn("OrgUnit");
    when(rowSet.getInt("value")).thenReturn(1);
    when(piDisagInfoInitializer.getParamsWithDisaggregationInfo(any(EventQueryParams.class)))
        .thenAnswer(i -> i.getArguments()[0]);

    // When
    subject.getAggregatedEventData(params, createGrid(), 200000);

    // Then: verify renderTimestamp was called for the date value
    verify(sqlBuilder).renderTimestamp("2024-01-15");
  }

  @Test
  void verifyEventQuerySortByStageScopedEventDateOrdersByEventOccurredDate() {
    String actual =
        eventQuerySql(
            stageScopedItem(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME, ValueType.DATE),
            true);

    assertEventSortsOnOwnColumn(actual, "\"occurreddate\" asc nulls last");
  }

  @Test
  void verifyEventQuerySortByStageScopedScheduledDateOrdersByEventScheduledDate() {
    String actual =
        eventQuerySql(
            stageScopedItem(EventAnalyticsColumnName.SCHEDULED_DATE_COLUMN_NAME, ValueType.DATE),
            false);

    assertEventSortsOnOwnColumn(actual, "\"scheduleddate\" desc nulls last");
  }

  @Test
  void verifyEventQuerySortByStageScopedOrgUnitOrdersByEventOrgUnit() {
    String actual =
        eventQuerySql(
            stageScopedItem(EventAnalyticsColumnName.OU_COLUMN_NAME, ValueType.ORGANISATION_UNIT),
            true);

    assertEventSortsOnOwnColumn(actual, "\"ou\" asc nulls last");
  }

  @Test
  void verifyEventQuerySortByBareOrgUnitNameOrdersByEventOrgUnitName() {
    String actual = eventQuerySql(bareSortItem(EventAnalyticsColumnName.OU_NAME_COLUMN_NAME), true);

    assertEventSortsOnOwnColumn(actual, "\"ouname\" asc nulls last");
  }

  @Test
  void verifyEventQuerySortByBareOrgUnitCodeOrdersByEventOrgUnitCode() {
    String actual =
        eventQuerySql(bareSortItem(EventAnalyticsColumnName.OU_CODE_COLUMN_NAME), false);

    assertEventSortsOnOwnColumn(actual, "\"oucode\" desc nulls last");
  }

  @Test
  void verifyEventQuerySortByBareEventDateOrdersByEventOccurredDate() {
    String actual =
        eventQuerySql(bareSortItem(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME), true);

    assertEventSortsOnOwnColumn(actual, "\"occurreddate\" asc nulls last");
  }

  @Test
  void verifyEventQuerySortByBareScheduledDateOrdersByEventScheduledDate() {
    String actual =
        eventQuerySql(bareSortItem(EventAnalyticsColumnName.SCHEDULED_DATE_COLUMN_NAME), false);

    assertEventSortsOnOwnColumn(actual, "\"scheduleddate\" desc nulls last");
  }

  /**
   * Event sorting must read the event row's own column: no stage predicate and no join may be
   * introduced by the sort alone.
   */
  private void assertEventSortsOnOwnColumn(String sql, String expectedOrderBy) {
    assertThat(sql, containsString("order by " + expectedOrderBy));
    assertThat(sql, not(containsString("ax.\"ps\" = ")));
    assertThat(sql, not(containsString(" join ")));
  }

  private String eventQuerySql(QueryItem sortItem, boolean ascending) {
    mockEmptyRowSet();
    EventQueryParams.Builder params = createRequestParamsBuilder().withEndpointAction(QUERY);
    if (ascending) {
      params.addAscSortItem(sortItem);
    } else {
      params.addDescSortItem(sortItem);
    }

    subject.getEvents(params.build(), createGrid(), 100);

    verify(jdbcTemplate).queryForRowSet(sql.capture());
    return sql.getValue();
  }

  /**
   * Mirrors the item {@code DefaultQueryItemLocator} produces for {@code <stage>.EVENT_DATE} etc.
   */
  private QueryItem stageScopedItem(String columnName, ValueType valueType) {
    QueryItem item =
        new QueryItem(
            new BaseDimensionalItemObject(columnName),
            programA,
            null,
            valueType,
            AggregationType.NONE,
            null);
    item.setProgramStage(programStage);
    return item;
  }

  /**
   * Mirrors the item {@code DefaultQueryItemLocator} produces for {@code <stage>.<dataElement>}.
   */
  private QueryItem stageScopedDataElementItem() {
    QueryItem item =
        new QueryItem(
            createDataElement('a'), programA, null, ValueType.INTEGER, AggregationType.SUM, null);
    item.setProgramStage(programStage);
    return item;
  }

  private QueryItem bareSortItem(String columnName) {
    return new QueryItem(new BaseDimensionalItemObject(columnName));
  }

  private EventQueryParams createRequestParamsWithFilter(ValueType queryItemValueType) {
    EventQueryParams.Builder params =
        new EventQueryParams.Builder(createRequestParams(queryItemValueType));
    QueryItem queryItem = params.build().getItems().get(0);
    queryItem.addFilter(new QueryFilter(QueryOperator.GT, "10"));

    return params.build();
  }

  private EventQueryParams createFirstOrLastValueQuery() {
    return new EventQueryParams.Builder()
        .withProgram(programA)
        .withPeriods(createPeriodDimensions("2000Q1"), "quarterly")
        .withOrganisationUnits(List.of(createOrganisationUnit('A')))
        .withValue(new Value(createDataElement('U')))
        .withAggregationType(AnalyticsAggregationType.LAST)
        .withEndpointItem(EndpointItem.EVENT)
        .withEndpointAction(AGGREGATE)
        .withTableName(getTable(programA.getUid()))
        .withAggregateData(true)
        .build();
  }

  /** Returns the select list of the first/last value subquery, up to the ranking column. */
  private String getFirstOrLastSubquerySelect(String query) {
    return query.substring(query.indexOf("from (select"), query.indexOf("row_number()"));
  }

  private QueryItem createFebruaryStageDateItem(String dateColumn) {
    QueryItem item =
        new QueryItem(
            new BaseDimensionalItemObject(dateColumn),
            programA,
            null,
            ValueType.DATE,
            AggregationType.NONE,
            null);
    item.setProgramStage(programStage);
    item.addFilter(new QueryFilter(QueryOperator.GE, "2026-02-01"));
    item.addFilter(new QueryFilter(QueryOperator.LE, "2026-02-28"));
    item.addDimensionValue("202602");
    return item;
  }

  private EventQueryParams.Builder createStageDateAggregateQuery(
      AggregationType aggregationType, QueryItem stageDateItem, boolean dateAsFilter) {
    EventQueryParams.Builder builder =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withProgramStage(programStage)
            .withOrganisationUnits(List.of(createOrganisationUnit('A')))
            .withValue(new Value(createDataElement('U')))
            .withAggregationType(AnalyticsAggregationType.fromAggregationType(aggregationType))
            .withEndpointItem(EndpointItem.EVENT)
            .withEndpointAction(AGGREGATE)
            .withTableName(getTable(programA.getUid()));
    if (dateAsFilter) {
      builder.addItemFilter(stageDateItem);
    } else {
      builder.addItem(stageDateItem);
    }
    return builder;
  }

  private Grid createGrid() {
    return new ListGrid()
        .addHeader(new GridHeader("fWIAEtYVEGk", "Mode of discharge", ValueType.TEXT, false, true))
        .addHeader(new GridHeader("pe", "Period", ValueType.TEXT, false, true))
        .addHeader(new GridHeader("value", "Value", ValueType.NUMBER, false, true));
  }

  private void mockRowSet() {
    // Simulate one row only
    when(rowSet.next()).thenReturn(true).thenReturn(false);

    when(rowSet.getString("quarterly")).thenReturn("2017Q1");
    when(rowSet.getString("ou")).thenReturn("Sierra Leone");
    when(rowSet.getInt("value")).thenReturn(100);
  }

  private void assertSql(String expected, String actual) {
    expected = "select " + DEFAULT_COLUMNS_WITH_REGISTRATION + "," + expected;

    assertThat(actual, is(expected));
  }

  @Override
  String getTableName() {
    return TABLE_NAME;
  }
}
