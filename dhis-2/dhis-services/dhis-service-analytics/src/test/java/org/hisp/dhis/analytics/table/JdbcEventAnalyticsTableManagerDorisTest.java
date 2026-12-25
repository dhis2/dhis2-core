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
package org.hisp.dhis.analytics.table;

import static java.time.LocalDate.now;
import static java.util.stream.Collectors.toUnmodifiableSet;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hisp.dhis.db.model.DataType.BIGINT;
import static org.hisp.dhis.db.model.DataType.CHARACTER_11;
import static org.hisp.dhis.db.model.DataType.DOUBLE;
import static org.hisp.dhis.db.model.DataType.INTEGER;
import static org.hisp.dhis.db.model.DataType.TEXT;
import static org.hisp.dhis.db.model.DataType.TIMESTAMP;
import static org.hisp.dhis.db.model.Table.STAGING_TABLE_SUFFIX;
import static org.hisp.dhis.period.PeriodDataProvider.PeriodSource.DATABASE;
import static org.hisp.dhis.period.PeriodType.PERIOD_TYPES;
import static org.hisp.dhis.test.TestBase.createDataElement;
import static org.hisp.dhis.test.TestBase.createLegend;
import static org.hisp.dhis.test.TestBase.createLegendSet;
import static org.hisp.dhis.test.TestBase.createProgram;
import static org.hisp.dhis.test.TestBase.createProgramStage;
import static org.hisp.dhis.test.TestBase.createProgramTrackedEntityAttribute;
import static org.hisp.dhis.test.TestBase.createTrackedEntityAttribute;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.AnalyticsTableType;
import org.hisp.dhis.analytics.AnalyticsTableUpdateParams;
import org.hisp.dhis.analytics.table.model.AnalyticsTable;
import org.hisp.dhis.analytics.table.model.AnalyticsTableColumn;
import org.hisp.dhis.analytics.table.model.AnalyticsTablePartition;
import org.hisp.dhis.analytics.table.model.Skip;
import org.hisp.dhis.analytics.table.setting.AnalyticsTableSettings;
import org.hisp.dhis.analytics.table.util.ColumnMapper;
import org.hisp.dhis.analytics.util.AnalyticsTableAsserter;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.configuration.Configuration;
import org.hisp.dhis.configuration.ConfigurationService;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.db.model.IndexType;
import org.hisp.dhis.db.sql.DorisSqlBuilder;
import org.hisp.dhis.db.sql.SqlBuilder;
import org.hisp.dhis.legend.Legend;
import org.hisp.dhis.legend.LegendSet;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.period.PeriodDataProvider;
import org.hisp.dhis.period.PeriodDataProvider.PeriodSource;
import org.hisp.dhis.period.PeriodType;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.program.ProgramTrackedEntityAttribute;
import org.hisp.dhis.program.ProgramType;
import org.hisp.dhis.resourcetable.ResourceTableService;
import org.hisp.dhis.setting.SystemSettings;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.joda.time.DateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * @author Luciano Fiandesio
 */
@ExtendWith(MockitoExtension.class)
class JdbcEventAnalyticsTableManagerDorisTest {
  @Mock private IdentifiableObjectManager idObjectManager;

  @Mock private OrganisationUnitService organisationUnitService;

  @Mock private CategoryService categoryService;

  @Mock private SystemSettingsProvider settingsProvider;

  @Mock private SystemSettings settings;

  @Mock private JdbcTemplate jdbcTemplate;

  @Mock private AnalyticsTableSettings analyticsTableSettings;

  @Mock private ResourceTableService resourceTableService;

  @Mock private PeriodDataProvider periodDataProvider;

  @Mock private ConfigurationService configurationService;

  @Mock private Configuration configuration;

  @Spy private SqlBuilder sqlBuilder = new DorisSqlBuilder("dhis2", "driver");

  private JdbcEventAnalyticsTableManager subject;

  private Date today;

  private static final Date START_TIME = new DateTime(2019, 8, 1, 0, 0).toDate();

  private static final String TABLE_PREFIX = "analytics_event_";

  private static final int OU_NAME_HIERARCHY_COUNT = 1;

