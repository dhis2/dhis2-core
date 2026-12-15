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
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hisp.dhis.db.model.DataType.BIGINT;
import static org.hisp.dhis.db.model.DataType.CHARACTER_11;
import static org.hisp.dhis.db.model.DataType.DOUBLE;
import static org.hisp.dhis.db.model.DataType.GEOMETRY;
import static org.hisp.dhis.db.model.DataType.GEOMETRY_POINT;
import static org.hisp.dhis.db.model.DataType.INTEGER;
import static org.hisp.dhis.db.model.DataType.TEXT;
import static org.hisp.dhis.db.model.DataType.TIMESTAMP;
import static org.hisp.dhis.db.model.Table.STAGING_TABLE_SUFFIX;
import static org.hisp.dhis.db.model.constraint.Nullable.NULL;
import static org.hisp.dhis.period.PeriodDataProvider.PeriodSource.DATABASE;
import static org.hisp.dhis.period.PeriodType.PERIOD_TYPES;
import static org.hisp.dhis.program.ProgramType.WITHOUT_REGISTRATION;
import static org.hisp.dhis.program.ProgramType.WITH_REGISTRATION;
import static org.hisp.dhis.system.util.SqlUtils.quote;
import static org.hisp.dhis.test.TestBase.createCategory;
import static org.hisp.dhis.test.TestBase.createCategoryCombo;
import static org.hisp.dhis.test.TestBase.createDataElement;
import static org.hisp.dhis.test.TestBase.createProgram;
import static org.hisp.dhis.test.TestBase.createProgramStage;
import static org.hisp.dhis.test.TestBase.createProgramTrackedEntityAttribute;
import static org.hisp.dhis.test.TestBase.createTrackedEntityAttribute;
import static org.hisp.dhis.test.TestBase.getDate;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.ResultSet;
import java.time.LocalDate;
import java.time.Year;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOptionGroupSet;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.configuration.Configuration;
import org.hisp.dhis.configuration.ConfigurationService;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.db.model.IndexType;
import org.hisp.dhis.db.sql.PostgreSqlBuilder;
import org.hisp.dhis.db.sql.SqlBuilder;
import org.hisp.dhis.organisationunit.OrganisationUnitGroupSet;
import org.hisp.dhis.organisationunit.OrganisationUnitLevel;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.period.PeriodDataProvider;
import org.hisp.dhis.period.PeriodDataProvider.PeriodSource;
import org.hisp.dhis.period.PeriodType;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.program.ProgramTrackedEntityAttribute;
import org.hisp.dhis.resourcetable.ResourceTableService;
import org.hisp.dhis.setting.SystemSettings;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.test.random.BeanRandomizer;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.joda.time.DateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;

/**
 * @author Luciano Fiandesio
 */
@ExtendWith(MockitoExtension.class)
class JdbcEventAnalyticsTableManagerTest {
  @Mock private IdentifiableObjectManager idObjectManager;

  @Mock private OrganisationUnitService organisationUnitService;

  @Mock private CategoryService categoryService;

  @Mock private SystemSettingsProvider settingsProvider;

  @Mock private SystemSettings settings;

  @Mock private JdbcTemplate jdbcTemplate;

  @Mock private ResourceTableService resourceTableService;

  @Mock private PeriodDataProvider periodDataProvider;

  @Mock private AnalyticsTableSettings analyticsTableSettings;

  @Mock private ConfigurationService configurationService;

  @Mock private Configuration configuration;

  @Spy private SqlBuilder sqlBuilder = new PostgreSqlBuilder();

  private JdbcEventAnalyticsTableManager subject;

  private Date today;

  private static final Date START_TIME = new DateTime(2019, 8, 1, 0, 0).toDate();

  private static final String TABLE_PREFIX = "analytics_event_";

  private static final String DATE_CLAUSE =
      "CASE WHEN 'SCHEDULE' = ev.status THEN ev.scheduleddate ELSE ev.occurreddate END";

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

  private final BeanRandomizer rnd = BeanRandomizer.create();

