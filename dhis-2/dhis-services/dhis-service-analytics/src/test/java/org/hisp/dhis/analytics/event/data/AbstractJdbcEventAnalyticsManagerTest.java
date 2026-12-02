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

import static org.apache.commons.lang3.StringUtils.EMPTY;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hisp.dhis.analytics.AnalyticsAggregationType.fromAggregationType;
import static org.hisp.dhis.analytics.DataType.NUMERIC;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.PERIOD_DIM_ID;
import static org.hisp.dhis.common.QueryOperator.EQ;
import static org.hisp.dhis.common.QueryOperator.IN;
import static org.hisp.dhis.common.QueryOperator.NE;
import static org.hisp.dhis.common.QueryOperator.NEQ;
import static org.hisp.dhis.common.QueryOperator.NIEQ;
import static org.hisp.dhis.common.QueryOperator.NILIKE;
import static org.hisp.dhis.common.RequestTypeAware.EndpointAction.AGGREGATE;
import static org.hisp.dhis.common.RequestTypeAware.EndpointItem.ENROLLMENT;
import static org.hisp.dhis.common.ValueType.BOOLEAN;
import static org.hisp.dhis.common.ValueType.NUMBER;
import static org.hisp.dhis.common.ValueType.TEXT;
import static org.hisp.dhis.system.util.SqlUtils.quote;
import static org.hisp.dhis.test.TestBase.createDataElement;
import static org.hisp.dhis.test.TestBase.createOption;
import static org.hisp.dhis.test.TestBase.createOptionSet;
import static org.hisp.dhis.test.TestBase.createOrganisationUnit;
import static org.hisp.dhis.test.TestBase.createPeriodDimensions;
import static org.hisp.dhis.test.TestBase.createProgram;
import static org.hisp.dhis.test.TestBase.createProgramIndicator;
import static org.hisp.dhis.test.TestBase.createProgramStage;
import static org.hisp.dhis.test.TestBase.getDate;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import javax.sql.rowset.RowSetMetaDataImpl;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.AnalyticsAggregationType;
import org.hisp.dhis.analytics.EventOutputType;
import org.hisp.dhis.analytics.analyze.ExecutionPlanStore;
import org.hisp.dhis.analytics.common.ColumnHeader;
import org.hisp.dhis.analytics.common.CteContext;
import org.hisp.dhis.analytics.common.ProgramIndicatorSubqueryBuilder;
import org.hisp.dhis.analytics.event.EventQueryParams;
import org.hisp.dhis.analytics.event.EventQueryParams.Builder;
import org.hisp.dhis.analytics.event.data.programindicator.DefaultProgramIndicatorSubqueryBuilder;
import org.hisp.dhis.analytics.event.data.programindicator.disag.PiDisagQueryGenerator;
import org.hisp.dhis.analytics.event.data.stage.DefaultStageDatePeriodBucketSqlRenderer;
import org.hisp.dhis.analytics.event.data.stage.DefaultStageOrgUnitSqlService;
import org.hisp.dhis.analytics.event.data.stage.DefaultStageQueryItemClassifier;
import org.hisp.dhis.analytics.event.data.stage.DefaultStageQuerySqlFacade;
import org.hisp.dhis.analytics.event.data.stage.StageQuerySqlFacade;
import org.hisp.dhis.analytics.table.EventAnalyticsColumnName;
import org.hisp.dhis.analytics.util.sql.SelectBuilder;
import org.hisp.dhis.common.AnalyticsCustomHeader;
import org.hisp.dhis.common.BaseDimensionalItemObject;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.common.DimensionalObject;
import org.hisp.dhis.common.FallbackCoordinateFieldType;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.GridHeader;
import org.hisp.dhis.common.QueryFilter;
import org.hisp.dhis.common.QueryItem;
import org.hisp.dhis.common.QueryOperator;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.commons.util.SqlHelper;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataelement.DataElementService;
import org.hisp.dhis.db.sql.AnalyticsSqlBuilder;
import org.hisp.dhis.db.sql.PostgreSqlAnalyticsSqlBuilder;
import org.hisp.dhis.db.sql.PostgreSqlBuilder;
import org.hisp.dhis.eventvisualization.Value;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DefaultDhisConfigurationProvider;
import org.hisp.dhis.option.OptionSet;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.period.PeriodTypeEnum;
import org.hisp.dhis.program.AnalyticsType;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramIndicator;
import org.hisp.dhis.program.ProgramIndicatorService;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.setting.SystemSettings;
import org.hisp.dhis.setting.SystemSettingsService;
import org.hisp.dhis.system.grid.ListGrid;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.rowset.ResultSetWrappingSqlRowSet;
import org.springframework.jdbc.support.rowset.SqlRowSet;

/**
 * @author Luciano Fiandesio
 */
@ExtendWith(MockitoExtension.class)
class AbstractJdbcEventAnalyticsManagerTest extends EventAnalyticsTest {
  @Mock private JdbcTemplate jdbcTemplate;

  @Mock private ProgramIndicatorService programIndicatorService;

  @Mock private ExecutionPlanStore executionPlanStore;

  @Mock private OrganisationUnitService organisationUnitService;
  @Mock private DataElementService dataElementService;

  @Mock private SystemSettingsService systemSettingsService;

  @Mock private DefaultDhisConfigurationProvider config;

  @Mock private SystemSettings systemSettings;

  @Mock private OrganisationUnitResolver organisationUnitResolver;

  @Mock private PiDisagQueryGenerator piDisagQueryGenerator;

  @Spy
  private ProgramIndicatorSubqueryBuilder programIndicatorSubqueryBuilder =
      new DefaultProgramIndicatorSubqueryBuilder(
          programIndicatorService,
          systemSettingsService,
          new PostgreSqlBuilder(),
          dataElementService);

  @Spy private AnalyticsSqlBuilder sqlBuilder = new PostgreSqlAnalyticsSqlBuilder();

  @Spy
  private EventTimeFieldSqlRenderer eventTimeFieldSqlRenderer =
      new EventTimeFieldSqlRenderer(sqlBuilder);

  @Spy
  private EnrollmentTimeFieldSqlRenderer enrollmentTimeFieldSqlRenderer =
      new EnrollmentTimeFieldSqlRenderer(sqlBuilder);

  private JdbcEventAnalyticsManager eventSubject;

  private Program programA;

  private DataElement dataElementA;

  private final Date from = getDate(2017, 10, 10);

  private final Date to = getDate(2018, 10, 10);

  private final UUID uuidA = UUID.fromString("c0d3661b-c7f6-48a0-8cf3-b1380cd005dd");

  private final UUID uuidB = UUID.fromString("1786142e-6d51-48e3-8bbe-9cc2a2836120");