  private final List<AnalyticsTableColumn> periodColumns =
      PeriodType.getAvailablePeriodTypes().stream()
          .map(
              pt -> {
                String column = pt.getName().toLowerCase();
                return AnalyticsTableColumn.builder()
                    .name(column)
                    .dataType(TEXT)
                    .selectExpression("dps" + "." + quote(column))
                    .build();
              })
          .toList();

  private String quote(String relation) {
    return sqlBuilder.quote(relation);
  }

  @BeforeEach
  void setUp() {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    when(settings.getLastSuccessfulResourceTablesUpdate()).thenReturn(new Date(0L));
    when(analyticsTableSettings.getPeriodSource()).thenReturn(PeriodSource.DATABASE);

    subject =
        new JdbcEventAnalyticsTableManager(
            idObjectManager,
            organisationUnitService,
            categoryService,
            settingsProvider,
            null,
            resourceTableService,
            null,
            null,
            jdbcTemplate,
            analyticsTableSettings,
            periodDataProvider,
            new ColumnMapper(sqlBuilder, settingsProvider),
            sqlBuilder,
            configurationService);
    today = Date.from(LocalDate.of(2019, 7, 6).atStartOfDay(ZoneId.systemDefault()).toInstant());
  }

  @Test
  void verifyGetTableWithDataElements() {
    Program program = createProgram('A');

    DataElement deA = createDataElement('A', ValueType.TEXT, AggregationType.SUM);
    DataElement deB = createDataElement('B', ValueType.PERCENTAGE, AggregationType.SUM);
    DataElement deC = createDataElement('C', ValueType.BOOLEAN, AggregationType.NONE);
    DataElement deD = createDataElement('D', ValueType.DATE, AggregationType.LAST);
    DataElement deE = createDataElement('E', ValueType.ORGANISATION_UNIT, AggregationType.NONE);
    DataElement deF = createDataElement('F', ValueType.INTEGER, AggregationType.SUM);
    DataElement deG = createDataElement('G', ValueType.COORDINATE, AggregationType.NONE);

    ProgramStage ps1 = createProgramStage('A', Set.of(deA, deB, deC, deD, deE, deF, deG));
    Legend leA = createLegend('A', 0d, 10d);
    LegendSet lsA = createLegendSet('A');
    lsA.setLegends(Set.of(leA));

    TrackedEntityAttribute tea = createTrackedEntityAttribute('A', ValueType.INTEGER);
    tea.setLegendSets(List.of(lsA));
    ProgramTrackedEntityAttribute ptea = createProgramTrackedEntityAttribute(program, tea);
    program.setProgramStages(Set.of(ps1));

    program.setProgramAttributes(List.of(ptea));

    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));

    String aliasA = "json_extract_string(eventdatavalues, '$.%s.value') as `%s`";
    String aliasB =
        "case when json_extract_string(eventdatavalues, '$.%s.value') regexp '^(-?[0-9]+)(\\.[0-9]+)?$' then cast(json_extract_string(eventdatavalues, '$.%s.value') as double) end as `%s`";
    String aliasC =
        "case when json_extract_string(eventdatavalues, '$.%s.value') = 'true' then 1 when json_extract_string(eventdatavalues, '$.%s.value') = 'false' then 0 else null end as `%s`";
    String aliasD =
        "case when json_extract_string(eventdatavalues, '$.%s.value') regexp '^[0-9]{4}-[0-9]{2}-[0-9]{2}(\\s|T)?(([0-9]{2}:)([0-9]{2}:)?([0-9]{2}))?(|.([0-9]{3})|.([0-9]{3})Z)?$' then cast(json_extract_string(eventdatavalues, '$.%s.value') as datetime(3)) end as `%s`";
    String aliasE = "json_extract_string(eventdatavalues, '$.%s.value') as `%s`";
    String aliasF =
        """
        (select ou.name from dhis2.public.`organisationunit` ou \
        where ou.uid = json_extract_string(eventdatavalues, '$.%s.value')) as `%s`\
        """;
    String aliasG =
        "case when json_extract_string(eventdatavalues, '$.%s.value') regexp '^(-?[0-9]+)(\\.[0-9]+)?$' then cast(json_extract_string(eventdatavalues, '$.%s.value') as bigint) end as `%s`";
    String legendsetAlias =
        " (select l.uid   from   dhis2.public.`maplegend` l   inner join   dhis2.public.`trackedentityattributevalue` av          on av.trackedentityattributeid=0          and value regexp '^(-?[0-9]+)(\\.[0-9]+)?$'         and l.maplegendsetid=0         and l.startvalue <= CAST(av.value AS DECIMAL)         and l.endvalue   > CAST(av.value AS DECIMAL)   where av.trackedentityid = en.trackedentityid   limit  1) as %s";

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    when(periodDataProvider.getAvailableYears(DATABASE))
        .thenReturn(List.of(2018, 2019, now().getYear()));

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));

    new AnalyticsTableAsserter.Builder(tables.get(0))
        .withName(TABLE_PREFIX + program.getUid().toLowerCase() + STAGING_TABLE_SUFFIX)
        .withMainName(TABLE_PREFIX + program.getUid().toLowerCase())
        .withTableType(AnalyticsTableType.EVENT)
        .withColumnSize(62 + OU_NAME_HIERARCHY_COUNT)
        .addColumns(periodColumns)
        .addColumn(
            deA.getUid(),
            TEXT,
            toSelectExpression(aliasA, deA.getUid()),
            Skip.SKIP) // ValueType.TEXT
        .addColumn(
            deB.getUid(),
            DOUBLE,
            toSelectExpression(aliasB, deB.getUid()),
            IndexType.BTREE) // ValueType.PERCENTAGE
        .addColumn(
            deC.getUid(),
            INTEGER,
            toSelectExpression(aliasC, deC.getUid()),
            IndexType.BTREE) // ValueType.BOOLEAN
        .addColumn(
            deD.getUid(),
            TIMESTAMP,
            toSelectExpression(aliasD, deD.getUid()),
            IndexType.BTREE) // ValueType.DATE
        .addColumn(
            deE.getUid(),
            TEXT,
            toSelectExpression(aliasE, deE.getUid()),
            IndexType.BTREE) // ValueType.ORGANISATION_UNIT
        .addColumn(
            deF.getUid(),
            BIGINT,
            toSelectExpression(aliasG, deF.getUid()),
            IndexType.BTREE) // ValueType.INTEGER

        // element d5 also creates a Name column
        .addColumn(
            deE.getUid() + "_name", TEXT, toSelectExpression(aliasF, deE.getUid()), Skip.SKIP)
        .addColumn(
            tea.getUid() + "_" + lsA.getUid(),
            CHARACTER_11,
            legendsetAlias.formatted(tea.getUid() + "_" + lsA.getUid()),
            Skip.INCLUDE)
        .withDefaultColumns(EventAnalyticsColumn.getColumns(sqlBuilder, false, true))
        .build()
        .verify();
  }

  private String toSelectExpression(String template, String uid) {
    return String.format(template, uid, uid, uid);
  }

  @Test
  @DisplayName(
      "Tracker event reads filter by the stages of the program, a filter Doris pushes to the"
          + " source database")
  void testTrackerEventReadsFilterByProgramStages() {
    Program program = createProgram('A');
    program.setProgramType(ProgramType.WITH_REGISTRATION);
    ProgramStage stageA =
        createProgramStage(
            'A', Set.of(createDataElement('A', ValueType.TEXT, AggregationType.NONE)));
    stageA.setId(12);
    ProgramStage stageB =
        createProgramStage(
            'B', Set.of(createDataElement('B', ValueType.TEXT, AggregationType.NONE)));
    stageB.setId(9);
    program.setProgramStages(Set.of(stageA, stageB));

    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    when(periodDataProvider.getAvailableYears(DATABASE)).thenReturn(List.of(2018, 2019));
    when(jdbcTemplate.queryForList(Mockito.anyString(), Mockito.eq(Integer.class)))
        .thenReturn(List.of(2018, 2019));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(START_TIME).today(today).build();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);
    assertThat(tables, hasSize(1));

    subject.populateTable(params, new AnalyticsTablePartition(tables.get(0)));

    ArgumentCaptor<String> yearsSql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate).queryForList(yearsSql.capture(), Mockito.eq(Integer.class));
    assertTrue(
        yearsSql.getValue().contains("and ev.programstageid in (9,12)"), yearsSql.getValue());

    ArgumentCaptor<String> populateSql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate).execute(populateSql.capture());
    assertTrue(
        populateSql.getValue().contains("and ev.programstageid in (9,12)"), populateSql.getValue());
  }

  @Test
  @DisplayName(
      "Tracker events are read with a query in the source database, which filters them and removes"
          + " the parts of the JSON which analytics does not use")
  void testTrackerEventsAreReadWithReducedJson() {
    DataElement deA = createDataElement('A', ValueType.NUMBER, AggregationType.SUM);

    String sql = getPopulateSql(ProgramType.WITH_REGISTRATION, Set.of(deA));

    String expected =
        """
        select ev.uid,ev.programstageid,ev.organisationunitid,ev.attributeoptioncomboid,\
        ev.occurreddate,ev.completeddate,ev.created,ev.createdatclient,ev.lastupdated,\
        ev.lastupdatedatclient,ev.status,ev.enrollmentid,ev.scheduleddate,\
        %s,%s,\
        (select '{' || string_agg(to_json(de.uid)::text || ':{\\"value\\":' \
        || (de.datavalue->'value')::text || '}', ',') || '}' \
        from jsonb_each(ev.eventdatavalues) de(uid, datavalue) \
        where de.datavalue->>'value' is not null) as eventdatavalues \
        from trackerevent ev \
        where ev.lastupdated < '2019-08-01T00:00:00' \
        and ev.programstageid in (12) \
        and (CASE WHEN 'SCHEDULE' = ev.status THEN ev.scheduleddate ELSE ev.occurreddate END) is not null \
        and ev.status in ('COMPLETED','ACTIVE','SCHEDULE') \
        and ev.deleted = false"""
            .formatted(
                reducedUserInfo("createdbyuserinfo"), reducedUserInfo("lastupdatedbyuserinfo"));
    assertEquals(expected, getSourceQuery(sql));

    String value = "json_extract_string(eventdatavalues, '$.%s.value')".formatted(deA.getUid());
    assertTrue(
        sql.contains(
            "case when %s regexp '^(-?[0-9]+)(\\.[0-9]+)?$' then cast(%s as double) end as `%s`"
                .formatted(value, value, deA.getUid())),
        sql);
    assertAllSourceColumnsAreUsed(sql);
    assertEventsAreOnlyFilteredInSourceQuery(sql);
  }

  @Test
  @DisplayName("Single events are read without the columns which only tracker events have")
  void testSingleEventsAreReadWithReducedJson() {
    DataElement deA = createDataElement('A', ValueType.TEXT, AggregationType.NONE);

    String sql = getPopulateSql(ProgramType.WITHOUT_REGISTRATION, Set.of(deA));

    String sourceQuery = getSourceQuery(sql);
    assertTrue(
        sourceQuery.endsWith(
            """
            \sfrom singleevent ev \
            where ev.lastupdated < '2019-08-01T00:00:00' \
            and ev.programstageid = 12 \
            and (ev.occurreddate) is not null \
            and ev.status in ('COMPLETED','ACTIVE','SCHEDULE') \
            and ev.deleted = false"""),
        sourceQuery);
    assertTrue(sourceQuery.contains(" as eventdatavalues "), sourceQuery);
    assertFalse(sourceQuery.contains("enrollmentid"), sourceQuery);
    assertFalse(sourceQuery.contains("scheduleddate"), sourceQuery);
    assertAllSourceColumnsAreUsed(sql);
    assertEventsAreOnlyFilteredInSourceQuery(sql);
  }

  @ParameterizedTest
  @EnumSource(ProgramType.class)
  @DisplayName(
      "Data values are not read for a program without data elements, since Doris rejects a source"
          + " query with an unused column")
  void testDataValuesAreNotReadWithoutDataElements(ProgramType programType) {
    String sql = getPopulateSql(programType, Set.of());

    assertFalse(sql.contains("eventdatavalues"), sql);
    assertAllSourceColumnsAreUsed(sql);
  }

  @Test
  @DisplayName("A continuous update filters the events by last updated date in the source query")
  void testLatestPartitionFiltersEventsInSourceQuery() {
    Program program = createProgram('A');
    program.setProgramType(ProgramType.WITH_REGISTRATION);
    Date lastUpdate = new DateTime(2019, 3, 1, 9, 0).toDate();
    Date startTime = new DateTime(2019, 3, 1, 10, 0).toDate();
    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(startTime).build().withLatestPartition();

    when(settings.getLastSuccessfulAnalyticsTablesUpdate()).thenReturn(lastUpdate);
    when(settings.getLastSuccessfulAnalyticsTablesUpdate(AnalyticsTableType.EVENT))
        .thenReturn(lastUpdate);
    when(settings.getLastSuccessfulLatestAnalyticsPartitionUpdate(AnalyticsTableType.EVENT))
        .thenReturn(lastUpdate);
    when(jdbcTemplate.queryForList(Mockito.anyString())).thenReturn(List.of(Map.of("eventid", 1)));
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    when(periodDataProvider.getAvailableYears(DATABASE)).thenReturn(List.of(2018, 2019));
    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);
    assertThat(tables, hasSize(1));

    subject.populateTable(params, tables.get(0).getLatestTablePartition());

    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate).execute(sql.capture());
    assertTrue(
        getSourceQuery(sql.getValue())
            .contains(
                "where ev.lastupdated < '2019-03-01T10:00:00' and ev.lastupdated >= '2019-03-01T09:00:00' and "),
        sql.getValue());
    assertEventsAreOnlyFilteredInSourceQuery(sql.getValue());
  }

  @Test
  @DisplayName("Legends of data elements are resolved without reading the event table again")
  void testDataElementLegendIsResolvedFromEventValue() {
    LegendSet legendSet = createLegendSet('A');
    Legend legend = createLegend('A', 0d, 10d);
    legendSet.setLegends(Set.of(legend));
    DataElement deA = createDataElement('A', ValueType.NUMBER, AggregationType.SUM);
    deA.setLegendSets(List.of(legendSet));

    String sql = getPopulateSql(ProgramType.WITH_REGISTRATION, Set.of(deA));

    String json = "json_extract_string(eventdatavalues, '$.%s.value')".formatted(deA.getUid());
    String value =
        "case when %s regexp '^(-?[0-9]+)(\\.[0-9]+)?$' then cast(%s as double) end"
            .formatted(json, json);
    String expected =
        "(case when %s >= 0.0 and %s < 10.0 then '%s' else null end) as %s_%s"
            .formatted(value, value, legend.getUid(), deA.getUid(), legendSet.getUid());
    assertTrue(sql.contains(expected), sql);
    assertFalse(sql.contains("maplegend"), sql);
    assertEquals(1, StringUtils.countMatches(sql, "trackerevent"), sql);
  }

  @Test
  @DisplayName("A legend set without legends gives a null column, since a case needs a condition")
  void testDataElementLegendSetWithoutLegendsGivesNull() {
    LegendSet legendSet = createLegendSet('A');
    legendSet.setLegends(Set.of());
    DataElement deA = createDataElement('A', ValueType.NUMBER, AggregationType.SUM);
    deA.setLegendSets(List.of(legendSet));

    String sql = getPopulateSql(ProgramType.WITH_REGISTRATION, Set.of(deA));

    assertTrue(sql.contains(",null as %s_%s".formatted(deA.getUid(), legendSet.getUid())), sql);
    assertFalse(sql.contains("case else"), sql);
  }

  @Test
  @DisplayName(
      "Legends are tested by start value, end value and UID, so that the lowest range wins when"
          + " ranges overlap")
  void testDataElementLegendsAreTestedInRangeOrder() {
    Legend highest = createLegend('B', 5d, 15d);
    Legend wide = createLegend('C', 0d, 20d);
    Legend sameRangeLastUid = createLegend('D', 0d, 10d);
    sameRangeLastUid.setUid("legendUid0B");
    Legend sameRangeFirstUid = createLegend('E', 0d, 10d);
    sameRangeFirstUid.setUid("legendUid0A");
    LegendSet legendSet = createLegendSet('A');
    legendSet.setLegends(
        new LinkedHashSet<>(List.of(highest, wide, sameRangeLastUid, sameRangeFirstUid)));
    DataElement deA = createDataElement('A', ValueType.NUMBER, AggregationType.SUM);
    deA.setLegendSets(List.of(legendSet));

    String sql = getPopulateSql(ProgramType.WITH_REGISTRATION, Set.of(deA));

    List<String> legendUids =
        Pattern.compile("then '(\\w{11})'").matcher(sql).results().map(r -> r.group(1)).toList();
    assertEquals(
        List.of(
            sameRangeFirstUid.getUid(), sameRangeLastUid.getUid(), wide.getUid(), highest.getUid()),
        legendUids);
  }

  /** Returns the SQL which populates the event table of a program with the given data elements. */
  private String getPopulateSql(ProgramType programType, Set<DataElement> dataElements) {
    Program program = createProgram('A');
    program.setProgramType(programType);
    ProgramStage stage = createProgramStage('A', dataElements);
    stage.setId(12);
    program.setProgramStages(Set.of(stage));

    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    when(periodDataProvider.getAvailableYears(DATABASE)).thenReturn(List.of(2018, 2019));
    when(jdbcTemplate.queryForList(Mockito.anyString(), Mockito.eq(Integer.class)))
        .thenReturn(List.of(2018, 2019));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(START_TIME).today(today).build();
    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);
    assertThat(tables, hasSize(1));

    subject.populateTable(params, new AnalyticsTablePartition(tables.get(0)));

    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate).execute(sql.capture());
    return sql.getValue();
  }

  private String reducedUserInfo(String column) {
    return """
        jsonb_strip_nulls(jsonb_build_object(\
        'username', ev.%1$s->'username',\
        'firstName', ev.%1$s->'firstName',\
        'surname', ev.%1$s->'surname'))::text as %1$s"""
        .formatted(column);
  }

  /** Returns the query which reads the events in the source database. */
  private String getSourceQuery(String sql) {
    String query =
        StringUtils.substringBetween(
            sql, " from query(\"catalog\" = \"dhis2\", \"query\" = \"", "\") ev inner join ");
    assertNotNull(query, sql);
    return query;
  }

  private void assertAllSourceColumnsAreUsed(String sql) {
    String sourceQuery = getSourceQuery(sql);
    String remainder = sql.replace(sourceQuery, "");
    List<String> columns =
        Pattern.compile("(?:^select |,)ev\\.(\\w+)(?=,)|(?:::text|\\)) as (\\w+)")
            .matcher(sourceQuery)
            .results()
            .map(r -> r.group(1) != null ? r.group(1) : r.group(2))
            .toList();
    assertTrue(columns.contains("uid") && columns.contains("createdbyuserinfo"), sourceQuery);
    columns.forEach(
        column ->
            assertTrue(
                Pattern.compile("\\bev\\." + column + "\\b|\\(" + column + ",")
                    .matcher(remainder)
                    .find(),
                () -> column + " is not used in: " + remainder));
  }

  private void assertEventsAreOnlyFilteredInSourceQuery(String sql) {
    String filter = StringUtils.substringAfterLast(sql.replace(getSourceQuery(sql), ""), " where ");
    assertFalse(filter.isBlank(), sql);
    assertFalse(filter.contains("ev."), filter);
  }

  @Test
  void testRegularAnalyticsTableHasUniqueKeyOnEvent() {
    Program program = createProgram('A');
    program.setProgramType(ProgramType.WITH_REGISTRATION);

    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    when(periodDataProvider.getAvailableYears(DATABASE)).thenReturn(List.of(2018, now().getYear()));
    when(jdbcTemplate.queryForList(Mockito.anyString(), Mockito.eq(Integer.class)))
        .thenReturn(List.of(2018));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));
    AnalyticsTable table = tables.get(0);
    assertTrue(table.hasPrimaryKey());
    assertEquals(List.of("event", "year"), table.getPrimaryKey());
    assertTrue(sqlBuilder.createTable(table).contains("unique key (`event`,`year`)"));
  }

  @Test
  @DisplayName(
      "A program without a main table yet gets all its data in a continuous update, since its"
          + " staging table becomes the main table; a program with one gets the continuous window")
  void testLatestTableOfProgramWithoutMainTableStartsAtEpoch() {
    Program existing = createProgram('A');
    Program created = createProgram('C');

    Date lastFullTableUpdate = new DateTime(2019, 3, 1, 2, 0).toDate();
    Date lastLatestPartitionUpdate = new DateTime(2019, 3, 1, 9, 0).toDate();
    Date startTime = new DateTime(2019, 3, 1, 10, 0).toDate();

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(startTime).build().withLatestPartition();

    List<Map<String, Object>> queryResp = new ArrayList<>();
    queryResp.add(Map.of("eventid", 1));

    when(settings.getLastSuccessfulAnalyticsTablesUpdate()).thenReturn(lastFullTableUpdate);
    when(settings.getLastSuccessfulAnalyticsTablesUpdate(AnalyticsTableType.EVENT))
        .thenReturn(lastFullTableUpdate);
    when(settings.getLastSuccessfulLatestAnalyticsPartitionUpdate(AnalyticsTableType.EVENT))
        .thenReturn(lastLatestPartitionUpdate);
    when(jdbcTemplate.queryForList(Mockito.anyString())).thenReturn(queryResp);
    when(jdbcTemplate.queryForList(
            sqlBuilder.tableExists(AnalyticsTable.getTableName(AnalyticsTableType.EVENT, created))))
        .thenReturn(List.of());
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(existing, created));
    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);
    assertThat(tables, hasSize(2));

    assertEquals(lastLatestPartitionUpdate, tables.get(0).getLatestTablePartition().getStartDate());
    assertEquals(new Date(0L), tables.get(1).getLatestTablePartition().getStartDate());
    assertEquals(startTime, tables.get(1).getLatestTablePartition().getEndDate());
  }

  @Test
  @DisplayName(
      "removeUpdatedData materializes event keys natively for a registration program on Doris,"
          + " instead of a federated join inside DELETE")
  void testRemoveUpdatedDataMaterializesKeysNativelyForRegistration() {
    Program program = createProgram('A');
    program.setProgramType(ProgramType.WITH_REGISTRATION);
    ProgramStage programStage =
        createProgramStage(
            'A', Set.of(createDataElement('A', ValueType.TEXT, AggregationType.NONE)));
    programStage.setId(7001);
    program.setProgramStages(Set.of(programStage));

    Date lastFullTableUpdate = new DateTime(2019, 3, 1, 2, 0).toDate();
    Date lastLatestPartitionUpdate = new DateTime(2019, 3, 1, 9, 0).toDate();
    Date startTime = new DateTime(2019, 3, 1, 10, 0).toDate();

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(startTime).build().withLatestPartition();

    List<Map<String, Object>> queryResp = new ArrayList<>();
    queryResp.add(Map.of("eventid", 1));

    when(settings.getLastSuccessfulAnalyticsTablesUpdate()).thenReturn(lastFullTableUpdate);
    when(settings.getLastSuccessfulAnalyticsTablesUpdate(AnalyticsTableType.EVENT))
        .thenReturn(lastFullTableUpdate);
    when(settings.getLastSuccessfulLatestAnalyticsPartitionUpdate(AnalyticsTableType.EVENT))
        .thenReturn(lastLatestPartitionUpdate);
    when(jdbcTemplate.queryForList(Mockito.anyString())).thenReturn(queryResp);
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);
    assertThat(tables, hasSize(1));

    ArgumentCaptor<String> newEventsSql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate, Mockito.atLeastOnce()).queryForList(newEventsSql.capture());
    String newEvents =
        newEventsSql.getAllValues().stream()
            .filter(s -> s.contains("trackerevent"))
            .findFirst()
            .orElseThrow();
    assertTrue(newEvents.contains("and ev.programstageid in (7001)"), newEvents);

    subject.removeUpdatedData(tables);

    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate, Mockito.times(5)).execute(sql.capture());
    List<String> statements = sql.getAllValues();

    String drop1 = statements.get(0);
    assertTrue(drop1.toLowerCase().contains("drop table if exists"));
    assertTrue(drop1.contains("analytics_event_delete_keys"));

    String create = statements.get(1);
    assertTrue(create.toLowerCase().contains("create table"));
    assertTrue(create.contains("analytics_event_delete_keys"));
    assertTrue(create.contains("`event`"));
    assertFalse(create.contains("`year`"));

    String insert = statements.get(2);
    assertTrue(insert.toLowerCase().contains("insert into"));
    assertTrue(insert.contains("analytics_event_delete_keys"));
    assertTrue(insert.contains("trackerevent"));
    assertTrue(insert.contains("enrollment"));
    assertTrue(insert.contains("en.programid ="));
    assertTrue(insert.contains("and ev.programstageid in (7001)"), insert);
    assertTrue(insert.contains("ev.lastupdated >="));
    assertTrue(insert.contains("ev.lastupdated <"));
    assertTrue(
        insert.contains("(event) select ev.uid"),
        () -> "Expected column-list-to-select-list pairing to match exactly, got: " + insert);

    String delete = statements.get(3);
    assertTrue(delete.toLowerCase().contains("delete from"));
    assertTrue(delete.toLowerCase().contains("using"));
    assertTrue(delete.contains("analytics_event_delete_keys"));
    assertTrue(delete.contains("ax.event=k.event"));
    assertFalse(delete.contains("trackerevent"));
    assertFalse(delete.contains("enrollment"));

    String drop2 = statements.get(4);
    assertTrue(drop2.toLowerCase().contains("drop table"));
    assertTrue(drop2.contains("analytics_event_delete_keys"));
  }

  @Test
  @DisplayName(
      "removeUpdatedData materializes event keys natively for a single event program on Doris,"
          + " instead of a federated join inside DELETE")
  void testRemoveUpdatedDataMaterializesKeysNativelyForSingleEvent() {
    ProgramStage psA = new ProgramStage();
    psA.setId(123456);

    Program program = createProgram('A');
    program.setProgramType(ProgramType.WITHOUT_REGISTRATION);
    program.setProgramStages(Set.of(psA));

    Date lastFullTableUpdate = new DateTime(2019, 3, 1, 2, 0).toDate();
    Date lastLatestPartitionUpdate = new DateTime(2019, 3, 1, 9, 0).toDate();
    Date startTime = new DateTime(2019, 3, 1, 10, 0).toDate();

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(startTime).build().withLatestPartition();

    List<Map<String, Object>> queryResp = new ArrayList<>();
    queryResp.add(Map.of("eventid", 1));

    when(settings.getLastSuccessfulAnalyticsTablesUpdate()).thenReturn(lastFullTableUpdate);
    when(settings.getLastSuccessfulAnalyticsTablesUpdate(AnalyticsTableType.EVENT))
        .thenReturn(lastFullTableUpdate);
    when(settings.getLastSuccessfulLatestAnalyticsPartitionUpdate(AnalyticsTableType.EVENT))
        .thenReturn(lastLatestPartitionUpdate);
    when(jdbcTemplate.queryForList(Mockito.anyString())).thenReturn(queryResp);
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);
    assertThat(tables, hasSize(1));

    subject.removeUpdatedData(tables);

    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate, Mockito.times(5)).execute(sql.capture());
    List<String> statements = sql.getAllValues();

    String drop1 = statements.get(0);
    assertTrue(drop1.toLowerCase().contains("drop table if exists"));
    assertTrue(drop1.contains("analytics_event_delete_keys"));

    String create = statements.get(1);
    assertTrue(create.toLowerCase().contains("create table"));
    assertTrue(create.contains("analytics_event_delete_keys"));
    assertTrue(create.contains("`event`"));
    assertFalse(create.contains("`year`"));

    String insert = statements.get(2);
    assertTrue(insert.toLowerCase().contains("insert into"));
    assertTrue(insert.contains("analytics_event_delete_keys"));
    assertTrue(insert.contains("singleevent"));
    assertTrue(insert.contains("ev.programstageid ="));
    assertTrue(insert.contains("ev.lastupdated >="));
    assertTrue(insert.contains("ev.lastupdated <"));
    assertTrue(
        insert.contains("(event) select ev.uid"),
        () -> "Expected column-list-to-select-list pairing to match exactly, got: " + insert);

    String delete = statements.get(3);
    assertTrue(delete.toLowerCase().contains("delete from"));
    assertTrue(delete.toLowerCase().contains("using"));
    assertTrue(delete.contains("analytics_event_delete_keys"));
    assertTrue(delete.contains("ax.event=k.event"));
    assertFalse(delete.contains("singleevent"));

    String drop2 = statements.get(4);
    assertTrue(drop2.toLowerCase().contains("drop table"));
    assertTrue(drop2.contains("analytics_event_delete_keys"));
  }
}