  @BeforeEach
  public void setUp() {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);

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
    when(settings.getLastSuccessfulResourceTablesUpdate()).thenReturn(new Date(0L));
  }

  @Test
  void verifyGetLatestAnalyticsTables() {
    Program prA = createProgram('A');
    Program prB = createProgram('B');
    Program prC = createProgram('C');
    Program prD = createProgram('D');
    List<Program> programs = List.of(prA, prB, prC, prD);

    Date lastFullTableUpdate = new DateTime(2019, 3, 1, 2, 0).toDate();
    Date lastLatestPartitionUpdate = new DateTime(2019, 3, 1, 9, 0).toDate();
    Date startTime = new DateTime(2019, 3, 1, 10, 0).toDate();

    Set<String> skipPrograms = new HashSet<>();
    skipPrograms.add(prC.getUid());
    skipPrograms.add(prD.getUid());

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .startTime(startTime)
            .skipPrograms(skipPrograms)
            .build()
            .withLatestPartition();

    List<Map<String, Object>> queryResp = new ArrayList<>();
    queryResp.add(Map.of("dataelementid", 1));

    when(settings.getLastSuccessfulAnalyticsTablesUpdate()).thenReturn(lastFullTableUpdate);
    when(settings.getLastSuccessfulLatestAnalyticsPartitionUpdate())
        .thenReturn(lastLatestPartitionUpdate);
    when(jdbcTemplate.queryForList(Mockito.anyString())).thenReturn(queryResp);
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(programs);
    whenConfigurationPeriodSettings();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);
    assertThat(tables, hasSize(2));

    AnalyticsTable tableA = tables.get(0);
    AnalyticsTable tableB = tables.get(1);

    assertThat(tableA, notNullValue());
    assertThat(tableB, notNullValue());

    AnalyticsTablePartition partitionA = tableA.getLatestTablePartition();
    AnalyticsTablePartition partitionB = tableA.getLatestTablePartition();

    assertThat(partitionA, notNullValue());
    assertThat(partitionA.isLatestPartition(), equalTo(true));
    assertThat(partitionA.getStartDate(), equalTo(lastFullTableUpdate));
    assertThat(partitionA.getEndDate(), equalTo(startTime));

    assertThat(partitionB, notNullValue());
    assertThat(partitionB.isLatestPartition(), equalTo(true));
    assertThat(partitionB.getStartDate(), equalTo(lastFullTableUpdate));
    assertThat(partitionB.getEndDate(), equalTo(startTime));
  }

  @Test
  void verifyGetTableWithCategoryCombo() {
    Program program = createProgram('A');

    Category categoryA = createCategory('A');
    categoryA.setCreated(getDate(2019, 12, 3));
    Category categoryB = createCategory('B');
    categoryA.setCreated(getDate(2018, 8, 5));
    CategoryCombo categoryCombo = createCategoryCombo('B', categoryA, categoryB);

    addCategoryCombo(program, categoryCombo);

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    mockPeriodYears(List.of(2018, 2019, now().getYear()));
    whenConfigurationPeriodSettings();

    mockDataYears(program, List.of(2018, 2019));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));

    new AnalyticsTableAsserter.Builder(tables.get(0))
        .withTableType(AnalyticsTableType.EVENT)
        .withName(TABLE_PREFIX + program.getUid().toLowerCase() + STAGING_TABLE_SUFFIX)
        .withMainName(TABLE_PREFIX + program.getUid().toLowerCase())
        .withColumnSize(59 + OU_NAME_HIERARCHY_COUNT)
        .withDefaultColumns(EventAnalyticsColumn.getColumns(sqlBuilder, false, true))
        .addColumns(periodColumns)
        .addColumn(
            categoryA.getUid(),
            CHARACTER_11,
            ("acs." + quote(categoryA.getUid())),
            categoryA.getCreated())
        .addColumn(
            categoryB.getUid(),
            CHARACTER_11,
            ("acs." + quote(categoryB.getUid())),
            categoryB.getCreated())
        .build()
        .verify();
  }

  @Test
  void verifyClientSideTimestampsColumns() {
    Program program = createProgram('A');
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    mockDataYears(program, List.of(2018, 2019));
    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));

    AnalyticsTableColumn lastUpdated = getColumn("lastupdated", tables.get(0));
    AnalyticsTableColumn created = getColumn("created", tables.get(0));

    assertThat(
        lastUpdated.getSelectExpression(),
        is(
            """
            case when ev.lastupdatedatclient is not null \
            then ev.lastupdatedatclient else ev.lastupdated end"""));
    assertThat(
        created.getSelectExpression(),
        is(
            """
            case when ev.createdatclient is not null \
            then ev.createdatclient else ev.created end"""));
  }

  @Test
  void verifyAnalyticsEventTableHasDefaultPartition() {
    Program program = createProgram('A');
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    mockPeriodYears(List.of(2021, 2022, 2023, 2024, 2025));

    mockDataYears(program, List.of());
    whenConfigurationPeriodSettings();

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));

    assertThat(tables.get(0).getTablePartitions().get(0).getYear(), equalTo(Year.now().getValue()));
  }

  private AnalyticsTableColumn getColumn(String column, AnalyticsTable analyticsTable) {
    return analyticsTable.getDimensionColumns().stream()
        .filter(col -> col.getName().equals(column))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Column '" + column + "' not found"));
  }

  @Test
  void verifyGetTableWithDataElements() {
    Program program = createProgram('A');

    DataElement d1 = createDataElement('Z', ValueType.TEXT, AggregationType.SUM);
    DataElement d2 = createDataElement('P', ValueType.PERCENTAGE, AggregationType.SUM);
    DataElement d3 = createDataElement('Y', ValueType.BOOLEAN, AggregationType.NONE);
    DataElement d4 = createDataElement('W', ValueType.DATE, AggregationType.LAST);
    DataElement d5 = createDataElement('G', ValueType.ORGANISATION_UNIT, AggregationType.NONE);
    DataElement d6 = createDataElement('H', ValueType.INTEGER, AggregationType.SUM);
    DataElement d7 = createDataElement('U', ValueType.COORDINATE, AggregationType.NONE);

    ProgramStage ps1 = createProgramStage('A', Set.of(d1, d2, d3, d4, d5, d6, d7));

    program.setProgramStages(Set.of(ps1));

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    whenConfigurationPeriodSettings();

    String aliasD1 = "eventdatavalues #>> '{%s, value}' as \"%s\"";
    String aliasD2 =
        """
        case when eventdatavalues #>> '{deabcdefghP, value}' ~* '^(-?[0-9]+)(\\.[0-9]+)?$' \
        then cast(eventdatavalues #>> '{deabcdefghP, value}' as double precision) end as "deabcdefghP\"""";
    String aliasD3 =
        """
        case when eventdatavalues #>> '{deabcdefghY, value}' = 'true' then 1 \
        when eventdatavalues #>> '{deabcdefghY, value}' = 'false' then 0 else null end as "deabcdefghY\"""";
    String aliasD4 =
        """
        case when eventdatavalues #>> '{deabcdefghW, value}' ~* '^[0-9]{4}-[0-9]{2}-[0-9]{2}(\\s|T)?(([0-9]{2}:)([0-9]{2}:)?([0-9]{2}))?(|.([0-9]{3})|.([0-9]{3})Z)?$' \
        then cast(eventdatavalues #>> '{deabcdefghW, value}' as timestamp) end as "deabcdefghW\"""";
    String aliasD5 =
        "eventdatavalues #>> '{" + d5.getUid() + ", value}' as \"" + d5.getUid() + "\"";
    String aliasD6 =
        """
        case when eventdatavalues #>> '{deabcdefghH, value}' ~* '^(-?[0-9]+)(\\.[0-9]+)?$' \
        then cast(eventdatavalues #>> '{deabcdefghH, value}' as bigint) end as "deabcdefghH\"""";
    String aliasD7 =
        """
        ST_GeomFromGeoJSON('{\"type\":\"Point\", \"coordinates\":' || (eventdatavalues #>> '{deabcdefghU, value}') || ', "crs":{"type":"name", "properties":{"name":"EPSG:4326"}}}') as "deabcdefghU\"""";
    String aliasD5_geo =
        "(select ou.geometry from \"organisationunit\" ou where ou.uid = eventdatavalues #>> '{"
            + d5.getUid()
            + ", value}') as \""
            + d5.getUid()
            + "\"";
    String aliasD5_name =
        "(select ou.name from \"organisationunit\" ou where ou.uid = eventdatavalues #>> '{"
            + d5.getUid()
            + ", value}') as \""
            + d5.getUid()
            + "\"";
    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    mockDataYears(program, List.of(2018, 2019));
    whenConfigurationPeriodSettings();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));

    new AnalyticsTableAsserter.Builder(tables.get(0))
        .withName(TABLE_PREFIX + program.getUid().toLowerCase() + STAGING_TABLE_SUFFIX)
        .withMainName(TABLE_PREFIX + program.getUid().toLowerCase())
        .withTableType(AnalyticsTableType.EVENT)
        .withColumnSize(66 + OU_NAME_HIERARCHY_COUNT)
        .addColumns(periodColumns)
        .addColumn(
            d1.getUid(),
            TEXT,
            toSelectExpression(aliasD1, d1.getUid()),
            Skip.SKIP) // ValueType.TEXT
        .addColumn(
            d2.getUid(),
            DOUBLE,
            toSelectExpression(aliasD2, d2.getUid()),
            IndexType.BTREE) // ValueType.PERCENTAGE
        .addColumn(
            d3.getUid(),
            INTEGER,
            toSelectExpression(aliasD3, d3.getUid()),
            IndexType.BTREE) // ValueType.BOOLEAN
        .addColumn(
            d4.getUid(),
            TIMESTAMP,
            toSelectExpression(aliasD4, d4.getUid()),
            IndexType.BTREE) // ValueType.DATE
        .addColumn(
            d5.getUid(),
            TEXT,
            toSelectExpression(aliasD5, d5.getUid()),
            IndexType.BTREE) // ValueType.ORGANISATION_UNIT
        .addColumn(
            d6.getUid(),
            BIGINT,
            toSelectExpression(aliasD6, d6.getUid()),
            IndexType.BTREE) // ValueType.INTEGER
        .addColumn(
            d7.getUid(),
            GEOMETRY_POINT,
            toSelectExpression(aliasD7, d7.getUid())) // ValueType.COORDINATES
        // element d5 also creates a Geo column
        .addColumn(d5.getUid() + "_geom", GEOMETRY, aliasD5_geo, IndexType.GIST)
        // element d5 also creates a Name column
        .addColumn(d5.getUid() + "_name", TEXT, aliasD5_name, Skip.SKIP)
        .withDefaultColumns(EventAnalyticsColumn.getColumns(sqlBuilder, false, true))
        .build()
        .verify();
  }

  @Test
  void verifyGetTableWithTrackedEntityAttribute() {
    Program program = createProgram('A');

    TrackedEntityAttribute tea1 = rnd.nextObject(TrackedEntityAttribute.class);
    tea1.setValueType(ValueType.ORGANISATION_UNIT);
    tea1.setSkipAnalytics(false);

    ProgramTrackedEntityAttribute tea = new ProgramTrackedEntityAttribute(program, tea1);

    program.setProgramAttributes(List.of(tea));

    DataElement d1 = createDataElement('Z', ValueType.TEXT, AggregationType.SUM);

    ProgramStage ps1 = createProgramStage('A', Set.of(d1));

    program.setProgramStages(Set.of(ps1));

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    whenConfigurationPeriodSettings();

    String aliasD1 =
        """
        eventdatavalues #>> '{deabcdefghZ, value}' as "deabcdefghZ\"""";
    String aliasTeaUid = "%s.value";

    String ouGeometryQuery =
        String.format(
            """
            (select ou.geometry from "organisationunit" ou where ou.uid = %1$s.value) as %1$s""",
            quote(tea1.getUid()));

    String ouNameQuery =
        String.format(
            """
            (select ou.name from "organisationunit" ou where ou.uid = %1$s.value) as %1$s""",
            quote(tea1.getUid()));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    mockDataYears(program, List.of(2018, 2019));

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));

    new AnalyticsTableAsserter.Builder(tables.get(0))
        .withName(TABLE_PREFIX + program.getUid().toLowerCase() + STAGING_TABLE_SUFFIX)
        .withMainName(TABLE_PREFIX + program.getUid().toLowerCase())
        .withTableType(AnalyticsTableType.EVENT)
        .withColumnSize(61 + OU_NAME_HIERARCHY_COUNT)
        .addColumns(periodColumns)
        .addColumn(d1.getUid(), TEXT, toSelectExpression(aliasD1, d1.getUid()), Skip.SKIP)
        .addColumn(tea1.getUid(), TEXT, String.format(aliasTeaUid, quote(tea1.getUid())))
        // Org unit geometry column
        .addColumn(tea1.getUid() + "_geom", GEOMETRY, ouGeometryQuery, IndexType.GIST)
        // Org unit name column
        .addColumn(tea1.getUid() + "_name", TEXT, ouNameQuery, Skip.SKIP)
        .withDefaultColumns(EventAnalyticsColumn.getColumns(sqlBuilder, false, true))
        .build()
        .verify();
  }

  @Test
  void verifyGetTableWithSkippedTrackedEntityAttribute() {
    Program program = createProgram('A');

    TrackedEntityAttribute tea1 = rnd.nextObject(TrackedEntityAttribute.class);
    tea1.setValueType(ValueType.ORGANISATION_UNIT);
    tea1.setSkipAnalytics(true);

    ProgramTrackedEntityAttribute tea = new ProgramTrackedEntityAttribute(program, tea1);

    program.setProgramAttributes(List.of(tea));

    DataElement d1 = createDataElement('Z', ValueType.TEXT, AggregationType.SUM);

    ProgramStage ps1 = createProgramStage('A', Set.of(d1));

    program.setProgramStages(Set.of(ps1));

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    whenConfigurationPeriodSettings();

    String aliasD1 =
        """
        eventdatavalues #>> '{deabcdefghZ, value}' as "deabcdefghZ\"""";

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    mockDataYears(program, List.of(2018, 2019));

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));

    new AnalyticsTableAsserter.Builder(tables.get(0))
        .withName(TABLE_PREFIX + program.getUid().toLowerCase() + STAGING_TABLE_SUFFIX)
        .withMainName(TABLE_PREFIX + program.getUid().toLowerCase())
        .withTableType(AnalyticsTableType.EVENT)
        .withColumnSize(58 + OU_NAME_HIERARCHY_COUNT)
        .addColumns(periodColumns)
        .addColumn(d1.getUid(), TEXT, toSelectExpression(aliasD1, d1.getUid()), Skip.SKIP)
        .withDefaultColumns(EventAnalyticsColumn.getColumns(sqlBuilder, false, true))
        .build()
        .verify();
  }

  @Test
  void verifyDataElementTypeOrgUnitFetchesOuNameWhenPopulatingEventAnalyticsTable() {
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    Program programA = createProgram('A');

    DataElement d5 = createDataElement('G', ValueType.ORGANISATION_UNIT, AggregationType.NONE);

    ProgramStage ps1 = createProgramStage('A', Set.of(d5));

    programA.setProgramStages(Set.of(ps1));

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(programA));
    whenConfigurationPeriodSettings();

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    mockDataYears(programA, List.of(2018, 2019));

    List<AnalyticsTable> analyticsTables = subject.getAnalyticsTables(params);
    assertFalse(analyticsTables.isEmpty());
    AnalyticsTablePartition partition = new AnalyticsTablePartition(analyticsTables.get(0));

    subject.populateTable(params, partition);
    verify(jdbcTemplate).execute(sql.capture());

    String ouUidQuery =
        String.format(
            """
            eventdatavalues #>> '{%s, value}' as %s""",
            d5.getUid(), quote(d5.getUid()));

    String ouNameQuery =
        String.format(
            """
            (select ou.name from "organisationunit" ou where ou.uid = \
            eventdatavalues #>> '{%s, value}') as %s""",
            d5.getUid(), quote(d5.getUid()));

    assertThat(sql.getValue(), containsString(ouUidQuery));
    assertThat(sql.getValue(), containsString(ouNameQuery));
  }

  @Test
  void verifyTeiTypeOrgUnitFetchesOuNameWhenPopulatingEventAnalyticsTable() {
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    Program programA = createProgram('A');

    TrackedEntityAttribute tea = createTrackedEntityAttribute('a', ValueType.ORGANISATION_UNIT);
    tea.setId(9999);

    ProgramTrackedEntityAttribute programTrackedEntityAttribute =
        createProgramTrackedEntityAttribute(programA, tea);

    programA.setProgramAttributes(List.of(programTrackedEntityAttribute));

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(programA));
    whenConfigurationPeriodSettings();

    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    mockDataYears(programA, List.of(2018, 2019));

    List<AnalyticsTable> analyticsTables = subject.getAnalyticsTables(params);
    assertFalse(analyticsTables.isEmpty());
    AnalyticsTablePartition partition = new AnalyticsTablePartition(analyticsTables.get(0));

    subject.populateTable(params, partition);
    verify(jdbcTemplate).execute(sql.capture());

    String ouUidQuery = String.format("%s.value", quote(tea.getUid()));

    String ouGeometryQuery =
        String.format(
            """
            (select ou.geometry from "organisationunit" ou where ou.uid = %1$s.value) as %1$s""",
            quote(tea.getUid()));

    String ouNameQuery =
        String.format(
            """
            (select ou.name from "organisationunit" ou where ou.uid = %1$s.value) as %1$s""",
            quote(tea.getUid()));

    assertThat(sql.getValue(), containsString(ouUidQuery));
    assertThat(sql.getValue(), containsString(ouGeometryQuery));
    assertThat(sql.getValue(), containsString(ouNameQuery));
  }

  @Test
  void verifyOrgUnitOwnershipJoinsWhenPopulatingEventAnalyticsTable() {
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    Program programA = createProgram('A');
    programA.setProgramType(WITH_REGISTRATION);

    TrackedEntityAttribute tea = createTrackedEntityAttribute('a', ValueType.ORGANISATION_UNIT);
    tea.setId(9999);

    ProgramTrackedEntityAttribute programTrackedEntityAttribute =
        createProgramTrackedEntityAttribute(programA, tea);

    programA.setProgramAttributes(List.of(programTrackedEntityAttribute));

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(programA));
    whenConfigurationPeriodSettings();

    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    mockDataYears(programA, List.of(2018, 2019));

    List<AnalyticsTable> analyticsTables = subject.getAnalyticsTables(params);
    assertFalse(analyticsTables.isEmpty());
    AnalyticsTablePartition partition = new AnalyticsTablePartition(analyticsTables.get(0));

    subject.populateTable(params, partition);

    verify(jdbcTemplate).execute(sql.capture());

    String ouEnrollmentLeftJoin =
        "left join \"organisationunit\" enrollmentou on en.organisationunitid=enrollmentou.organisationunitid";
    String ouRegistrationLeftJoin =
        "left join \"organisationunit\" registrationou on te.organisationunitid=registrationou.organisationunitid";

    assertThat(sql.getValue(), containsString(ouEnrollmentLeftJoin));
    assertThat(sql.getValue(), containsString(ouRegistrationLeftJoin));
  }

  @Test
  void verifyGetAnalyticsTableWithOuLevels() {
    List<OrganisationUnitLevel> ouLevels = rnd.objects(OrganisationUnitLevel.class, 2).toList();
    ProgramStage psA = new ProgramStage();
    psA.setId(123456);

    Program programA = rnd.nextObject(Program.class);
    programA.setId(0);
    programA.setProgramType(WITH_REGISTRATION);
    programA.setProgramStages(Set.of(psA));

    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(programA));
    when(organisationUnitService.getFilledOrganisationUnitLevels()).thenReturn(ouLevels);
    mockDataYears(programA, List.of(2018, 2019));
    whenConfigurationPeriodSettings();

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(START_TIME).build();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));

    int extraColumnsOnlyForRegistration = 2;

    new AnalyticsTableAsserter.Builder(tables.get(0))
        .withName(TABLE_PREFIX + programA.getUid().toLowerCase() + STAGING_TABLE_SUFFIX)
        .withMainName(TABLE_PREFIX + programA.getUid().toLowerCase())
        .withTableType(AnalyticsTableType.EVENT)
        .withColumnSize(
            EventAnalyticsColumn.getColumns(sqlBuilder, false, true).size()
                + PeriodType.getAvailablePeriodTypes().size()
                + (programA.isRegistration() ? extraColumnsOnlyForRegistration : 0)
                + ouLevels.size()
                + OU_NAME_HIERARCHY_COUNT)
        .addColumns(periodColumns)
        .withDefaultColumns(EventAnalyticsColumn.getColumns(sqlBuilder, false, true))
        .addColumn(("uidlevel" + ouLevels.get(0).getLevel()), col -> match(ouLevels.get(0), col))
        .addColumn(("uidlevel" + ouLevels.get(1).getLevel()), col -> match(ouLevels.get(1), col))
        .build()
        .verify();
  }

  @Test
  void verifyGetAnalyticsTableWithOuGroupSet() {
    List<OrganisationUnitGroupSet> ouGroupSet =
        rnd.objects(OrganisationUnitGroupSet.class, 2).toList();
    ProgramStage psA = new ProgramStage();
    psA.setId(123456);

    Program programA = rnd.nextObject(Program.class);
    programA.setId(0);
    programA.setProgramType(WITHOUT_REGISTRATION);
    programA.setProgramStages(Set.of(psA));

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(programA));
    when(idObjectManager.getDataDimensionsNoAcl(OrganisationUnitGroupSet.class))
        .thenReturn(ouGroupSet);
    whenConfigurationPeriodSettings();

    mockPeriodYears(List.of(2018, 2019, now().getYear()));
    mockDataYears(programA, List.of(2018, 2019));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(START_TIME).build();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));

    new AnalyticsTableAsserter.Builder(tables.get(0))
        .withName(TABLE_PREFIX + programA.getUid().toLowerCase() + STAGING_TABLE_SUFFIX)
        .withMainName(TABLE_PREFIX + programA.getUid().toLowerCase())
        .withTableType(AnalyticsTableType.EVENT)
        .withColumnSize(
            EventAnalyticsColumn.getColumns(sqlBuilder, false, false).size()
                + PeriodType.getAvailablePeriodTypes().size()
                + ouGroupSet.size()
                + (programA.isRegistration() ? 1 : 0)
                + OU_NAME_HIERARCHY_COUNT)
        .addColumns(periodColumns)
        .withDefaultColumns(EventAnalyticsColumn.getColumns(sqlBuilder, false, false))
        .addColumn(ouGroupSet.get(0).getUid(), col -> match(ouGroupSet.get(0), col))
        .addColumn(ouGroupSet.get(1).getUid(), col -> match(ouGroupSet.get(1), col))
        .build()
        .verify();
  }

  @Test
  void verifyGetAnalyticsTableWithOptionGroupSets() {
    List<CategoryOptionGroupSet> cogs = rnd.objects(CategoryOptionGroupSet.class, 2).toList();
    ProgramStage psA = new ProgramStage();
    psA.setId(123456);

    Program programA = rnd.nextObject(Program.class);
    programA.setId(0);
    programA.setProgramType(WITH_REGISTRATION);
    programA.setProgramStages(Set.of(psA));

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(programA));
    when(categoryService.getAttributeCategoryOptionGroupSetsNoAcl()).thenReturn(cogs);
    whenConfigurationPeriodSettings();

    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    mockDataYears(programA, List.of(2018, 2019));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(START_TIME).build();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(1));

    int extraColumnsOnlyForRegistration = 2;

    new AnalyticsTableAsserter.Builder(tables.get(0))
        .withName(TABLE_PREFIX + programA.getUid().toLowerCase() + STAGING_TABLE_SUFFIX)
        .withMainName(TABLE_PREFIX + programA.getUid().toLowerCase())
        .withTableType(AnalyticsTableType.EVENT)
        .withColumnSize(
            EventAnalyticsColumn.getColumns(sqlBuilder, false, true).size()
                + PeriodType.getAvailablePeriodTypes().size()
                + cogs.size()
                + (programA.isRegistration() ? extraColumnsOnlyForRegistration : 0)
                + OU_NAME_HIERARCHY_COUNT)
        .addColumns(periodColumns)
        .withDefaultColumns(EventAnalyticsColumn.getColumns(sqlBuilder, false, true))
        .addColumn(cogs.get(0).getUid(), col -> match(cogs.get(0), col))
        .addColumn(cogs.get(1).getUid(), col -> match(cogs.get(1), col))
        .build()
        .verify();
  }

  private void whenConfigurationPeriodSettings() {
    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));
  }

  private void match(OrganisationUnitGroupSet ouGroupSet, AnalyticsTableColumn col) {
    String expression = "ougs." + quote(ouGroupSet.getUid());
    assertNotNull(col);
    assertThat(col.getSelectExpression(), is(expression));
    match(col);
  }

  private void match(OrganisationUnitLevel ouLevel, AnalyticsTableColumn col) {
    String expression = "ous." + quote("uidlevel" + ouLevel.getLevel());
    assertNotNull(col);
    assertThat(col.getSelectExpression(), is(expression));
    match(col);
  }

  private void match(CategoryOptionGroupSet cog, AnalyticsTableColumn col) {
    String expression = "acs." + quote(cog.getUid());
    assertNotNull(col);
    assertThat(col.getSelectExpression(), is(expression));
    match(col);
  }

  private void match(AnalyticsTableColumn col) {
    assertNotNull(col.getCreated());
    assertThat(col.getDataType(), is(CHARACTER_11));
    assertThat(col.isSkipIndex(), is(false));
    assertThat(col.getNullable(), is(NULL));
    assertThat(col.getIndexColumns(), hasSize(0));
  }

  @Test
  void verifyTeaTypeOrgUnitFetchesOuNameWhenPopulatingEventAnalyticsTable() {
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    Program programA = createProgram('A');
    programA.setProgramType(WITH_REGISTRATION);

    TrackedEntityAttribute tea = createTrackedEntityAttribute('a', ValueType.ORGANISATION_UNIT);
    tea.setId(9999);

    ProgramTrackedEntityAttribute programTrackedEntityAttribute =
        createProgramTrackedEntityAttribute(programA, tea);

    programA.setProgramAttributes(List.of(programTrackedEntityAttribute));

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(programA));
    when(configurationService.getConfiguration()).thenReturn(configuration);
    when(configuration.getDataOutputPeriodTypes())
        .thenReturn(PERIOD_TYPES.stream().collect(toUnmodifiableSet()));

    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    mockDataYears(programA, List.of(2018, 2019));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    List<AnalyticsTable> analyticsTables = subject.getAnalyticsTables(params);
    assertFalse(analyticsTables.isEmpty());
    AnalyticsTablePartition partition = new AnalyticsTablePartition(analyticsTables.get(0));

    subject.populateTable(params, partition);

    verify(jdbcTemplate).execute(sql.capture());

    String ouUidQuery = String.format("%s.value", quote(tea.getUid()));

    String ouGeometryQuery =
        String.format(
            """
            (select ou.geometry from "organisationunit" ou where ou.uid = %1$s.value) as %1$s""",
            quote(tea.getUid()));

    String ouNameQuery =
        String.format(
            """
            (select ou.name from "organisationunit" ou where ou.uid = %1$s.value) as %1$s""",
            quote(tea.getUid()));

    assertThat(sql.getValue(), containsString(ouUidQuery));
    assertThat(sql.getValue(), containsString(ouGeometryQuery));
    assertThat(sql.getValue(), containsString(ouNameQuery));
  }

  @Test
  @DisplayName("removeUpdatedData deletes from the live table, not the staging table")
  void removeUpdatedDataTargetsLiveTable() {
    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    Program program = createProgram('A');
    program.setProgramType(WITH_REGISTRATION);

    Date lastFullTableUpdate = new DateTime(2019, 3, 1, 2, 0).toDate();
    Date lastLatestPartitionUpdate = new DateTime(2019, 3, 1, 9, 0).toDate();
    Date startTime = new DateTime(2019, 3, 1, 10, 0).toDate();

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(startTime).build().withLatestPartition();

    List<Map<String, Object>> queryResp = new ArrayList<>();
    queryResp.add(Map.of("eventid", 1));

    when(settings.getLastSuccessfulAnalyticsTablesUpdate()).thenReturn(lastFullTableUpdate);
    when(settings.getLastSuccessfulLatestAnalyticsPartitionUpdate())
        .thenReturn(lastLatestPartitionUpdate);
    when(jdbcTemplate.queryForList(Mockito.anyString())).thenReturn(queryResp);
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(program));
    whenConfigurationPeriodSettings();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);
    assertThat(tables, hasSize(1));

    subject.removeUpdatedData(tables);

    verify(jdbcTemplate).execute(sql.capture());

    String mainTableName = TABLE_PREFIX + program.getUid().toLowerCase();
    assertThat(sql.getValue(), containsString(quote(mainTableName)));
    assertThat(sql.getValue(), not(containsString(quote(mainTableName + STAGING_TABLE_SUFFIX))));
    assertThat(sql.getValue(), containsString("and 1 = 0"));
  }

  @Test
  @DisplayName(
      "On Postgres a program without a main table gets the same continuous window as any other,"
          + " without checking whether its main table exists")
  void latestTableOfProgramWithoutMainTableKeepsWindowOnPostgres() {
    Program created = createProgram('C');

    Date lastFullTableUpdate = new DateTime(2019, 3, 1, 2, 0).toDate();
    Date lastLatestPartitionUpdate = new DateTime(2019, 3, 1, 9, 0).toDate();
    Date startTime = new DateTime(2019, 3, 1, 10, 0).toDate();

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(startTime).build().withLatestPartition();

    List<Map<String, Object>> queryResp = new ArrayList<>();
    queryResp.add(Map.of("eventid", 1));
    String tableExistsSql =
        sqlBuilder.tableExists(AnalyticsTable.getTableName(AnalyticsTableType.EVENT, created));

    when(settings.getLastSuccessfulAnalyticsTablesUpdate()).thenReturn(lastFullTableUpdate);
    when(settings.getLastSuccessfulLatestAnalyticsPartitionUpdate())
        .thenReturn(lastLatestPartitionUpdate);
    when(jdbcTemplate.queryForList(Mockito.anyString())).thenReturn(queryResp);
    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(created));
    whenConfigurationPeriodSettings();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);
    assertThat(tables, hasSize(1));

    assertNotEquals(new Date(0L), tables.get(0).getLatestTablePartition().getStartDate());
    verify(jdbcTemplate, never()).queryForList(tableExistsSql);
  }

  @Test
  @DisplayName("Data years come from one query for each event table, by program stage")
  void dataYearsComeFromOneQueryForEachEventTable() {
    ProgramStage stageA1 = createProgramStage('A', Set.of());
    stageA1.setId(11);
    ProgramStage stageA2 = createProgramStage('B', Set.of());
    stageA2.setId(12);
    Program programA = createProgram('A');
    programA.setProgramStages(Set.of(stageA1, stageA2));
    ProgramStage stageB = createProgramStage('C', Set.of());
    stageB.setId(21);
    Program programB = createProgram('B');
    programB.setProgramStages(Set.of(stageB));
    ProgramStage stageC = createProgramStage('D', Set.of());
    stageC.setId(31);
    Program programC = createProgram('C');
    programC.setProgramType(WITHOUT_REGISTRATION);
    programC.setProgramStages(Set.of(stageC));

    when(idObjectManager.getAllNoAcl(Program.class))
        .thenReturn(List.of(programA, programB, programC));
    whenConfigurationPeriodSettings();
    mockPeriodYears(List.of(2018, 2019, 2020));
    doAnswer(
            invocation -> {
              RowCallbackHandler handler = invocation.getArgument(1);
              String sql = invocation.getArgument(0);
              List<long[]> rows =
                  sql.contains("trackerevent")
                      ? List.of(new long[] {11, 2018}, new long[] {12, 2019}, new long[] {21, 2020})
                      : List.<long[]>of(new long[] {31, 2019});
              for (long[] row : rows) {
                ResultSet rs = mock(ResultSet.class);
                when(rs.getLong("programstageid")).thenReturn(row[0]);
                when(rs.getInt("supportedyear")).thenReturn((int) row[1]);
                handler.processRow(rs);
              }
              return null;
            })
        .when(jdbcTemplate)
        .query(anyString(), any(RowCallbackHandler.class));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder().startTime(START_TIME).build();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate, times(2)).query(sql.capture(), any(RowCallbackHandler.class));
    assertEquals(
        "select temp.programstageid, temp.supportedyear from "
            + "(select distinct ev.programstageid as programstageid, extract(year from "
            + DATE_CLAUSE
            + ") as supportedyear "
            + "from \"trackerevent\" ev "
            + "where ev.lastupdated <= '2019-08-01T00:00:00' "
            + "and ev.programstageid in (11,12,21) and ("
            + DATE_CLAUSE
            + ") is not null and ("
            + DATE_CLAUSE
            + ") > '1000-01-01' and ev.\"deleted\" = false ) as temp "
            + "where temp.supportedyear >= 2018 and temp.supportedyear <= 2020",
        sql.getAllValues().get(0));
    assertEquals(
        "select temp.programstageid, temp.supportedyear from "
            + "(select distinct ev.programstageid as programstageid, "
            + "extract(year from ev.occurreddate) as supportedyear "
            + "from \"singleevent\" ev "
            + "where ev.lastupdated <= '2019-08-01T00:00:00' and ev.programstageid in (31) "
            + "and (ev.occurreddate) is not null "
            + "and (ev.occurreddate) > '1000-01-01' and ev.\"deleted\" = false ) as temp "
            + "where temp.supportedyear >= 2018 and temp.supportedyear <= 2020",
        sql.getAllValues().get(1));

    assertEquals(List.of(2018, 2019), partitionYears(tables, programA));
    assertEquals(List.of(2020), partitionYears(tables, programB));
    assertEquals(List.of(2019), partitionYears(tables, programC));
  }

  @Test
  @DisplayName("Tracker event data years filter the from date on the plain date columns too")
  void trackerEventDataYearsFilterFromDateOnPlainColumns() {
    Program programA = createProgram('A');

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(programA));
    whenConfigurationPeriodSettings();
    mockPeriodYears(List.of(2018, 2019, now().getYear()));

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .build();

    subject.getAnalyticsTables(params);

    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate).query(sql.capture(), any(RowCallbackHandler.class));
    assertThat(
        sql.getValue(),
        containsString(
            "and ("
                + DATE_CLAUSE
                + ") >= '2018-01-01' and (ev.occurreddate >= '2018-01-01'"
                + " or ev.scheduleddate >= '2018-01-01')"));
  }

  @Test
  @DisplayName("getRegularAnalyticsTables excludes programs listed in skipPrograms")
  void getRegularAnalyticsTablesExcludesSkippedPrograms() {
    Program prA = createProgram('A');
    Program prB = createProgram('B');
    Program prC = createProgram('C');
    Program prD = createProgram('D');
    addStage(prA, 'A', 101);
    addStage(prB, 'B', 102);
    addStage(prC, 'C', 103);
    addStage(prD, 'D', 104);

    Set<String> skipPrograms = new HashSet<>();
    skipPrograms.add(prC.getUid());
    skipPrograms.add(prD.getUid());

    AnalyticsTableUpdateParams params =
        AnalyticsTableUpdateParams.newBuilder()
            .lastYears(2)
            .startTime(START_TIME)
            .today(today)
            .skipPrograms(skipPrograms)
            .build();

    when(idObjectManager.getAllNoAcl(Program.class)).thenReturn(List.of(prA, prB, prC, prD));
    mockPeriodYears(List.of(2018, 2019, now().getYear()));
    whenConfigurationPeriodSettings();

    List<AnalyticsTable> tables = subject.getAnalyticsTables(params);

    assertThat(tables, hasSize(2));

    List<String> programUids = tables.stream().map(t -> t.getProgram().getUid()).toList();
    assertThat(programUids, not(hasItem(prC.getUid())));
    assertThat(programUids, not(hasItem(prD.getUid())));

    ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
    verify(jdbcTemplate).query(sql.capture(), any(RowCallbackHandler.class));
    assertThat(sql.getValue(), containsString("and ev.programstageid in (101,102) "));
  }

  private void addStage(Program program, char uniqueCharacter, long id) {
    ProgramStage stage = createProgramStage(uniqueCharacter, Set.of());
    stage.setId(id);
    program.setProgramStages(Set.of(stage));
  }

  private String toSelectExpression(String template, String uid) {
    return String.format(template, uid, uid, uid);
  }

  private void addCategoryCombo(Program program, CategoryCombo categoryCombo) {
    program.setCategoryCombo(categoryCombo);
  }

  /** Makes the data years queries return the given years for each stage of the given program. */
  private void mockDataYears(Program program, List<Integer> years) {
    mockDataYears(Map.of(program, years));
  }

  /** Makes the data years queries return the given years for each stage of each given program. */
  private void mockDataYears(Map<Program, List<Integer>> yearsByProgram) {
    doAnswer(
            invocation -> {
              RowCallbackHandler handler = invocation.getArgument(1);
              for (Map.Entry<Program, List<Integer>> entry : yearsByProgram.entrySet()) {
                for (ProgramStage stage : entry.getKey().getProgramStages()) {
                  for (Integer year : entry.getValue()) {
                    ResultSet rs = mock(ResultSet.class);
                    when(rs.getLong("programstageid")).thenReturn(stage.getId());
                    when(rs.getInt("supportedyear")).thenReturn(year);
                    handler.processRow(rs);
                  }
                }
              }
              return null;
            })
        .when(jdbcTemplate)
        .query(anyString(), any(RowCallbackHandler.class));
  }

  private List<Integer> partitionYears(List<AnalyticsTable> tables, Program program) {
    return tables.stream()
        .filter(t -> t.getProgram().equals(program))
        .flatMap(t -> t.getTablePartitions().stream())
        .map(AnalyticsTablePartition::getYear)
        .sorted()
        .toList();
  }

  private void mockPeriodYears(List<Integer> years) {
    when(analyticsTableSettings.getPeriodSource()).thenReturn(PeriodSource.DATABASE);
    when(periodDataProvider.getAvailableYears(DATABASE)).thenReturn(years);
  }
}