  @BeforeEach
  void setUp() {
    programA = createProgram('A');
    dataElementA = createDataElement('A', ValueType.INTEGER, AggregationType.SUM);
    dataElementA.setUid("fWIAEtYVEGk");

    lenient()
        .when(config.getPropertyOrDefault(ConfigurationKey.ANALYTICS_DATABASE, ""))
        .thenReturn("postgresql");
    lenient().when(systemSettingsService.getCurrentSettings()).thenReturn(systemSettings);
    lenient().when(systemSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(false);

    QueryItemFilterBuilder filterBuilder =
        new QueryItemFilterBuilder(organisationUnitResolver, sqlBuilder);
    StageQuerySqlFacade stageQuerySqlFacade =
        new DefaultStageQuerySqlFacade(
            new DefaultStageQueryItemClassifier(),
            new DefaultStageDatePeriodBucketSqlRenderer(sqlBuilder),
            new DefaultStageOrgUnitSqlService(organisationUnitResolver, sqlBuilder),
            sqlBuilder);

    eventSubject =
        new JdbcEventAnalyticsManager(
            jdbcTemplate,
            programIndicatorService,
            programIndicatorSubqueryBuilder,
            null,
            piDisagQueryGenerator,
            eventTimeFieldSqlRenderer,
            executionPlanStore,
            systemSettingsService,
            config,
            sqlBuilder,
            organisationUnitResolver,
            filterBuilder,
            stageQuerySqlFacade,
            new DateFieldPeriodBucketColumnResolver(new PostgreSqlAnalyticsSqlBuilder()),
            new FirstOrLastValueSubqueryRenderer(
                sqlBuilder,
                eventTimeFieldSqlRenderer,
                programIndicatorService,
                organisationUnitResolver));
  }

  @Test
  void verifyGetSelectSqlWithProgramIndicator() {
    ProgramIndicator programIndicator = createProgramIndicator('A', programA, "9.0", null);
    QueryItem item = new QueryItem(programIndicator);
    eventSubject.getSelectSql(new QueryFilter(), item, from, to);

    verify(programIndicatorService)
        .getAnalyticsSql(programIndicator.getExpression(), NUMERIC, programIndicator, from, to);
  }

  @Test
  void verifyGetSelectSqlWithTextDataElementIgnoringCase() {
    DimensionalItemObject dio = new BaseDimensionalItemObject(dataElementA.getUid());

    QueryItem item = new QueryItem(dio);
    item.setValueType(ValueType.TEXT);

    QueryFilter queryFilter = new QueryFilter(QueryOperator.IEQ, "IEQ");

    String column = eventSubject.getSelectSql(queryFilter, item, from, to);

    assertThat(column, is("lower(ax.\"" + dataElementA.getUid() + "\")"));
  }

  @Test
  void verifyGetSelectSqlWithTextDataElement() {
    DimensionalItemObject dio = new BaseDimensionalItemObject(dataElementA.getUid());

    QueryItem item = new QueryItem(dio);
    item.setValueType(ValueType.TEXT);

    QueryFilter queryFilter = new QueryFilter(EQ, "EQ");

    String column = eventSubject.getSelectSql(queryFilter, item, from, to);

    assertThat(column, is("ax.\"" + dataElementA.getUid() + "\""));
  }

  @Test
  void verifyGetSelectSqlWithNonTextDataElement() {
    DimensionalItemObject dio = new BaseDimensionalItemObject(dataElementA.getUid());

    QueryItem item = new QueryItem(dio);
    item.setValueType(NUMBER);

    String column = eventSubject.getSelectSql(new QueryFilter(), item, from, to);

    assertThat(column, is("ax.\"" + dataElementA.getUid() + "\""));
  }

  @Test
  void verifyGetCoordinateColumn() {
    DimensionalItemObject dio = new BaseDimensionalItemObject(dataElementA.getUid());
    QueryItem item = new QueryItem(dio);

    String column = eventSubject.getCoordinateColumn(item).asSql();

    String colName = quote(item.getItemName());

    assertThat(
        column,
        is(
            "'[' || round(ST_X("
                + colName
                + ")::numeric, 6) || ',' || round(ST_Y("
                + colName
                + ")::numeric, 6) || ']' as "
                + colName));
  }

  @Test
  void verifyGetColumn() {
    DimensionalItemObject dio = new BaseDimensionalItemObject(dataElementA.getUid());

    QueryItem item = new QueryItem(dio);

    String column = eventSubject.getColumn(item);

    assertThat(column, is("ax.\"" + dataElementA.getUid() + "\""));
  }

  @Test
  void verifyGetColumnAndAliasUsesStageOuResolvedColumnForAggregate() {
    QueryItem stageOuItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OU_COLUMN_NAME),
            programA,
            null,
            ValueType.ORGANISATION_UNIT,
            AggregationType.NONE,
            null);
    stageOuItem.setProgramStage(programStage);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams()).addItem(stageOuItem).build();

    when(organisationUnitResolver.buildStageOuCteContext(stageOuItem, params, "ax"))
        .thenReturn(new OrganisationUnitResolver.StageOuCteContext("ax.\"uidlevel1\"", "", ""));

    ColumnAndAlias columnAndAlias =
        eventSubject.getColumnAndAlias(stageOuItem, params, false, true);

    assertThat(columnAndAlias.asSql(), is("ax.\"uidlevel1\" as \"ou\""));
  }

  @Test
  void verifyGetColumnAndAliasKeepsStageOuColumnOnEventTableWhenEnrollmentOuJoined() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    QueryItem stageOuItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OU_COLUMN_NAME),
            programA,
            null,
            ValueType.ORGANISATION_UNIT,
            AggregationType.NONE,
            null);
    stageOuItem.setProgramStage(programStage);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .addItem(stageOuItem)
            .withEnrollmentOuDimension(List.of(ouA))
            .build();

    when(organisationUnitResolver.buildStageOuCteContext(stageOuItem, params, "ax"))
        .thenReturn(new OrganisationUnitResolver.StageOuCteContext("ax.\"uidlevel1\"", "", ""));

    ColumnAndAlias columnAndAlias =
        eventSubject.getColumnAndAlias(stageOuItem, params, false, true);

    assertThat(columnAndAlias.asSql(), is("ax.\"uidlevel1\" as \"ou\""));
  }

  @Test
  void verifyGetColumnAndAliasUsesPeriodBucketForStageDateDimension() {
    QueryItem stageDateItem =
        new QueryItem(
                new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME),
                programA,
                null,
                ValueType.DATE,
                AggregationType.NONE,
                null)
            .withCustomHeader(AnalyticsCustomHeader.forEventDate(programStage));
    stageDateItem.setProgramStage(programStage);
    stageDateItem.addDimensionValue("2021");

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams()).addItem(stageDateItem).build();

    ColumnAndAlias selectColumnAndAlias =
        eventSubject.getColumnAndAlias(stageDateItem, params, false, true);
    ColumnAndAlias groupByColumnAndAlias =
        eventSubject.getColumnAndAlias(stageDateItem, params, true, true);

    String expectedExpression =
        "(select \"yearly\" from analytics_rs_dateperiodstructure as dps_stage where dps_stage."
            + "\"dateperiod\" = cast(ax.\"occurreddate\" as date))";
    assertThat(selectColumnAndAlias.asSql(), is(expectedExpression + " as \"occurreddate\""));
    assertThat(groupByColumnAndAlias.asSql(), is(expectedExpression));
  }

  @Test
  void verifyGetColumnAndAliasUsesStageDateExpressionForDorisOnHighPerformanceDb() {
    QueryItem stageDateItem =
        new QueryItem(
                new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME),
                programA,
                null,
                ValueType.DATE,
                AggregationType.NONE,
                null)
            .withCustomHeader(AnalyticsCustomHeader.forEventDate(programStage));
    stageDateItem.setProgramStage(programStage);
    stageDateItem.addDimensionValue("2021");

    when(sqlBuilder.renderStageDatePeriodBucket(any(), any()))
        .thenReturn(Optional.of("date_format(cast(ax.\"occurreddate\" as date), '%Y')"));

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams()).addItem(stageDateItem).build();

    ColumnAndAlias selectColumnAndAlias =
        eventSubject.getColumnAndAlias(stageDateItem, params, false, true);
    ColumnAndAlias groupByColumnAndAlias =
        eventSubject.getColumnAndAlias(stageDateItem, params, true, true);

    assertThat(
        selectColumnAndAlias.asSql(),
        is("date_format(cast(ax.\"occurreddate\" as date), '%Y') as \"occurreddate\""));
    assertThat(
        groupByColumnAndAlias.asSql(), is("date_format(cast(ax.\"occurreddate\" as date), '%Y')"));
  }

  @Test
  void verifyGetColumnAndAliasUsesPeriodBucketForStageScheduledDateDimension() {
    QueryItem stageDateItem =
        new QueryItem(
                new BaseDimensionalItemObject(EventAnalyticsColumnName.SCHEDULED_DATE_COLUMN_NAME),
                programA,
                null,
                ValueType.DATE,
                AggregationType.NONE,
                null)
            .withCustomHeader(AnalyticsCustomHeader.forScheduledDate(programStage));
    stageDateItem.setProgramStage(programStage);
    stageDateItem.addDimensionValue("2021");

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams()).addItem(stageDateItem).build();

    ColumnAndAlias selectColumnAndAlias =
        eventSubject.getColumnAndAlias(stageDateItem, params, false, true);
    ColumnAndAlias groupByColumnAndAlias =
        eventSubject.getColumnAndAlias(stageDateItem, params, true, true);

    String expectedExpression =
        "(select \"yearly\" from analytics_rs_dateperiodstructure as dps_stage where dps_stage."
            + "\"dateperiod\" = cast(ax.\"scheduleddate\" as date))";
    assertThat(selectColumnAndAlias.asSql(), is(expectedExpression + " as \"scheduleddate\""));
    assertThat(groupByColumnAndAlias.asSql(), is(expectedExpression));
  }

  @Test
  void verifyGetColumnAndAliasUsesEventStatusColumnForStageEventStatusDimension() {
    QueryItem stageStatusItem =
        new QueryItem(
                new BaseDimensionalItemObject(EventAnalyticsColumnName.EVENT_STATUS_COLUMN_NAME),
                programA,
                null,
                ValueType.TEXT,
                AggregationType.NONE,
                null)
            .withCustomHeader(AnalyticsCustomHeader.forEventStatus(programStage));
    stageStatusItem.setProgramStage(programStage);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams()).addItem(stageStatusItem).build();

    ColumnAndAlias selectColumnAndAlias =
        eventSubject.getColumnAndAlias(stageStatusItem, params, false, true);
    ColumnAndAlias groupByColumnAndAlias =
        eventSubject.getColumnAndAlias(stageStatusItem, params, true, true);

    assertThat(selectColumnAndAlias.asSql(), is("ax.\"eventstatus\""));
    assertThat(groupByColumnAndAlias.asSql(), is("ax.\"eventstatus\""));
  }

  @Override
  String getTableName() {
    return "";
  }

  @Test
  void verifyGetAggregateClauseWithBooleanValue() {
    DataElement booleanElement = createDataElement('A');
    booleanElement.setValueType(BOOLEAN);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withValue(new Value(booleanElement))
            .build();

    AbstractJdbcEventAnalyticsManager.AggregateClause clause =
        eventSubject.getAggregateClause(params);

    assertThat(clause.sql(), is("sum(ax.\"" + booleanElement.getUid() + "\")"));
  }

  @Test
  void verifyGetAggregateClauseWithValue() {
    DataElement de = new DataElement();

    de.setUid(dataElementA.getUid());
    de.setAggregationType(AggregationType.SUM);
    de.setValueType(NUMBER);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withValue(new Value(de))
            .withAggregationType(AnalyticsAggregationType.SUM)
            .build();

    AbstractJdbcEventAnalyticsManager.AggregateClause clause =
        eventSubject.getAggregateClause(params);

    assertThat(clause.sql(), is("sum(ax.\"fWIAEtYVEGk\")"));
  }

  @Test
  void verifyGetAggregateClauseWithValueFails() {
    DataElement de = new DataElement();

    de.setAggregationType(AggregationType.CUSTOM);
    de.setValueType(NUMBER);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withValue(new Value(de))
            .withAggregationType(fromAggregationType(AggregationType.CUSTOM))
            .build();

    assertThrows(NullPointerException.class, () -> eventSubject.getAggregateClause(params));
  }

  @ParameterizedTest
  @MethodSource("noAggregationTestCases")
  void verifyGetAggregateClauseWithNoAggregation(
      AggregationType valueAggregationType, AggregationType overrideAggregationType) {
    DataElement de = new DataElement();

    de.setUid(dataElementA.getUid());
    de.setAggregationType(valueAggregationType);
    de.setValueType(NUMBER);

    EventQueryParams.Builder paramsBuilder =
        new EventQueryParams.Builder(createRequestParams()).withValue(new Value(de));

    // Apply override aggregation if specified
    if (overrideAggregationType != null) {
      paramsBuilder.withAggregationType(
          AnalyticsAggregationType.fromAggregationType(overrideAggregationType));
    }

    EventQueryParams params = paramsBuilder.build();

    AbstractJdbcEventAnalyticsManager.AggregateClause clause =
        eventSubject.getAggregateClause(params);

    assertThat(clause.sql(), is("null"));
  }

  private static Stream<Arguments> noAggregationTestCases() {
    return Stream.of(
        // Test case 1: Both value and override are NONE
        Arguments.of(AggregationType.NONE, AggregationType.NONE),

        // Test case 2: Value is NONE, no override
        Arguments.of(AggregationType.NONE, null),

        // Test case 3: Value is SUM, override is NONE
        Arguments.of(AggregationType.SUM, AggregationType.NONE));
  }

  @Test
  void verifyGetAggregateClauseWithEventFallback() {
    DataElement de = new DataElement();

    de.setAggregationType(AggregationType.NONE);
    de.setValueType(TEXT);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withValue(new Value(de))
            .withAggregationType(fromAggregationType(AggregationType.CUSTOM))
            .withOutputType(EventOutputType.EVENT)
            .build();

    AbstractJdbcEventAnalyticsManager.AggregateClause aggregateClause =
        eventSubject.getAggregateClause(params);

    assertEquals("count(ax.\"event\")", aggregateClause.sql());
  }

  @Test
  void verifyGetAggregateClauseWithEnrollmentFallback() {
    DataElement de = new DataElement();

    de.setAggregationType(AggregationType.SUM);
    de.setValueType(TEXT);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withValue(new Value(de))
            .withAggregationType(fromAggregationType(AggregationType.CUSTOM))
            .withOutputType(EventOutputType.ENROLLMENT)
            .build();

    AbstractJdbcEventAnalyticsManager.AggregateClause aggregateClause =
        eventSubject.getAggregateClause(params);

    assertEquals("count(distinct ax.\"enrollment\")", aggregateClause.sql());
  }

  @Test
  void verifyGetAggregateClauseWithProgramIndicator() {
    ProgramIndicator programIndicator = createProgramIndicator('A', programA, "9.0", null);
    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withProgramIndicator(programIndicator)
            .build();

    when(programIndicatorService.getAnalyticsSql(
            programIndicator.getExpression(),
            NUMERIC,
            programIndicator,
            params.getEarliestStartDate(),
            params.getLatestEndDate()))
        .thenReturn("select * from table");

    AbstractJdbcEventAnalyticsManager.AggregateClause clause =
        eventSubject.getAggregateClause(params);

    assertThat(clause.sql(), is("avg(select * from table)"));
  }

  @Test
  void verifyGetAggregateClauseWithProgramIndicatorAndCustomAggregationType() {
    ProgramIndicator programIndicator = createProgramIndicator('A', programA, "9.0", null);
    programIndicator.setAggregationType(AggregationType.CUSTOM);

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withProgramIndicator(programIndicator)
            .withAggregationType(fromAggregationType(programIndicator.getAggregationTypeFallback()))
            .build();

    when(programIndicatorService.getAnalyticsSql(
            programIndicator.getExpression(),
            NUMERIC,
            programIndicator,
            params.getEarliestStartDate(),
            params.getLatestEndDate()))
        .thenReturn("select * from table");

    AbstractJdbcEventAnalyticsManager.AggregateClause clause =
        eventSubject.getAggregateClause(params);

    assertThat(clause.sql(), is("(select * from table)"));
  }

  @Test
  void verifyGetAggregateClauseWithEnrollmentDimension() {
    ProgramIndicator programIndicator = createProgramIndicator('A', programA, "9.0", null);
    programIndicator.setAnalyticsType(AnalyticsType.ENROLLMENT);
    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withProgramIndicator(programIndicator)
            .build();

    when(programIndicatorService.getAnalyticsSql(
            programIndicator.getExpression(),
            NUMERIC,
            programIndicator,
            params.getEarliestStartDate(),
            params.getLatestEndDate()))
        .thenReturn("select * from table");

    AbstractJdbcEventAnalyticsManager.AggregateClause clause =
        eventSubject.getAggregateClause(params);

    assertThat(clause.sql(), is("avg(select * from table)"));
  }

  @Test
  void
      verifyGetColumnsWithAttributeOrgUnitTypeAndCoordinatesReturnsFetchesCoordinatesFromOrgUnits() {
    DataElement deA = createDataElement('A', ValueType.ORGANISATION_UNIT, AggregationType.NONE);
    DimensionalObject periods =
        new BaseDimensionalObject(
            PERIOD_DIM_ID, DimensionType.PERIOD, createPeriodDimensions("201701"));

    DimensionalObject orgUnits =
        new BaseDimensionalObject(
            ORGUNIT_DIM_ID,
            DimensionType.ORGANISATION_UNIT,
            "ouA",
            List.of(createOrganisationUnit('A')));

    QueryItem qiA = new QueryItem(deA, null, deA.getValueType(), deA.getAggregationType(), null);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .addDimension(periods)
            .addDimension(orgUnits)
            .addItem(qiA)
            .withCoordinateFields(List.of(deA.getUid()))
            .withSkipData(true)
            .withSkipMeta(false)
            .build();

    List<String> columns = this.eventSubject.getSelectColumns(params, false);

    assertThat(columns, hasSize(3));
    assertThat(
        columns,
        containsInAnyOrder(
            "ax.\"pe\" as pe",
            "ax.\"ou\" as ou",
            "'[' || round(ST_X(ST_Centroid(\""
                + deA.getUid()
                + "_geom"
                + "\"))::numeric, 6) || ',' || round(ST_Y(ST_Centroid(\""
                + deA.getUid()
                + "_geom"
                + "\"))::numeric, 6) || ']' as \""
                + deA.getUid()
                + "_geom"
                + "\""));
  }

  @Test
  void
      verifyGetWhereClauseWithAttributeOrgUnitTypeAndCoordinatesReturnsFetchesCoordinatesFromOrgUnite() {
    DataElement deA = createDataElement('A', ValueType.ORGANISATION_UNIT, AggregationType.NONE);
    DimensionalObject periods =
        new BaseDimensionalObject(
            PERIOD_DIM_ID, DimensionType.PERIOD, createPeriodDimensions("201701"));

    DimensionalObject orgUnits =
        new BaseDimensionalObject(
            ORGUNIT_DIM_ID,
            DimensionType.ORGANISATION_UNIT,
            "ouA",
            List.of(createOrganisationUnit('A')));

    QueryItem qiA = new QueryItem(deA, null, deA.getValueType(), deA.getAggregationType(), null);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .addDimension(periods)
            .addDimension(orgUnits)
            .addItem(qiA)
            .withCoordinateFields(List.of(deA.getUid()))
            .withSkipData(true)
            .withSkipMeta(false)
            .withStartDate(new Date())
            .withEndDate(new Date())
            // the not null condition is only triggered by this flag (or
            // withGeometry) being true
            .withCoordinatesOnly(true)
            .build();

    String whereClause = this.eventSubject.getWhereClause(params);

    assertThat(
        whereClause,
        containsString("and coalesce(ax.\"" + deA.getUid() + "_geom" + "\") is not null"));
  }

  @Test
  void testGetWhereClauseWithMultipleOrgUnitDescendantsAtSameLevel() {
    DimensionalObject periods =
        new BaseDimensionalObject(
            PERIOD_DIM_ID, DimensionType.PERIOD, createPeriodDimensions("201801"));

    DimensionalObject multipleOrgUnitsSameLevel =
        new BaseDimensionalObject(
            ORGUNIT_DIM_ID,
            DimensionType.ORGANISATION_UNIT,
            "uidlevel1",
            "Level 1",
            List.of(
                createOrganisationUnit('A'),
                createOrganisationUnit('B'),
                createOrganisationUnit('C')));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .addDimension(periods)
            .addDimension(multipleOrgUnitsSameLevel)
            .withSkipData(true)
            .withSkipMeta(false)
            .withStartDate(new Date())
            .withEndDate(new Date())
            .build();

    String whereClause = this.eventSubject.getWhereClause(params);

    assertThat(
        whereClause,
        containsString("and ax.\"uidlevel1\" in ('ouabcdefghA','ouabcdefghB','ouabcdefghC')"));
  }

  @Test
  void testValidCoordinatesFieldInSqlWhereClauseForEvent() {
    EventQueryParams params =
        getEventQueryParamsForCoordinateFieldsTest(
            List.of("enrollmentgeometry", "eventgeometry", "tegeometry", "ougeometry"));

    String whereClause = this.eventSubject.getWhereClause(params);

    assertThat(
        whereClause,
        containsString(
            "coalesce(ax.\"enrollmentgeometry\",ax.\"eventgeometry\",ax.\"tegeometry\",ax.\"ougeometry\") is not null"));
  }

  @Test
  void testMissingPsiGeometryInDefaultCoordinatesFieldInSqlSelectClause() {
    EventQueryParams params =
        getEventQueryParamsForCoordinateFieldsTest(
            List.of("enrollmentgeometry", "tegeometry", "ougeometry"));

    String whereClause = this.eventSubject.getSelectClause(params);

    assertThat(
        whereClause,
        containsString("coalesce(ax.\"enrollmentgeometry\",ax.\"tegeometry\",ax.\"ougeometry\")"));
  }

  @Test
  void testValidExplicitCoordinatesFieldInSqlSelectClause() {
    EventQueryParams params =
        getEventQueryParamsForCoordinateFieldsTest(List.of("ougeometry", "eventgeometry"));

    String whereClause = this.eventSubject.getSelectClause(params);

    assertThat(whereClause, containsString("coalesce(ax.\"ougeometry\",ax.\"eventgeometry\")"));
  }

  @Test
  void testGetCoalesceReturnsDefaultColumnNameWhenCoordinateFieldIsEmpty() {
    String sql =
        this.eventSubject.getCoalesce(
            List.of(), FallbackCoordinateFieldType.EVENT_GEOMETRY.getValue());

    assertEquals(FallbackCoordinateFieldType.EVENT_GEOMETRY.getValue(), sql);
  }

  @Test
  void testGetCoalesceReturnsDefaultColumnNameWhenCoordinateFieldCollectionIsNull() {
    String sqlSnippet =
        this.eventSubject.getCoalesce(null, FallbackCoordinateFieldType.EVENT_GEOMETRY.getValue());

    assertEquals(FallbackCoordinateFieldType.EVENT_GEOMETRY.getValue(), sqlSnippet);
  }

  @Test
  void testGetCoalesceReturnsCoalesceWhenCoordinateFieldCollectionIsNotEmpty() {
    String sqlSnippet =
        this.eventSubject.getCoalesce(
            List.of("coorA", "coorB", "coorC"),
            FallbackCoordinateFieldType.EVENT_GEOMETRY.getValue());

    assertEquals("coalesce(ax.\"coorA\",ax.\"coorB\",ax.\"coorC\")", sqlSnippet);
  }

  @Test
  void testGeItemNoFiltersSql() {
    EventQueryParams queryParams =
        new EventQueryParams.Builder()
            .addItem(buildQueryItemWithGroupAndFilters("item", uuidA, List.of()))
            .build();
    assertEquals("", eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper()));
  }

  @Test
  void testGetItemSimpleFilterSql() {
    EventQueryParams queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item", uuidA, List.of(buildQueryFilter(EQ, "A"))))
            .build();
    String result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());
    assertEquals("where ax.\"item\" = 'A' ", result);
  }

  @Test
  void testGetItemNotLikeFilterSql() {
    EventQueryParams queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item", uuidA, List.of(buildQueryFilter(NEQ, "12")), NUMBER))
            .build();
    String result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());
    assertEquals("where (ax.\"item\" is null or ax.\"item\" != '12') ", result);
  }

  @Test
  void testGetItemNotILikeFilterSqlNullValueType() {
    EventQueryParams queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item", uuidA, List.of(buildQueryFilter(NILIKE, "A"))))
            .build();
    String result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());
    assertEquals("where (ax.\"item\" is null or ax.\"item\" not ilike '%A%') ", result);
  }

  private Builder defaultEventQueryParamsBuilder() {
    return new EventQueryParams.Builder()
        .withPeriods(createPeriodDimensions("201801"), PeriodTypeEnum.MONTHLY.getName());
  }

  @Test
  void testGetItemNotEqualsFilterSql() {
    EventQueryParams queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item", uuidA, List.of(buildQueryFilter(NEQ, "A")), TEXT))
            .build();
    String result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());
    assertEquals("where (coalesce(ax.\"item\", '') = '' or ax.\"item\" != 'A') ", result);

    queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item", uuidA, List.of(buildQueryFilter(NE, "A")), TEXT))
            .build();
    result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());
    assertEquals("where (coalesce(ax.\"item\", '') = '' or ax.\"item\" != 'A') ", result);
  }

  @Test
  void testGetItemNotIEqualsFilterSql() {
    EventQueryParams queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item", uuidA, List.of(buildQueryFilter(NIEQ, "A")), TEXT))
            .build();
    String result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());
    assertEquals(
        "where (coalesce(lower(ax.\"item\"), '') = '' or lower(ax.\"item\") != 'a') ", result);
  }

  @Test
  void testGetItemTwoConditionsSameGroupSql() {
    EventQueryParams queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item", uuidA, List.of(buildQueryFilter(EQ, "A"), buildQueryFilter(EQ, "B"))))
            .build();
    String result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());
    assertEquals("where ax.\"item\" = 'A'  and ax.\"item\" = 'B' ", result);
  }

  @Test
  void testGetItemSameItemTwoConditionsSqlEnhancedConditions() {
    EventQueryParams queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item", uuidA, List.of(buildQueryFilter(EQ, "A"), buildQueryFilter(EQ, "B"))))
            .withEnhancedConditions(true)
            .build();

    String result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());
    assertEquals("where (ax.\"item\" = 'A'  and ax.\"item\" = 'B' )", result);
  }

  @Test
  void testGetItemTwoConditionsSameGroupSqlEnhancedConditions() {
    EventQueryParams queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item1", uuidA, List.of(buildQueryFilter(EQ, "A"))))
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item2", uuidA, List.of(buildQueryFilter(EQ, "B"))))
            .withEnhancedConditions(true)
            .build();

    String result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());
    assertEquals("where (ax.\"item1\" = 'A'  or ax.\"item2\" = 'B' )", result);
  }

  @Test
  void testGetItemTwoConditionsDifferentGroupsSqlEnhancedConditions() {
    EventQueryParams queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item1", uuidA, List.of(buildQueryFilter(EQ, "A"))))
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item2", uuidA, List.of(buildQueryFilter(EQ, "B"))))
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item3", uuidB, List.of(buildQueryFilter(EQ, "C"))))
            .addItem(
                buildQueryItemWithGroupAndFilters(
                    "item4", uuidB, List.of(buildQueryFilter(EQ, "D"))))
            .withEnhancedConditions(true)
            .build();

    String result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());
    assertTrue(result.contains("(ax.\"item1\" = 'A'  or ax.\"item2\" = 'B' )"));
    assertTrue(result.contains("(ax.\"item3\" = 'C'  or ax.\"item4\" = 'D' )"));
  }

  @Test
  void testGetItemsSqlCombinesDifferentStageDatesWithAnd() {
    ProgramStage stage = createProgramStage('A', programA);
    stage.setUid("stageUidABC");

    EventQueryParams queryParams =
        defaultEventQueryParamsBuilder()
            .addItem(
                buildStageDateItem(
                    EventAnalyticsColumnName.SCHEDULED_DATE_COLUMN_NAME,
                    stage,
                    "2021-01-01",
                    "2021-12-31"))
            .addItem(
                buildStageDateItem(
                    EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME,
                    stage,
                    "2022-01-01",
                    "2022-12-31"))
            .build();

    String result = eventSubject.getQueryItemsAndFiltersWhereClause(queryParams, new SqlHelper());

    assertEquals(
        "where (ax.\"scheduleddate\" >= '2021-01-01'  and ax.\"scheduleddate\" <= '2021-12-31' "
            + " and ax.\"ps\" = 'stageUidABC')"
            + " and (ax.\"occurreddate\" >= '2022-01-01'  and ax.\"occurreddate\" <= '2022-12-31' "
            + " and ax.\"ps\" = 'stageUidABC')",
        result);
  }

  @Test
  void testAddGridValueForDoubleObject() throws SQLException {
    Double doubleNumber = 35.5d;
    String doubleValue = "35.5";
    int index = 1;

    RowSetMetaDataImpl metaData = new RowSetMetaDataImpl();
    metaData.setColumnCount(2);
    metaData.setColumnName(1, "col-1");
    metaData.setColumnName(2, "col-2");

    ResultSet resultSet = mock(ResultSet.class);
    when(resultSet.getObject(index)).thenReturn(doubleNumber);
    when(resultSet.getMetaData()).thenReturn(metaData);

    EventQueryParams queryParams = new EventQueryParams.Builder().withSkipRounding(false).build();

    GridHeader header = new GridHeader("header-1", NUMBER);
    Grid grid = new ListGrid();
    grid.addHeader(header);
    grid.addRow();

    SqlRowSet sqlRowSet = new ResultSetWrappingSqlRowSet(resultSet);

    eventSubject.addGridValue(grid, header, index, sqlRowSet, queryParams);

    assertTrue(grid.getColumn(0).contains(doubleValue), "Should contain value " + doubleValue);
  }

  @Test
  void testAddGridValueForBigDecimalObject() throws SQLException {
    // Given
    BigDecimal bigDecimalObject = new BigDecimal("123.40000000");
    int index = 1;

    RowSetMetaDataImpl metaData = new RowSetMetaDataImpl();
    metaData.setColumnCount(2);
    metaData.setColumnName(1, "col-1");
    metaData.setColumnName(2, "col-2");

    ResultSet resultSet = mock(ResultSet.class);
    when(resultSet.getObject(index)).thenReturn(bigDecimalObject);
    when(resultSet.getMetaData()).thenReturn(metaData);

    EventQueryParams queryParams = new EventQueryParams.Builder().build();

    GridHeader header = new GridHeader("header-1", NUMBER);
    Grid grid = new ListGrid();
    grid.addHeader(header);
    grid.addRow();

    SqlRowSet sqlRowSet = new ResultSetWrappingSqlRowSet(resultSet);

    // When
    eventSubject.addGridValue(grid, header, index, sqlRowSet, queryParams);

    // Then
    String expected =
        bigDecimalObject.setScale(2, RoundingMode.CEILING).stripTrailingZeros().toPlainString();
    assertEquals(expected, grid.getColumn(0).get(0), "Should contain value " + expected);
  }

  @Test
  void testAddGridValueForNull() throws SQLException {
    Double nullObject = null;
    int index = 1;

    RowSetMetaDataImpl metaData = new RowSetMetaDataImpl();
    metaData.setColumnCount(2);
    metaData.setColumnName(1, "col-1");
    metaData.setColumnName(2, "col-2");

    ResultSet resultSet = mock(ResultSet.class);
    when(resultSet.getObject(index)).thenReturn(nullObject);
    when(resultSet.getMetaData()).thenReturn(metaData);
    EventQueryParams queryParams = new EventQueryParams.Builder().withSkipRounding(false).build();

    GridHeader header = new GridHeader("header-1", NUMBER);
    Grid grid = new ListGrid();
    grid.addHeader(header);
    grid.addRow();

    SqlRowSet sqlRowSet = new ResultSetWrappingSqlRowSet(resultSet);

    eventSubject.addGridValue(grid, header, index, sqlRowSet, queryParams);

    assertTrue(grid.getColumn(0).contains(EMPTY), "Should contain empty value");
  }

  @Test
  void testFormatDoubleReturnsMatchingOptionCode() {
    OptionSet optionSet = createOptionSet('A', createOption("1"), createOption("2"));
    GridHeader header =
        new GridHeader("header-1", "header-1", NUMBER, false, true, optionSet, null);
    EventQueryParams queryParams = new EventQueryParams.Builder().build();

    assertEquals("1", eventSubject.formatDouble(1.0d, header, queryParams));
  }

  @Test
  void testFormatDoubleRoundsWhenNoOptionCodeMatches() {
    OptionSet optionSet = createOptionSet('A', createOption("1"), createOption("2"));
    GridHeader header =
        new GridHeader("header-1", "header-1", NUMBER, false, true, optionSet, null);
    EventQueryParams queryParams = new EventQueryParams.Builder().build();

    assertEquals("3.5", eventSubject.formatDouble(3.5d, header, queryParams));
  }

  @Test
  void testFormatDoubleAppliesProgramIndicatorDecimals() {
    ProgramIndicator programIndicator = createProgramIndicator('A', programA, "9.0", null);
    programIndicator.setDecimals(3);

    EventQueryParams queryParams =
        new EventQueryParams.Builder().addItem(new QueryItem(programIndicator)).build();
    GridHeader header = new GridHeader(programIndicator.getUid(), NUMBER);

    assertEquals("1.235", eventSubject.formatDouble(1.23456d, header, queryParams));
  }

  @Test
  void testFormatDoubleAppliesDefaultRoundingWithoutOptionSetOrProgramIndicator() {
    GridHeader header = new GridHeader("header-1", NUMBER);
    EventQueryParams queryParams = new EventQueryParams.Builder().build();

    assertEquals("1.23", eventSubject.formatDouble(1.23456d, header, queryParams));
  }

  @Test
  void testItemsInFilterAreQuotedForOrganisationUnit() {
    // Given
    QueryItem queryItem = mock(QueryItem.class);
    QueryFilter queryFilter = new QueryFilter(IN, "A;B;C");
    EventQueryParams params =
        new EventQueryParams.Builder().withStartDate(new Date()).withEndDate(new Date()).build();
    when(queryItem.getItemName()).thenReturn("anyItem");
    when(queryItem.getValueType()).thenReturn(ValueType.ORGANISATION_UNIT);
    when(organisationUnitResolver.resolveOrgUnits(
            any(QueryFilter.class), anyList(), any(QueryItem.class)))
        .thenReturn("A;B;C");

    // When
    String sql = eventSubject.toSql(queryItem, queryFilter, params).trim();

    // Then
    assertEquals("ax.\"anyItem\" in ('A','B','C')", sql);
  }

  @Test
  void testInFilterForEnrollmentsAggregate() {
    // Given
    TrackedEntityAttribute tea = new TrackedEntityAttribute();
    tea.setUid("12345678");

    QueryItem queryItem = new QueryItem(tea, null);
    queryItem.setValueType(ValueType.ORGANISATION_UNIT);
    QueryFilter queryFilter = new QueryFilter(IN, "A;B;C");
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withStartDate(new Date())
            .withEndDate(new Date())
            .withEndpointAction(AGGREGATE)
            .withEndpointItem(ENROLLMENT)
            .build();
    when(organisationUnitResolver.resolveOrgUnits(
            any(QueryFilter.class), anyList(), any(QueryItem.class)))
        .thenReturn("A;B;C");

    // When
    String sql = eventSubject.toSql(queryItem, queryFilter, params).trim();

    // Then
    assertEquals("ax.\"12345678\" in ('A','B','C')", sql);
  }

  @Test
  void testGetGroupByColumnNamesWithoutAliases() {
    // Given
    DataElement deA = createDataElement('A', ValueType.ORGANISATION_UNIT, AggregationType.NONE);
    DimensionalObject periods =
        new BaseDimensionalObject(
            PERIOD_DIM_ID, DimensionType.PERIOD, createPeriodDimensions("201901"));

    DimensionalObject orgUnits =
        new BaseDimensionalObject(
            ORGUNIT_DIM_ID,
            DimensionType.ORGANISATION_UNIT,
            "ouA",
            List.of(createOrganisationUnit('A')));

    QueryItem qiA = new QueryItem(deA, null, deA.getValueType(), deA.getAggregationType(), null);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .addDimension(periods)
            .addDimension(orgUnits)
            .addItem(qiA)
            .withCoordinateFields(List.of(deA.getUid()))
            .withSkipData(true)
            .withSkipMeta(false)
            .build();

    // When
    List<String> columns = eventSubject.getGroupByColumnNames(params, false);

    // Then
    assertThat(columns, hasSize(3));
    assertThat(
        columns,
        containsInAnyOrder(
            "ax.\"pe\"",
            "ax.\"ou\"",
            "'[' || round(ST_X(ST_Centroid(\""
                + deA.getUid()
                + "_geom"
                + "\"))::numeric, 6) || ',' || round(ST_Y(ST_Centroid(\""
                + deA.getUid()
                + "_geom"
                + "\"))::numeric, 6) || ']'"));
  }

  @Test
  void testToSqlWithProgramStageOrgUnit() {
    ProgramStage ps = createProgramStage('A', programA);
    ps.setUid("stageUidABC");

    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OU_COLUMN_NAME);
    QueryItem queryItem = new QueryItem(item);
    queryItem.setProgramStage(ps);
    queryItem.setValueType(ValueType.ORGANISATION_UNIT);

    QueryFilter filter = new QueryFilter(IN, "ouA;ouB");

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(new Date())
            .withEndDate(new Date())
            .build();

    when(organisationUnitResolver.resolveOrgUnits(
            any(QueryFilter.class), anyList(), any(QueryItem.class)))
        .thenReturn("ouA;ouB");

    String sql = eventSubject.toSql(queryItem, filter, params).trim();

    // toSql(QueryItem, QueryFilter, EventQueryParams) generates the individual filter clause
    assertThat(sql, containsString("in ('ouA','ouB')"));
  }

  @Test
  void testToSqlWithEventDateFilter() {
    ProgramStage ps = createProgramStage('A', programA);
    ps.setUid("stageUidABC");

    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem queryItem = new QueryItem(item);
    queryItem.setProgramStage(ps);
    queryItem.setValueType(ValueType.DATE);

    QueryFilter filter = new QueryFilter(QueryOperator.GE, "2019-01-01");

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(new Date())
            .withEndDate(new Date())
            .build();

    String sql = eventSubject.toSql(queryItem, filter, params).trim();

    assertThat(sql, containsString("occurreddate"));
  }

  @Test
  void testToSqlWithScheduledDateFilter() {
    ProgramStage ps = createProgramStage('A', programA);
    ps.setUid("stageUidXYZ");

    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.SCHEDULED_DATE_COLUMN_NAME);
    QueryItem queryItem = new QueryItem(item);
    queryItem.setProgramStage(ps);
    queryItem.setValueType(ValueType.DATE);

    QueryFilter filter = new QueryFilter(QueryOperator.LE, "2020-12-31");

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(new Date())
            .withEndDate(new Date())
            .build();

    String sql = eventSubject.toSql(queryItem, filter, params).trim();

    assertThat(sql, containsString("scheduleddate"));
  }

  @Test
  void testToSqlWithEventStatusFilter() {
    ProgramStage ps = createProgramStage('A', programA);
    ps.setUid("stageUidDEF");

    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.EVENT_STATUS_COLUMN_NAME);
    QueryItem queryItem = new QueryItem(item);
    queryItem.setProgramStage(ps);
    queryItem.setValueType(ValueType.TEXT);

    QueryFilter filter = new QueryFilter(IN, "ACTIVE;COMPLETED");

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(new Date())
            .withEndDate(new Date())
            .build();

    String sql = eventSubject.toSql(queryItem, filter, params).trim();

    assertThat(sql, containsString("in ('ACTIVE','COMPLETED')"));
  }

  private QueryFilter buildQueryFilter(QueryOperator operator, String filter) {
    return new QueryFilter(operator, filter);
  }

  private QueryItem buildQueryItem(String item) {
    return new QueryItem(new BaseDimensionalItemObject(item));
  }

  private QueryItem buildStageDateItem(
      String dateColumn, ProgramStage stage, String startDate, String endDate) {
    QueryItem queryItem = buildQueryItem(dateColumn);
    queryItem.setProgramStage(stage);
    queryItem.setValueType(ValueType.DATE);
    queryItem.addFilter(buildQueryFilter(QueryOperator.GE, startDate));
    queryItem.addFilter(buildQueryFilter(QueryOperator.LE, endDate));
    return queryItem;
  }

  private QueryItem buildQueryItemWithGroupAndFilters(
      String item, UUID groupUUID, Collection<QueryFilter> filters, ValueType valueType) {
    QueryItem queryItem = buildQueryItemWithGroupAndFilters(item, groupUUID, filters);
    queryItem.setValueType(valueType);

    return queryItem;
  }

  private QueryItem buildQueryItemWithGroupAndFilters(
      String item, UUID groupUUID, Collection<QueryFilter> filters) {
    QueryItem queryItem = buildQueryItem(item);
    queryItem.setGroupUUID(groupUUID);
    queryItem.setFilters(new ArrayList<>(filters));
    return queryItem;
  }

  @Test
  void testLegacySelectColumnsDoesNotIncludeEnrollmentOuColumns() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuDimension(List.of(ouA))
            .build();

    List<String> columns = eventSubject.getSelectColumns(params, false);

    assertTrue(columns.stream().noneMatch(c -> c.contains("enrollmentou")));
    assertTrue(columns.stream().noneMatch(c -> c.contains("enrollmentouname")));
  }

  @Test
  void testLegacyGroupByColumnsDoesNotIncludeEnrollmentOuColumns() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuDimension(List.of(ouA))
            .build();

    List<String> columns = eventSubject.getGroupByColumnNames(params, false);

    assertTrue(columns.stream().noneMatch(c -> c.contains("enrollmentou")));
    assertTrue(columns.stream().noneMatch(c -> c.contains("enrollmentouname")));
  }

  @Test
  void testAggregatedLegacySelectColumnsIncludesEnrollmentOuColumn() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuDimension(List.of(ouA))
            .build();

    List<String> columns = eventSubject.getSelectColumns(params, true);

    assertTrue(columns.contains("enrous.\"uidlevel1\" as enrollmentou"), columns.toString());
  }

  @Test
  void testAggregatedLegacyGroupByColumnsIncludesEnrollmentOuColumn() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuDimension(List.of(ouA))
            .build();

    List<String> columns = eventSubject.getGroupByColumnNames(params, true);

    assertTrue(columns.contains("enrous.\"uidlevel1\""), columns.toString());
  }

  @Test
  void testRegistrationOuInWhereClause() {
    OrganisationUnit ouA = createOrganisationUnit('A');
    OrganisationUnit ouB = createOrganisationUnit('B');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withRegistrationOuFilter(List.of(ouA, ouB))
            .build();

    String whereClause = eventSubject.getWhereClause(params);

    assertThat(whereClause, containsString("regous.\"uidlevel1\""));
    assertThat(whereClause, containsString(ouA.getUid()));
    assertThat(whereClause, containsString(ouB.getUid()));
  }

  @Test
  void testFromClauseIncludesRegistrationOuJoinWhenRegistrationOuIsUsed() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withTableName("analytics_event_test")
            .withStartDate(from)
            .withEndDate(to)
            .withRegistrationOuDimension(List.of(ouA))
            .build();

    String fromClause = eventSubject.getFromClause(params);

    assertThat(fromClause, containsString("inner join analytics_rs_orgunitstructure as regous"));
    assertThat(
        fromClause, containsString("on regous.\"organisationunituid\" = ax.\"registrationou\""));
  }

  @Test
  void testFromClauseOmitsRegistrationOuJoinWhenUnused() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withTableName("analytics_event_test")
            .withStartDate(from)
            .withEndDate(to)
            .build();

    assertThat(eventSubject.getFromClause(params), not(containsString("regous")));
  }

  @Test
  void testLegacySelectColumnsDoesNotIncludeRegistrationOuAggregateColumn() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withRegistrationOuDimension(List.of(ouA))
            .build();

    List<String> columns = eventSubject.getSelectColumns(params, false);

    assertTrue(columns.stream().noneMatch(c -> c.contains("registrationou")));
  }

  @Test
  void testAggregatedLegacySelectColumnsIncludesRegistrationOuColumn() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withRegistrationOuDimension(List.of(ouA))
            .build();

    List<String> columns = eventSubject.getSelectColumns(params, true);

    assertTrue(columns.stream().anyMatch(c -> c.contains("as registrationou")));
  }

  @Test
  void testAggregatedLegacyGroupByColumnsIncludesRegistrationOuColumn() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withRegistrationOuDimension(List.of(ouA))
            .build();

    List<String> columns = eventSubject.getGroupByColumnNames(params, true);

    assertTrue(columns.stream().anyMatch(c -> c.contains("regous.\"uidlevel1\"")));
  }

  /** REGISTRATION_OU and ENROLLMENT_OU must be able to appear in one query without colliding. */
  @Test
  void testRegistrationOuAndEnrollmentOuCoexist() {
    OrganisationUnit ouA = createOrganisationUnit('A');
    OrganisationUnit ouB = createOrganisationUnit('B');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withTableName("analytics_event_test")
            .withStartDate(from)
            .withEndDate(to)
            .withRegistrationOuDimension(List.of(ouA))
            .withEnrollmentOuDimension(List.of(ouB))
            .build();

    String fromClause = eventSubject.getFromClause(params);

    assertThat(
        fromClause,
        containsString(
            "inner join analytics_rs_orgunitstructure as enrous "
                + "on enrous.\"organisationunituid\" = ax.\"enrollmentou\" "
                + "inner join analytics_rs_orgunitstructure as regous "
                + "on regous.\"organisationunituid\" = ax.\"registrationou\""));
  }

  /** Both dimensions restrict on their own alias, and the restrictions are AND-ed. */
  @Test
  void testRegistrationOuAndEnrollmentOuAreAndedInWhereClause() {
    OrganisationUnit ouA = createOrganisationUnit('A');
    OrganisationUnit ouB = createOrganisationUnit('B');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withRegistrationOuDimension(List.of(ouA))
            .withEnrollmentOuDimension(List.of(ouB))
            .build();

    String whereClause = eventSubject.getWhereClause(params);

    assertThat(
        whereClause,
        containsString(
            "and (enrous.\"uidlevel1\" in ('"
                + ouB.getUid()
                + "')) and (regous.\"uidlevel1\" in ('"
                + ouA.getUid()
                + "'))"));
  }

  /**
   * Query rows are mapped to headers by position, and the headers list ENROLLMENT_OU before
   * REGISTRATION_OU, so the select columns must follow the same order.
   */
  @Test
  void testQuerySelectClauseListsEnrollmentOuBeforeRegistrationOu() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withRegistrationOuDimension(List.of(createOrganisationUnit('A')))
            .withEnrollmentOuDimension(List.of(createOrganisationUnit('B')))
            .build();

    SelectBuilder sb = new SelectBuilder();
    eventSubject.addSelectClause(
        sb, params, new CteContext(org.hisp.dhis.analytics.common.EndpointItem.EVENT));

    assertThat(
        sb.build(),
        containsString(
            "enrous.\"organisationunituid\" as enrollmentou, "
                + "enrous.\"name\" as enrollmentouname, "
                + "regous.\"organisationunituid\" as registrationou, "
                + "regous.\"name\" as registrationouname"));
  }

  @Test
  void testEnrollmentOuInWhereClause() {
    OrganisationUnit ouA = createOrganisationUnit('A');
    OrganisationUnit ouB = createOrganisationUnit('B');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuFilter(List.of(ouA, ouB))
            .build();

    String whereClause = eventSubject.getWhereClause(params);

    assertThat(
        whereClause,
        containsString(
            "(enrous.\"uidlevel1\" in ('" + ouA.getUid() + "','" + ouB.getUid() + "'))"));
    assertThat(whereClause, not(containsString("enrl")));
  }

  @Test
  void testFromClauseIncludesEnrollmentOuJoinWhenEnrollmentOuIsUsed() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withTableName("analytics_event_test")
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuDimension(List.of(ouA))
            .build();

    String fromClause = eventSubject.getFromClause(params);

    assertThat(
        fromClause,
        containsString(
            "inner join analytics_rs_orgunitstructure as enrous "
                + "on enrous.\"organisationunituid\" = ax.\"enrollmentou\""));
    assertThat(fromClause, not(containsString("analytics_enrollment_")));
  }

  @Test
  void testExperimentalFromClauseIncludesEnrollmentOuJoinWhenDimension() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withTableName("analytics_event_test")
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuDimension(List.of(ouA))
            .build();

    SelectBuilder sb = new SelectBuilder();
    eventSubject.addFromClause(sb, params);
    String fromClause = sb.build();

    assertThat(
        fromClause,
        containsString(
            "analytics_rs_orgunitstructure enrous "
                + "on enrous.\"organisationunituid\" = ax.\"enrollmentou\""));
    assertThat(fromClause, not(containsString("analytics_enrollment_")));
  }

  @Test
  void testExperimentalSelectClauseIncludesEnrollmentOuColumnsWhenDimension() {
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuDimension(List.of(ouA))
            .build();

    SelectBuilder sb = new SelectBuilder();
    eventSubject.addSelectClause(
        sb, params, new CteContext(org.hisp.dhis.analytics.common.EndpointItem.EVENT));
    String selectClause = sb.build();

    assertThat(selectClause, containsString("enrous.\"organisationunituid\" as enrollmentou"));
    assertThat(selectClause, containsString("enrous.\"name\" as enrollmentouname"));
  }

  @Test
  void testSortClauseReadsEnrollmentOuNameFromOrgUnitStructure() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withTableName("analytics_event_test")
            .withStartDate(from)
            .withEndDate(to)
            .addAscSortItem(
                new QueryItem(
                    new BaseDimensionalItemObject(ColumnHeader.ENROLLMENT_OU_NAME.getItem())))
            .withEnrollmentOuDimension(List.of(createOrganisationUnit('A')))
            .build();

    String sortClause =
        eventSubject.getCteAwareSortClause(
            new CteContext(org.hisp.dhis.analytics.common.EndpointItem.EVENT), params);

    assertThat(sortClause, containsString("enrous.\"name\" asc nulls last"));
  }

  @Test
  void testSortClauseReadsEnrollmentOuFromOrgUnitStructure() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withTableName("analytics_event_test")
            .withStartDate(from)
            .withEndDate(to)
            .addDescSortItem(
                new QueryItem(new BaseDimensionalItemObject(ColumnHeader.ENROLLMENT_OU.getItem())))
            .withEnrollmentOuDimension(List.of(createOrganisationUnit('A')))
            .build();

    String sortClause =
        eventSubject.getCteAwareSortClause(
            new CteContext(org.hisp.dhis.analytics.common.EndpointItem.EVENT), params);

    assertThat(sortClause, containsString("enrous.\"organisationunituid\" desc nulls last"));
  }

  @Test
  void testExperimentalSelectClauseKeepsStageOuLevelOnEventTableWhenEnrollmentOuJoinIsUsed() {
    OrganisationUnit ouA = createOrganisationUnit('A');
    ProgramStage stage = createProgramStage('B', programA);
    stage.setUid("ZkbAXlQUYJG");

    QueryItem stageOuItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OU_COLUMN_NAME),
            programA,
            null,
            ValueType.ORGANISATION_UNIT,
            AggregationType.NONE,
            null);
    stageOuItem.setProgramStage(stage);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuDimension(List.of(ouA))
            .addItem(stageOuItem)
            .build();

    when(organisationUnitResolver.buildStageOuCteContext(stageOuItem, params, "ax"))
        .thenReturn(new OrganisationUnitResolver.StageOuCteContext("ax.\"uidlevel1\"", "", ""));

    SelectBuilder sb = new SelectBuilder();
    eventSubject.addSelectClause(
        sb, params, new CteContext(org.hisp.dhis.analytics.common.EndpointItem.EVENT));
    String selectClause = sb.build();

    assertThat(selectClause, containsString("ax.\"uidlevel1\" as \"ZkbAXlQUYJG.ou\""));
    assertTrue(!selectClause.contains(", \"uidlevel1\" as \"ZkbAXlQUYJG.ou\""));
  }

  @Test
  void testExperimentalSelectClauseKeepsStageOuHeadersOnEventTableWhenEnrollmentOuJoinIsUsed() {
    OrganisationUnit ouA = createOrganisationUnit('A');
    ProgramStage stage = createProgramStage('B', programA);
    stage.setUid("ZkbAXlQUYJG");

    QueryItem stageOuItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OU_COLUMN_NAME),
            programA,
            null,
            ValueType.ORGANISATION_UNIT,
            AggregationType.NONE,
            null);
    stageOuItem.setProgramStage(stage);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuDimension(List.of(ouA))
            .addItem(stageOuItem)
            .withHeaders(Set.of("enrollmentouname", "ZkbAXlQUYJG.ouname"))
            .build();

    when(organisationUnitResolver.buildStageOuCteContext(stageOuItem, params, "ax"))
        .thenReturn(new OrganisationUnitResolver.StageOuCteContext("ax.\"uidlevel1\"", "", ""));

    SelectBuilder sb = new SelectBuilder();
    eventSubject.addSelectClause(
        sb, params, new CteContext(org.hisp.dhis.analytics.common.EndpointItem.EVENT));
    String selectClause = sb.build();

    assertThat(selectClause, containsString("ax.\"ouname\" as \"ZkbAXlQUYJG.ouname\""));
    assertTrue(!selectClause.contains(", \"ouname\" as \"ZkbAXlQUYJG.ouname\""));
  }

  /** A level filter arrives expanded to the org units at that level, matched at or below each. */
  @Test
  void testEnrollmentOuFilterAtLevelMatchesSubtrees() {
    OrganisationUnit district = createOrganisationUnit('A', createOrganisationUnit('B'));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuFilter(List.of(district))
            .build();

    String whereClause = eventSubject.getWhereClause(params);

    assertThat(
        whereClause, containsString("(enrous.\"uidlevel2\" in ('" + district.getUid() + "'))"));
    assertThat(whereClause, not(containsString("oulevel")));
  }

  /**
   * The ou dimension and ENROLLMENT_OU both read uidlevel columns, from the event table and the
   * joined org unit structure table, so each must stay qualified.
   */
  @Test
  void testEnrollmentOuAndOuLevelAreQualifiedSeparately() {
    OrganisationUnit country = createOrganisationUnit('A');
    OrganisationUnit district = createOrganisationUnit('B', country);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withStartDate(from)
            .withEndDate(to)
            .withOrganisationUnits(List.of(district))
            .withEnrollmentOuDimension(List.of(district))
            .build();

    String whereClause = eventSubject.getWhereClause(params);
    List<String> groupBy = eventSubject.getGroupByColumnNames(params, true);

    assertThat(whereClause, containsString("ax.\"uidlevel2\" in ('" + district.getUid() + "')"));
    assertThat(
        whereClause, containsString("(enrous.\"uidlevel2\" in ('" + district.getUid() + "'))"));
    assertTrue(groupBy.contains("enrous.\"uidlevel2\""), groupBy.toString());
    assertTrue(groupBy.stream().noneMatch("\"uidlevel2\""::equals), groupBy.toString());
  }

  @Test
  void testGetEventCountIncludesEnrollmentOuJoin() {
    when(jdbcTemplate.queryForObject(any(String.class), eq(Long.class))).thenReturn(1L);
    OrganisationUnit ouA = createOrganisationUnit('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withTableName("analytics_event_test")
            .withStartDate(from)
            .withEndDate(to)
            .withEnrollmentOuFilter(List.of(ouA))
            .build();

    eventSubject.getEventCount(params);

    ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate).queryForObject(sqlCaptor.capture(), eq(Long.class));

    String sql = sqlCaptor.getValue();
    assertThat(sql, containsString("inner join analytics_rs_orgunitstructure as enrous"));
    assertThat(sql, containsString("(enrous.\"uidlevel1\" in ('" + ouA.getUid() + "'))"));
  }

  @Test
  void testGetEventCountIncludesStageDateFiltersForExperimentalEngine() {
    when(systemSettings.getUseExperimentalAnalyticsQueryEngine()).thenReturn(true);
    when(jdbcTemplate.queryForObject(any(String.class), eq(Long.class))).thenReturn(1L);

    ProgramStage ps = createProgramStage('A', programA);
    ps.setUid("Zj7UnCAulEk");

    QueryItem queryItem =
        new QueryItem(
            new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME));
    queryItem.setProgramStage(ps);
    queryItem.setValueType(ValueType.DATE);
    queryItem.addFilter(new QueryFilter(QueryOperator.GE, "2021-03-01"));
    queryItem.addFilter(new QueryFilter(QueryOperator.LE, "2021-05-31"));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(programA)
            .withTableName("analytics_event_test")
            .withStartDate(from)
            .withEndDate(to)
            .withOrganisationUnits(List.of(createOrganisationUnit('A')))
            .addItemFilter(queryItem)
            .build();

    eventSubject.getEventCount(params);

    ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate).queryForObject(sqlCaptor.capture(), eq(Long.class));

    String sql = sqlCaptor.getValue();
    assertThat(sql, containsString("\"occurreddate\" >= '2021-03-01'"));
    assertThat(sql, containsString("\"occurreddate\" <= '2021-05-31'"));
    assertThat(sql, containsString("\"ps\" = 'Zj7UnCAulEk'"));
  }

  /**
   * DHIS2-20929: PI filters such as {@code #{stage.de} == 0} must not be wrapped in {@code
   * coalesce(..., 0)} — otherwise events where the DE is NULL (or where the row belongs to a
   * different program stage) incorrectly match the equality to zero. The filter must therefore be
   * compiled with NULL-allowing semantics.
   */
  @Test
  void verifyProgramIndicatorFilterCompiledAllowingNulls() {
    ProgramIndicator programIndicator =
        createProgramIndicator('A', programA, "V{event_count}", "#{ProgrmStagA.DataElmentA} == 0");

    EventQueryParams params =
        new EventQueryParams.Builder(createRequestParams())
            .withProgramIndicator(programIndicator)
            .build();

    lenient()
        .when(
            programIndicatorService.getAnalyticsSqlAllowingNulls(
                eq(programIndicator.getFilter()),
                eq(org.hisp.dhis.analytics.DataType.BOOLEAN),
                eq(programIndicator),
                any(Date.class),
                any(Date.class)))
        .thenReturn("ax.\"DataElmentA\" = 0");

    eventSubject.getWhereClause(params);

    verify(programIndicatorService)
        .getAnalyticsSqlAllowingNulls(
            eq(programIndicator.getFilter()),
            eq(org.hisp.dhis.analytics.DataType.BOOLEAN),
            eq(programIndicator),
            any(Date.class),
            any(Date.class));
  }

  @Test
  void addAnalyticsTableColumnsPrefixesPlainColumnsWithAx() {
    SelectBuilder sb = new SelectBuilder().from("ax_table", "ax");

    eventSubject.addAnalyticsTableColumns(sb, List.of("enrollment", "trackedentity"));

    String sql = sb.build();
    assertThat(sql, containsString("ax.enrollment"));
    assertThat(sql, containsString("ax.trackedentity"));
  }

  @Test
  void addAnalyticsTableColumnsAddsFormulaColumnVerbatim() {
    SelectBuilder sb = new SelectBuilder().from("ax_table", "ax");
    String formula = "ST_AsGeoJSON(enrollmentgeometry)";

    eventSubject.addAnalyticsTableColumns(sb, List.of(formula));

    String sql = sb.build();
    // Formula columns are emitted verbatim (no ax. prefix).
    assertThat(sql, containsString(formula));
    assertThat(sql, not(containsString("ax." + formula)));
  }

  @Test
  void addAnalyticsTableColumnsAddsQualifiedColumnVerbatim() {
    SelectBuilder sb = new SelectBuilder().from("ax_table", "ax");

    eventSubject.addAnalyticsTableColumns(sb, List.of("ax.event"));

    String sql = sb.build();
    assertThat(sql, containsString("ax.event"));
    assertThat(sql, not(containsString("ax.ax.event")));
  }

  private EventQueryParams getEventQueryParamsForCoordinateFieldsTest(
      List<String> coordinateFields) {
    DataElement deA = createDataElement('A', TEXT, AggregationType.NONE);
    QueryItem qiA = new QueryItem(deA, null, deA.getValueType(), deA.getAggregationType(), null);
    Program program = createProgram('A');

    return new EventQueryParams.Builder()
        .withPeriods(createPeriodDimensions("202201"), PeriodTypeEnum.MONTHLY.getName())
        .withOrganisationUnits(List.of(createOrganisationUnit('A')))
        .addItem(qiA)
        .withProgram(program)
        .withStartDate(new Date())
        .withEndDate(new Date())
        .withCoordinatesOnly(true)
        .withGeometryOnly(true)
        .withCoordinateFields(coordinateFields)
        .build();
  }
}
