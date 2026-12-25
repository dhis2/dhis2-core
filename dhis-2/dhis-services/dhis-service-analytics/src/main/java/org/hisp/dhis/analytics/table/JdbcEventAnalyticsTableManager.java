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

import static java.lang.String.join;
import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toSet;
import static org.apache.commons.collections4.CollectionUtils.isEmpty;
import static org.apache.commons.lang3.StringUtils.EMPTY;
import static org.apache.commons.lang3.StringUtils.isNotBlank;
import static org.hisp.dhis.analytics.AnalyticsStringUtils.replaceQualify;
import static org.hisp.dhis.analytics.DataType.NUMERIC;
import static org.hisp.dhis.analytics.table.ColumnRegex.NUMERIC_REGEXP;
import static org.hisp.dhis.analytics.util.AnalyticsUtils.getColumnType;
import static org.hisp.dhis.commons.util.TextUtils.emptyIfTrue;
import static org.hisp.dhis.commons.util.TextUtils.format;
import static org.hisp.dhis.commons.util.TextUtils.replace;
import static org.hisp.dhis.db.model.DataType.CHARACTER_11;
import static org.hisp.dhis.db.model.DataType.INTEGER;
import static org.hisp.dhis.program.ProgramType.WITHOUT_REGISTRATION;
import static org.hisp.dhis.system.util.MathUtils.NUMERIC_LENIENT_REGEXP;
import static org.hisp.dhis.util.DateUtils.toLongDate;
import static org.hisp.dhis.util.DateUtils.toMediumDate;

import java.time.Year;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.hisp.dhis.analytics.AnalyticsTableHookService;
import org.hisp.dhis.analytics.AnalyticsTableType;
import org.hisp.dhis.analytics.AnalyticsTableUpdateParams;
import org.hisp.dhis.analytics.partition.PartitionManager;
import org.hisp.dhis.analytics.table.model.AnalyticsDimensionType;
import org.hisp.dhis.analytics.table.model.AnalyticsTable;
import org.hisp.dhis.analytics.table.model.AnalyticsTableColumn;
import org.hisp.dhis.analytics.table.model.AnalyticsTablePartition;
import org.hisp.dhis.analytics.table.model.Skip;
import org.hisp.dhis.analytics.table.setting.AnalyticsTableSettings;
import org.hisp.dhis.analytics.table.util.ColumnMapper;
import org.hisp.dhis.analytics.table.util.PartitionUtils;
import org.hisp.dhis.calendar.Calendar;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.commons.collection.ListUtils;
import org.hisp.dhis.configuration.ConfigurationService;
import org.hisp.dhis.dataapproval.DataApprovalLevelService;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.db.model.Column;
import org.hisp.dhis.db.model.DataType;
import org.hisp.dhis.db.model.Logged;
import org.hisp.dhis.db.model.Table;
import org.hisp.dhis.db.sql.SqlBuilder;
import org.hisp.dhis.legend.Legend;
import org.hisp.dhis.legend.LegendSet;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.period.PeriodDataProvider;
import org.hisp.dhis.period.PeriodType;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.program.ProgramType;
import org.hisp.dhis.resourcetable.ResourceTableService;
import org.hisp.dhis.setting.SystemSettings;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.Assert;

/**
 * @author Lars Helge Overland
 */
@Slf4j
@Service("org.hisp.dhis.analytics.EventAnalyticsTableManager")
public class JdbcEventAnalyticsTableManager extends AbstractEventJdbcTableManager {

  static final String[] EXPORTABLE_EVENT_STATUSES = {"'COMPLETED'", "'ACTIVE'", "'SCHEDULE'"};

  private static final List<String> PRIMARY_KEY = List.of("event", "year");

  /** Event table columns, other than JSON columns, read when populating the analytics tables. */
  private static final List<String> EVENT_SOURCE_COLUMNS =
      List.of(
          "ev.uid",
          "ev.programstageid",
          "ev.organisationunitid",
          "ev.attributeoptioncomboid",
          "ev.occurreddate",
          "ev.completeddate",
          "ev.created",
          "ev.createdatclient",
          "ev.lastupdated",
          "ev.lastupdatedatclient",
          "ev.status");

  /** Columns in addition to {@link #EVENT_SOURCE_COLUMNS} which only tracker events have. */
  private static final List<String> TRACKER_EVENT_SOURCE_COLUMNS =
      List.of("ev.enrollmentid", "ev.scheduleddate");

  /**
   * The data values of an event with only the {@code value} property of each. Data values without a
   * value are left out. The JSON is written as text, because PostgreSQL needs more time to build it
   * with {@code jsonb_object_agg}, and Doris reads the events on one connection.
   */
  private static final String REDUCED_EVENT_DATA_VALUES =
      """
      (select '{' || string_agg(to_json(de.uid)::text || ':{"value":' \
      || (de.datavalue->'value')::text || '}', ',') || '}' \
      from jsonb_each(ev.eventdatavalues) de(uid, datavalue) \
      where de.datavalue->>'value' is not null) as eventdatavalues""";

  /** Lowest range first, with the UID as tie-breaker so that the order is always the same. */
  private static final Comparator<Legend> LEGEND_RANGE_ORDER =
      Comparator.comparing(Legend::getStartValue)
          .thenComparing(Legend::getEndValue)
          .thenComparing(Legend::getUid);

  public JdbcEventAnalyticsTableManager(
      IdentifiableObjectManager idObjectManager,
      OrganisationUnitService organisationUnitService,
      CategoryService categoryService,
      SystemSettingsProvider settingsProvider,
      DataApprovalLevelService dataApprovalLevelService,
      ResourceTableService resourceTableService,
      AnalyticsTableHookService tableHookService,
      PartitionManager partitionManager,
      @Qualifier("analyticsJdbcTemplate") JdbcTemplate jdbcTemplate,
      AnalyticsTableSettings analyticsTableSettings,
      PeriodDataProvider periodDataProvider,
      ColumnMapper columnMapper,
      SqlBuilder sqlBuilder,
      ConfigurationService configurationService) {
    super(
        idObjectManager,
        organisationUnitService,
        categoryService,
        settingsProvider,
        dataApprovalLevelService,
        resourceTableService,
        tableHookService,
        partitionManager,
        jdbcTemplate,
        analyticsTableSettings,
        periodDataProvider,
        columnMapper,
        sqlBuilder,
        configurationService);
  }

  @Override
  public AnalyticsTableType getAnalyticsTableType() {
    return AnalyticsTableType.EVENT;
  }

  @Override
  @Transactional
  public List<AnalyticsTable> getAnalyticsTables(AnalyticsTableUpdateParams params) {
    log.info(
        "Get tables using earliest: {}, spatial support: {}",
        params.getFromDate(),
        isGeospatialSupport());

    List<Integer> availableDataYears =
        periodDataProvider.getAvailableYears(analyticsTableSettings.getPeriodSource());

    return params.isLatestUpdate()
        ? getLatestAnalyticsTables(params)
        : getRegularAnalyticsTables(params, availableDataYears);
  }

  /**
   * Creates a list of {@link AnalyticsTable} for each program. The tables contain a partition for
   * each year for which events exist.
   *
   * @param params the {@link AnalyticsTableUpdateParams}.
   * @param availableDataYears
   * @return a list of {@link AnalyticsTableUpdateParams}.
   */
  private List<AnalyticsTable> getRegularAnalyticsTables(
      AnalyticsTableUpdateParams params, List<Integer> availableDataYears) {
    Calendar calendar = PeriodType.getCalendar();
    List<AnalyticsTable> tables = new ArrayList<>();
    Logged logged = analyticsTableSettings.getTableLogged();

    List<Program> programs =
        params.isSkipPrograms()
            ? idObjectManager.getAllNoAcl(Program.class).stream()
                .filter(p -> !params.getSkipPrograms().contains(p.getUid()))
                .toList()
            : idObjectManager.getAllNoAcl(Program.class);

    Integer firstDataYear = availableDataYears.get(0);
    Integer latestDataYear = availableDataYears.get(availableDataYears.size() - 1);

    for (Program program : programs) {
      List<Integer> yearsForPartitionTables =
          getYearsForPartitionTable(getDataYears(params, program, firstDataYear, latestDataYear));

      Collections.sort(yearsForPartitionTables);

      AnalyticsTable table =
          new AnalyticsTable(
              getAnalyticsTableType(),
              getColumns(program),
              sqlBuilder.requiresUniqueKeyAnalyticsTables() ? PRIMARY_KEY : List.of(),
              logged,
              program);

      for (Integer year : yearsForPartitionTables) {
        List<String> checks = getPartitionChecks(year, PartitionUtils.getEndDate(calendar, year));
        table.addTablePartition(
            checks,
            year,
            PartitionUtils.getStartDate(calendar, year),
            PartitionUtils.getEndDate(calendar, year));
      }

      if (table.hasTablePartitions()) {
        tables.add(table);
      }
    }

    return tables;
  }

  /**
   * Creates a list of {@link AnalyticsTable} with a partition each or the "latest" data. The start
   * date of the partition is the time of the last successful full analytics table update. The end
   * date of the partition is the start time of this analytics table update process.
   *
   * @param params the {@link AnalyticsTableUpdateParams}.
   * @return a list of {@link AnalyticsTableUpdateParams}.
   */
  private List<AnalyticsTable> getLatestAnalyticsTables(AnalyticsTableUpdateParams params) {
    SystemSettings settings = settingsProvider.getCurrentSettings();
    Date lastFullTableUpdate = settings.getLastSuccessfulAnalyticsTablesUpdate();
    Date lastAnyTableUpdate = getLastAnyTableUpdate(settings);

    Assert.isTrue(
        lastFullTableUpdate.getTime() > 0L,
        "A full analytics table update process must be run prior to a latest partition update");

    // Engines without a unique key on analytics tables (Postgres) wholesale-replace the latest
    // partition on every run, so its window must always span back to the last full rebuild, or
    // data captured by an earlier continuous run would be discarded rather than carried forward.
    // Engines with a unique key (Doris) instead merge into the persistent main table with
    // natural-key deduplication, so it's safe and correct to only (re)process what changed since
    // the last continuous run.
    Date startDate =
        sqlBuilder.requiresUniqueKeyAnalyticsTables() ? lastAnyTableUpdate : lastFullTableUpdate;
    Date endDate = params.getStartTime();

    List<AnalyticsTable> tables = new ArrayList<>();

    Logged logged = analyticsTableSettings.getTableLogged();

    List<Program> programs =
        params.isSkipPrograms()
            ? idObjectManager.getAllNoAcl(Program.class).stream()
                .filter(p -> !params.getSkipPrograms().contains(p.getUid()))
                .collect(toList())
            : idObjectManager.getAllNoAcl(Program.class);

    for (Program program : programs) {
      // On databases which merge the latest partition into the main table (Doris), a program
      // without a main table yet (e.g. created after the last full rebuild) gets all of its data,
      // since its staging table becomes the main table and later runs only merge into it. A window
      // starting at the last update would leave out its events last updated before then. Other
      // databases replace the latest partition with the same window on every run.
      boolean fullHistory =
          sqlBuilder.requiresUniqueKeyAnalyticsTables()
              && !tableExists(AnalyticsTable.getTableName(getAnalyticsTableType(), program));
      Date programStartDate = fullHistory ? new Date(0L) : startDate;
      Date updatedSince = fullHistory ? new Date(0L) : lastAnyTableUpdate;

      boolean hasUpdatedData = hasUpdatedLatestData(updatedSince, endDate, program);

      if (hasUpdatedData) {
        AnalyticsTable table =
            new AnalyticsTable(
                getAnalyticsTableType(),
                getColumns(program),
                sqlBuilder.requiresUniqueKeyAnalyticsTables() ? PRIMARY_KEY : List.of(),
                logged,
                program);
        table.addTablePartition(
            List.of(), AnalyticsTablePartition.LATEST_PARTITION, programStartDate, endDate);
        tables.add(table);

        log.info(
            "Added latest event analytics partition for program: '{}', start: '{}' and end: '{}'",
            program.getUid(),
            toLongDate(programStartDate),
            toLongDate(endDate));
      } else {
        log.info(
            "No updated latest event data found for program: '{}', start: '{}' and end: '{}",
            program.getUid(),
            toLongDate(updatedSince),
            toLongDate(endDate));
      }
    }

    return tables;
  }

  /**
   * Indicates whether event data stored between the given start and end date and for the given
   * program exists.
   *
   * @param startDate start date to look for.
   * @param endDate end date to look for.
   * @param program the {@link Program}.
   * @return true whether event data exists, false otherwise.
   */
  private boolean hasUpdatedLatestData(Date startDate, Date endDate, Program program) {
    boolean hasNewTrackerEvents = false;
    boolean hasNewSingleEvents = false;

    if (program.isRegistration()) {
      hasNewTrackerEvents = hasNewTrackerEvents(startDate, endDate, program);
    }

    if (program.isWithoutRegistration()) {
      hasNewSingleEvents = hasNewSingleEvents(startDate, endDate, program);
    }

    return hasNewTrackerEvents || hasNewSingleEvents;
  }

  /**
   * Checks whether we have new single events added into the system.
   *
   * @param startDate start date to look for.
   * @param endDate end date to look for.
   * @param program the {@link Program}.
   * @return true if it has a new single event, false otherwise.
   */
  private boolean hasNewSingleEvents(Date startDate, Date endDate, Program program) {
    String programStageId =
        String.valueOf(
            program.isSingleProgramStage()
                ? program.getProgramStages().stream().toList().get(0).getId()
                : EMPTY);
    String sql =
        replaceQualify(
            sqlBuilder,
            """
                select ev.eventid \
                from ${singleevent} ev \
                where ev.programstageid = ${programStageId} \
                and ev.lastupdated >= '${startDate}' \
                and ev.lastupdated < '${endDate}' \
                limit 1;""",
            Map.of(
                "programStageId", String.valueOf(programStageId),
                "startDate", toLongDate(startDate),
                "endDate", toLongDate(endDate)));

    return !jdbcTemplate.queryForList(sql).isEmpty();
  }

  /**
   * Checks whether we have new tracker events added into the system.
   *
   * @param startDate start date to look for.
   * @param endDate end date to look for.
   * @param program the {@link Program}.
   * @return true if it has a new single event, false otherwise.
   */
  private boolean hasNewTrackerEvents(Date startDate, Date endDate, Program program) {
    String sql =
        replaceQualify(
            sqlBuilder,
            """
                select ev.eventid \
                from ${trackerevent} ev \
                inner join ${enrollment} en on ev.enrollmentid=en.enrollmentid \
                where en.programid = ${programId} \
                and ${programStageFilter} \
                and ev.lastupdated >= '${startDate}' \
                and ev.lastupdated < '${endDate}' \
                limit 1;""",
            Map.of(
                "programId", String.valueOf(program.getId()),
                "programStageFilter", getProgramStageFilter(program),
                "startDate", toLongDate(startDate),
                "endDate", toLongDate(endDate)));

    return !jdbcTemplate.queryForList(sql).isEmpty();
  }

  @Override
  public void removeUpdatedData(List<AnalyticsTable> tables) {
    for (AnalyticsTable table : tables) {
      AnalyticsTablePartition partition = table.getLatestTablePartition();
      Program program = table.getProgram();

      if (sqlBuilder.requiresUniqueKeyAnalyticsTables()) {
        removeUpdatedDataViaStagingKeys(table, program, partition);
      } else {
        String sql = getSubquerySql(table, program, partition);

        if (isNotBlank(sql)) {
          invokeTimeAndLog(sql, "Remove updated events for table: '{}'", table.getMainName());
        }
      }
    }
  }

  /**
   * Removes updated and deleted events on databases which do not require a unique key for analytics
   * tables (Postgres, ClickHouse). Runs entirely against local tables, so the federated-join
   * problem {@link #removeUpdatedDataViaStagingKeys} works around does not apply here.
   */
  private String getSubquerySql(
      AnalyticsTable table, Program program, AnalyticsTablePartition partition) {

    String sql = null;
    if (table.getProgram().isRegistration()) {
      sql =
          replaceQualify(
              sqlBuilder,
              """
                  delete from ${tableName} ax \
                  where ax.event in ( \
                  select ev.uid \
                  from ${trackerevent} ev \
                  inner join ${enrollment} en on ev.enrollmentid=en.enrollmentid \
                  where en.programid = ${programId} \
                  and ${programStageFilter} \
                  and ev.lastupdated >= '${startDate}' \
                  and ev.lastupdated < '${endDate}');""",
              Map.of(
                  "tableName", sqlBuilder.qualifyTable(table.getMainName()),
                  "programId", String.valueOf(program.getId()),
                  "programStageFilter", getProgramStageFilter(program),
                  "startDate", toLongDate(partition.getStartDate()),
                  "endDate", toLongDate(partition.getEndDate())));
    } else {
      if (isEmpty(program.getProgramStages()) || program.getProgramStages().size() > 1) {
        log.warn("Single event program {}, must have one stage", program.getUid());
      } else {
        String programStageId =
            String.valueOf(
                program.isSingleProgramStage()
                    ? program.getProgramStages().stream().toList().get(0).getId()
                    : EMPTY);
        sql =
            replaceQualify(
                sqlBuilder,
                """
                  delete from ${tableName} ax \
                  where ax.event in ( \
                  select ev.uid \
                  from ${singleevent} ev \
                  where ev.programstageid = ${programStageId} \
                  and ev.lastupdated >= '${startDate}' \
                  and ev.lastupdated < '${endDate}');""",
                Map.of(
                    "tableName", sqlBuilder.qualifyTable(table.getMainName()),
                    "programStageId", String.valueOf(programStageId),
                    "startDate", toLongDate(partition.getStartDate()),
                    "endDate", toLongDate(partition.getEndDate())));
      }
    }
    return sql;
  }

  /**
   * Removes updated and deleted events on databases which require a unique key for analytics tables
   * (Doris). The equivalent single {@code delete ... using <federated table>} statement is avoided
   * here because it joins a live federated table (the operational database's {@code
   * trackerevent}/{@code singleevent}) against local tables inside a {@code delete}, which is
   * dramatically slower than the same join shape used as a plain {@code select} (as {@link
   * #populateTable} already does). Instead, the matching rows' {@code event} UID is first
   * materialized into a small native staging table via that proven-fast federated {@code select},
   * and the actual delete runs entirely locally against that staging table. Unlike the aggregate
   * ({@code DATA_VALUE}) case, an analytics event row is identified by its {@code event} UID alone
   * (one physical table per program, one row per event). {@link #PRIMARY_KEY} also includes {@code
   * year} only because Doris requires the partition column in a unique key. The staging table
   * therefore carries just {@code event}, and the delete matches on it across all years, so an
   * event whose date moved to a different year is still removed.
   */
  private void removeUpdatedDataViaStagingKeys(
      AnalyticsTable table, Program program, AnalyticsTablePartition partition) {
    if (program.isRegistration()) {
      removeUpdatedTrackerEventsViaStagingKeys(table, program, partition);
    } else if (isEmpty(program.getProgramStages()) || program.getProgramStages().size() > 1) {
      log.warn("Single event program {}, must have one stage", program.getUid());
    } else {
      removeUpdatedSingleEventsViaStagingKeys(table, program, partition);
    }
  }

  private void removeUpdatedTrackerEventsViaStagingKeys(
      AnalyticsTable table, Program program, AnalyticsTablePartition partition) {
    String keysTableName = getDeleteKeysTableName();

    invokeTimeAndLog(
        sqlBuilder.dropTableIfExistsCascade(keysTableName), "Drop delete-keys staging table (pre)");

    invokeTimeAndLog(
        sqlBuilder.createTable(newDeleteKeysTable(keysTableName)),
        "Create delete-keys staging table");

    String insertSql =
        replaceQualify(
            sqlBuilder,
            """
            insert into ${keysTableName} (event) \
            select ev.uid \
            from ${trackerevent} ev \
            inner join ${enrollment} en on ev.enrollmentid=en.enrollmentid \
            where en.programid = ${programId} \
            and ${programStageFilter} \
            and ev.lastupdated >= '${startDate}' and ev.lastupdated < '${endDate}';""",
            Map.of(
                "keysTableName", quote(keysTableName),
                "programId", String.valueOf(program.getId()),
                "programStageFilter", getProgramStageFilter(program),
                "startDate", toLongDate(partition.getStartDate()),
                "endDate", toLongDate(partition.getEndDate())));

    invokeTimeAndLog(insertSql, "Populate delete-keys staging table");

    invokeTimeAndLog(
        deleteFromMainTableUsingKeysSql(table, keysTableName),
        "Remove updated events for table: '{}'",
        table.getMainName());

    invokeTimeAndLog(
        sqlBuilder.dropTableIfExistsCascade(keysTableName),
        "Drop delete-keys staging table (post)");
  }

  private void removeUpdatedSingleEventsViaStagingKeys(
      AnalyticsTable table, Program program, AnalyticsTablePartition partition) {
    String programStageId =
        String.valueOf(
            program.isSingleProgramStage()
                ? program.getProgramStages().stream().toList().get(0).getId()
                : EMPTY);
    String keysTableName = getDeleteKeysTableName();

    invokeTimeAndLog(
        sqlBuilder.dropTableIfExistsCascade(keysTableName), "Drop delete-keys staging table (pre)");

    invokeTimeAndLog(
        sqlBuilder.createTable(newDeleteKeysTable(keysTableName)),
        "Create delete-keys staging table");

    String insertSql =
        replaceQualify(
            sqlBuilder,
            """
            insert into ${keysTableName} (event) \
            select ev.uid \
            from ${singleevent} ev \
            where ev.programstageid = ${programStageId} \
            and ev.lastupdated >= '${startDate}' and ev.lastupdated < '${endDate}';""",
            Map.of(
                "keysTableName", quote(keysTableName),
                "programStageId", programStageId,
                "startDate", toLongDate(partition.getStartDate()),
                "endDate", toLongDate(partition.getEndDate())));

    invokeTimeAndLog(insertSql, "Populate delete-keys staging table");

    invokeTimeAndLog(
        deleteFromMainTableUsingKeysSql(table, keysTableName),
        "Remove updated events for table: '{}'",
        table.getMainName());

    invokeTimeAndLog(
        sqlBuilder.dropTableIfExistsCascade(keysTableName),
        "Drop delete-keys staging table (post)");
  }

  private String deleteFromMainTableUsingKeysSql(AnalyticsTable table, String keysTableName) {
    return replace(
        """
        delete from ${tableName} ax \
        using ${keysTableName} k \
        where ax.event=k.event;""",
        Map.of(
            "tableName", quote(table.getMainName()),
            "keysTableName", quote(keysTableName)));
  }

  private String getDeleteKeysTableName() {
    return getAnalyticsTableType().getTableName() + "_delete_keys";
  }

  private Table newDeleteKeysTable(String keysTableName) {
    return new Table(keysTableName, List.of(new Column("event", CHARACTER_11)), List.of());
  }

  @Override
  protected List<String> getPartitionChecks(Integer year, Date endDate) {
    Objects.requireNonNull(year);
    return List.of("yearly = '" + year + "'");
  }

  @Override
  public void populateTable(AnalyticsTableUpdateParams params, AnalyticsTablePartition partition) {
    List<Integer> availablePeriodYears =
        periodDataProvider.getAvailableYears(analyticsTableSettings.getPeriodSource());
    Integer firstYear = availablePeriodYears.get(0);
    Integer latestYear = availablePeriodYears.get(availablePeriodYears.size() - 1);
    Program program = partition.getMasterTable().getProgram();
    String partitionClause = getPartitionClause(partition, program.isRegistration());
    String attributeJoinClause = getAttributeValueJoinClause(program);
    String tableName = partition.getName();

    if (program.isRegistration()) {
      insertTrackerProgramEvents(
          params,
          partition,
          firstYear,
          latestYear,
          program,
          partitionClause,
          attributeJoinClause,
          tableName);
    } else {
      insertEventProgramEvents(params, partition, firstYear, latestYear, program, tableName);
    }
  }

  /**
   * It inserts new single events into the given table analytics event table, using the given
   * parameters.
   *
   * @param params the {@link AnalyticsTableUpdateParams}.
   * @param partition the {@link AnalyticsTablePartition}.
   * @param firstYear the initial year of the period/date range.
   * @param latestYear the end year of the period/date range.
   * @param program the {@link Program}.
   * @param tableName the name of the table to be populated.
   */
  private void insertEventProgramEvents(
      AnalyticsTableUpdateParams params,
      AnalyticsTablePartition partition,
      Integer firstYear,
      Integer latestYear,
      Program program,
      String tableName) {
    String partitionClauseSingleEvent = getPartitionClause(partition, program.isRegistration());
    String programStageId =
        String.valueOf(
            program.isSingleProgramStage()
                ? program.getProgramStages().stream().toList().get(0).getId()
                : EMPTY);
    List<AnalyticsTableColumn> columns = partition.getMasterTable().getAnalyticsTableColumns();
    String eventFilter =
        getEventFilter(
            params,
            partitionClauseSingleEvent,
            "ev.programstageid = " + programStageId,
            "ev.occurreddate");
    String fromClauseSingleEvent =
        qualifyResourceTables(
            replaceQualify(
                sqlBuilder,
                """
                \sfrom ${eventSource} ev \
                inner join ${programstage} ps on ev.programstageid=ps.programstageid \
                inner join ${organisationunit} ou on ev.organisationunitid=ou.organisationunitid \
                left join analytics_rs_dateperiodstructure dps on cast(${eventDateExpression} as date)=dps.dateperiod \
                left join analytics_rs_orgunitstructure ous on ev.organisationunitid=ous.organisationunitid \
                left join analytics_rs_organisationunitgroupsetstructure ougs on ev.organisationunitid=ougs.organisationunitid \
                inner join analytics_rs_categorystructure acs on ev.attributeoptioncomboid=acs.categoryoptioncomboid \
                ${extraJoinClause}\
                where (ougs.startdate is null or dps.monthstartdate=ougs.startdate) \
                and dps.year >= ${firstYear} \
                and dps.year <= ${latestYear}${eventFilterClause}""",
                Map.ofEntries(
                    Map.entry("eventSource", getEventSource(program, columns, eventFilter)),
                    Map.entry("eventFilterClause", getEventFilterClause(eventFilter)),
                    Map.entry("eventDateExpression", "ev.occurreddate"),
                    Map.entry("enDeletedClause", sqlBuilder.isFalse("en", "deleted")),
                    Map.entry("teDeletedClause", sqlBuilder.isFalse("te", "deleted")),
                    Map.entry("firstYear", String.valueOf(firstYear)),
                    Map.entry("latestYear", String.valueOf(latestYear)),
                    Map.entry("extraJoinClause", collectColumnJoinClauses(columns)))));

    populateTableInternal(tableName, columns, fromClauseSingleEvent);
  }

  /**
   * It inserts new tracker events into the given table analytics event table, using the given
   * parameters.
   *
   * @param params the {@link AnalyticsTableUpdateParams}.
   * @param partition the {@link AnalyticsTablePartition}.
   * @param firstYear the initial year of the period/date range.
   * @param latestYear the end year of the period/date range.
   * @param program the {@link Program}.
   * @param tableName the name of the table to be populated.
   */
  private void insertTrackerProgramEvents(
      AnalyticsTableUpdateParams params,
      AnalyticsTablePartition partition,
      Integer firstYear,
      Integer latestYear,
      Program program,
      String partitionClause,
      String attributeJoinClause,
      String tableName) {
    List<AnalyticsTableColumn> columns = partition.getMasterTable().getAnalyticsTableColumns();
    String eventFilter =
        getEventFilter(
            params, partitionClause, getProgramStageFilter(program), eventDateExpression);
    String fromClause =
        replaceQualify(
            sqlBuilder,
            """
                \sfrom ${eventSource} ev \
                inner join ${enrollment} en on ev.enrollmentid=en.enrollmentid \
                inner join ${programstage} ps on ev.programstageid=ps.programstageid \
                inner join ${program} pr on en.programid=pr.programid and ${enDeletedClause} \
                left join ${trackedentity} te on en.trackedentityid=te.trackedentityid and ${teDeletedClause} \
                left join ${organisationunit} registrationou on te.organisationunitid=registrationou.organisationunitid \
                inner join ${organisationunit} ou on ev.organisationunitid=ou.organisationunitid \
                left join analytics_rs_dateperiodstructure dps on cast(${eventDateExpression} as date)=dps.dateperiod \
                left join analytics_rs_orgunitstructure ous on ev.organisationunitid=ous.organisationunitid \
                left join analytics_rs_organisationunitgroupsetstructure ougs on ev.organisationunitid=ougs.organisationunitid \
                left join ${organisationunit} enrollmentou on en.organisationunitid=enrollmentou.organisationunitid \
                inner join analytics_rs_categorystructure acs on ev.attributeoptioncomboid=acs.categoryoptioncomboid \
                ${attributeJoinClause}\
                ${extraJoinClause}\
                where pr.programid = ${programId} \
                and (ougs.startdate is null or dps.monthstartdate=ougs.startdate) \
                and dps.year >= ${firstYear} \
                and dps.year <= ${latestYear}${eventFilterClause}""",
            Map.ofEntries(
                Map.entry("eventSource", getEventSource(program, columns, eventFilter)),
                Map.entry("eventFilterClause", getEventFilterClause(eventFilter)),
                Map.entry("eventDateExpression", eventDateExpression),
                Map.entry("attributeJoinClause", attributeJoinClause),
                Map.entry("programId", String.valueOf(program.getId())),
                Map.entry("enDeletedClause", sqlBuilder.isFalse("en", "deleted")),
                Map.entry("teDeletedClause", sqlBuilder.isFalse("te", "deleted")),
                Map.entry("firstYear", String.valueOf(firstYear)),
                Map.entry("latestYear", String.valueOf(latestYear)),
                Map.entry("extraJoinClause", collectColumnJoinClauses(columns))));

    populateTableInternal(tableName, columns, fromClause);
  }

  /**
   * Returns the filter for the events to populate an analytics table with. The filter only refers
   * to the event table, and is valid in the source database as well as the analytics database.
   *
   * @param params the {@link AnalyticsTableUpdateParams}.
   * @param partitionClause the partition SQL clause.
   * @param programStageFilter the program stage filter.
   * @param dateExpression the expression for the date of the event.
   * @return a SQL condition.
   */
  private String getEventFilter(
      AnalyticsTableUpdateParams params,
      String partitionClause,
      String programStageFilter,
      String dateExpression) {
    return replace(
        """
        ev.lastupdated < '${startTime}' ${partitionClause}\
        and ${programStageFilter} \
        and (${dateExpression}) is not null \
        and ev.status in (${exportableEventStatuses}) \
        and ev.deleted = false""",
        Map.of(
            "startTime", toLongDate(params.getStartTime()),
            "partitionClause", partitionClause,
            "programStageFilter", programStageFilter,
            "dateExpression", dateExpression,
            "exportableEventStatuses", join(",", EXPORTABLE_EVENT_STATUSES)));
  }

  /**
   * Returns the clause which filters the events after the joins. The clause is empty if the source
   * query from {@link #getEventSource} filters them.
   *
   * @param eventFilter the event filter.
   * @return a SQL clause.
   */
  private String getEventFilterClause(String eventFilter) {
    return emptyIfTrue(" and " + eventFilter, sqlBuilder.supportsSourceDatabaseQuery());
  }

  /**
   * Returns the source which the events of the given program are read from. This is the event
   * table, or, for databases which can run a query in the source database, a query which filters
   * the events and reduces their JSON columns to the properties which analytics uses. The JSON of
   * an event is mostly metadata, and would otherwise be carried through every join.
   *
   * <p>The query must only select columns which the populate statement uses. The data values are
   * therefore left out if the program has no data elements.
   *
   * @param program the {@link Program}.
   * @param columns the list of {@link AnalyticsTableColumn} to populate.
   * @param eventFilter the event filter.
   * @return a table expression, without alias.
   */
  private String getEventSource(
      Program program, List<AnalyticsTableColumn> columns, String eventFilter) {
    String eventTable = program.isRegistration() ? "trackerevent" : "singleevent";

    if (!sqlBuilder.supportsSourceDatabaseQuery()) {
      return sqlBuilder.qualifyTable(eventTable);
    }

    List<String> sourceColumns = new ArrayList<>(EVENT_SOURCE_COLUMNS);

    if (program.isRegistration()) {
      sourceColumns.addAll(TRACKER_EVENT_SOURCE_COLUMNS);
    }

    sourceColumns.add(getReducedUserInfo("createdbyuserinfo"));
    sourceColumns.add(getReducedUserInfo("lastupdatedbyuserinfo"));

    if (columns.stream().anyMatch(c -> c.getSelectExpression().contains("eventdatavalues"))) {
      sourceColumns.add(REDUCED_EVENT_DATA_VALUES);
    }

    return sqlBuilder.sourceDatabaseQuery(
        replace(
            "select ${columns} from ${eventTable} ev where ${eventFilter}",
            Map.of(
                "columns", join(",", sourceColumns),
                "eventTable", eventTable,
                "eventFilter", eventFilter)));
  }

  /**
   * Returns an expression for a user info column with only the properties which analytics uses.
   *
   * @param column the name of the user info column.
   * @return a SQL expression, aliased to the column name.
   */
  private String getReducedUserInfo(String column) {
    return replace(
        """
        jsonb_strip_nulls(jsonb_build_object(\
        'username', ev.${column}->'username',\
        'firstName', ev.${column}->'firstName',\
        'surname', ev.${column}->'surname'))::text as ${column}""",
        Map.of("column", column));
  }

  /**
   * Returns a partition SQL clause.
   *
   * @param partition the {@link AnalyticsTablePartition}.
   * @param isTrackerProgram flag to distinguish between tracker and single program.
   * @return a partition SQL clause.
   */
  private String getPartitionClause(AnalyticsTablePartition partition, boolean isTrackerProgram) {
    String start = toLongDate(partition.getStartDate());
    String end = toLongDate(partition.getEndDate());
    String dateExpression = eventDateExpression;

    if (!isTrackerProgram) {
      dateExpression = "ev.occurreddate";
    }

    String latestFilter = format("and ev.lastupdated >= '{}' ", start);
    String partitionFilter =
        format("and ({}) >= '{}' and ({}) < '{}' ", dateExpression, start, dateExpression, end);

    return partition.isLatestPartition()
        ? latestFilter
        : emptyIfTrue(partitionFilter, sqlBuilder.supportsDeclarativePartitioning());
  }

  /**
   * Returns dimensional analytics table columns.
   *
   * @param program the program.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getColumns(Program program) {
    List<AnalyticsTableColumn> columns =
        EventAnalyticsColumn.getColumns(
            sqlBuilder, hasCentroidForOuColumns(), program.isRegistration());

    columns.addAll(getAttributeCategoryColumns(program));
    columns.addAll(getOrganisationUnitLevelColumns());
    columns.add(getOrganisationUnitNameHierarchyColumn());
    columns.addAll(getOrganisationUnitGroupSetColumns());
    columns.addAll(getAttributeCategoryOptionGroupSetColumns());
    columns.addAll(getPeriodTypeColumns("dps"));
    columns.addAll(getDataElementColumns(program));
    columns.addAll(getAttributeColumns(program));

    if (program.isRegistration()) {
      columns.add(EventAnalyticsColumn.TRACKED_ENTITY);
      if (sqlBuilder.supportsGeospatialData()) {
        columns.add(EventAnalyticsColumn.TRACKED_ENTITY_GEOMETRY);
      }
    }
    if (sqlBuilder.supportsDeclarativePartitioning()) {
      columns.add(getPartitionColumn());
    }

    return filterDimensionColumns(columns);
  }

  /**
   * Returns a partition column.
   *
   * @return an {@link AnalyticsTableColumn}.
   */
  private AnalyticsTableColumn getPartitionColumn() {
    return AnalyticsTableColumn.builder()
        .name("year")
        .dataType(INTEGER)
        .selectExpression("dps.year")
        .build();
  }

  /**
   * Returns columns for attribute categories of the given program.
   *
   * @param program the {@link Program}.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getAttributeCategoryColumns(Program program) {
    if (program.hasNonDefaultCategoryCombo()) {
      List<Category> categories = program.getCategoryCombo().getDataDimensionCategories();
      return categories.stream()
          .map(
              category ->
                  AnalyticsTableColumn.builder()
                      .name(category.getUid())
                      .dimensionType(AnalyticsDimensionType.DYNAMIC)
                      .dataType(CHARACTER_11)
                      .selectExpression("acs." + quote(category.getUid()))
                      .created(category.getCreated())
                      .build())
          .toList();
    }

    return List.of();
  }

  /**
   * Returns columns for data elements of the given program.
   *
   * @param program the {@link Program}.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getDataElementColumns(Program program) {
    List<AnalyticsTableColumn> columns = new ArrayList<>();
    Set<DataElement> dataElements =
        program.getAnalyticsDataElements().stream().filter(Objects::nonNull).collect(toSet());

    columns.addAll(
        dataElements.stream()
            .map(de -> getColumnForDataElement(de, false, program.getProgramType()))
            .flatMap(Collection::stream)
            .toList());

    columns.addAll(
        program.getAnalyticsDataElementsWithLegendSet().stream()
            .map(de -> getColumnForDataElement(de, true, program.getProgramType()))
            .flatMap(Collection::stream)
            .toList());
    return columns;
  }

  /**
   * Returns a column for the given data element. If the value type of the data element is {@link
   * ValueType#ORGANISATION_UNIT}, an extra column will be included.
   *
   * @param dataElement the {@link DataElement}.
   * @param withLegendSet indicates
   * @return
   */
  private List<AnalyticsTableColumn> getColumnForDataElement(
      DataElement dataElement, boolean withLegendSet, ProgramType programType) {
    List<AnalyticsTableColumn> columns = new ArrayList<>();

    DataType dataType = getColumnType(dataElement.getValueType(), isGeospatialSupport());
    String jsonExpression =
        sqlBuilder.jsonExtract("eventdatavalues", dataElement.getUid(), "value");
    String columnExpression =
        columnMapper.getColumnExpression(dataElement.getValueType(), jsonExpression);
    String dataFilterClause = getDataFilterClause(dataElement);
    String selectExpression = getSelectExpression(dataElement, columnExpression);
    Skip skipIndex = columnMapper.skipIndex(dataElement.getValueType(), dataElement.hasOptionSet());

    if (withLegendSet) {
      return getColumnFromDataElementWithLegendSet(
          dataElement, columnExpression, dataFilterClause, programType);
    }

    if (dataElement.getValueType().isOrganisationUnit()) {
      columns.addAll(columnMapper.getColumnsForOrgUnitDataElement(dataElement));
    }

    columns.add(
        AnalyticsTableColumn.builder()
            .name(dataElement.getUid())
            .dimensionType(AnalyticsDimensionType.DYNAMIC)
            .dataType(dataType)
            .selectExpression(selectExpression)
            .skipIndex(skipIndex)
            .build());

    return columns;
  }

  /**
   * Returns a select expression.
   *
   * @param dataElement the {@link DataElement}.
   * @param columnExpression the column expression.
   * @return a select expression.
   */
  private String getSelectExpression(DataElement dataElement, String columnExpression) {
    return String.format("%s as %s", columnExpression, quote(dataElement.getUid()));
  }

  /**
   * Returns columns for attributes of the given program.
   *
   * @param program the {@link Program}.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getAttributeColumns(Program program) {
    List<AnalyticsTableColumn> columns = new ArrayList<>();
    columns.addAll(
        program.getAnalyzableTrackedEntityAttributes().stream()
            .map(this::getColumnForAttribute)
            .flatMap(Collection::stream)
            .toList());
    columns.addAll(
        program.getAnalyzableTrackedEntityAttributesWithLegendSet().stream()
            .map(this::getColumnForAttributeWithLegendSet)
            .flatMap(Collection::stream)
            .toList());
    return columns;
  }

  /**
   * Returns a list of columns based on the given attribute with legend set.
   *
   * @param attribute the {@link TrackedEntityAttribute}.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getColumnForAttributeWithLegendSet(
      TrackedEntityAttribute attribute) {
    if (!sqlBuilder.supportsCorrelatedSubquery()) {
      return List.of();
    }

    String columnExpression = sqlBuilder.cast("av.value", NUMERIC);
    String numericClause = getNumericClause("value");

    String query =
        """
            \s(select l.uid \
              from   ${maplegend} l \
              inner join   ${trackedentityattributevalue} av \
                     on av.trackedentityattributeid=${attributeId} \
                    ${numericClause} \
                    and l.maplegendsetid=${legendSetId} \
                    and l.startvalue <= ${castExpr} \
                    and l.endvalue   > ${castExpr} \
              where av.trackedentityid = en.trackedentityid \
              limit  1) as ${column}""";

    return attribute.getLegendSets().stream()
        .map(
            ls -> {
              String column = attribute.getUid() + PartitionUtils.SEP + ls.getUid();
              String selectExpression =
                  replaceQualify(
                      sqlBuilder,
                      query,
                      Map.of(
                          "castExpr", columnExpression,
                          "legendSetId", String.valueOf(ls.getId()),
                          "column", column,
                          "attributeId", String.valueOf(attribute.getId()),
                          "numericClause", numericClause));

              return AnalyticsTableColumn.builder()
                  .name(column)
                  .dataType(CHARACTER_11)
                  .selectExpression(selectExpression)
                  .build();
            })
        .toList();
  }

  /**
   * Returns a list of columns.
   *
   * @param dataElement the {@link DataElement}.
   * @param selectExpression the select expression.
   * @param dataFilterClause the data filter clause.
   * @return a list of {@link AnalyticsTableColumn}.
   */
  private List<AnalyticsTableColumn> getColumnFromDataElementWithLegendSet(
      DataElement dataElement,
      String selectExpression,
      String dataFilterClause,
      ProgramType programType) {
    if (!sqlBuilder.supportsCorrelatedSubquery() || sqlBuilder.supportsSourceDatabaseQuery()) {
      return getLegendCaseColumns(dataElement, selectExpression);
    }

    String eventTable =
        sqlBuilder.qualifyTable(
            programType == WITHOUT_REGISTRATION ? "singleevent" : "trackerevent");

    String query =
        """
        (select l.uid from ${maplegend} l \
        inner join ${eventTable} on l.startvalue <= ${select} \
        and l.endvalue > ${select} \
        and l.maplegendsetid=${legendSetId} \
        ${dataClause} where eventid = ev.eventid) as ${column}""";

    return dataElement.getLegendSets().stream()
        .map(
            ls -> {
              String column = dataElement.getUid() + PartitionUtils.SEP + ls.getUid();
              String sql =
                  replaceQualify(
                      sqlBuilder,
                      query,
                      Map.of(
                          "select",
                          selectExpression,
                          "legendSetId",
                          String.valueOf(ls.getId()),
                          "dataClause",
                          dataFilterClause,
                          "column",
                          column,
                          "eventTable",
                          eventTable));

              return AnalyticsTableColumn.builder()
                  .name(column)
                  .dataType(CHARACTER_11)
                  .selectExpression(sql)
                  .build();
            })
        .toList();
  }

  /**
   * Builds legend-set companion columns using an inline {@code CASE} expression rather than the
   * correlated subquery the default path relies on. Used when the underlying engine does not
   * support correlated subqueries (e.g. ClickHouse), or reads the events from the source database,
   * so that the subquery would read all of them again (e.g. Doris). Legend ranges are static
   * metadata loaded with the {@link LegendSet}, so the lookup compiles to a per-row decision tree
   * that yields the same legend UID the correlated subquery would have returned.
   *
   * @param dataElement the {@link DataElement}.
   * @param valueExpression SQL fragment that evaluates to the data element's numeric value, with
   *     non-numeric inputs already coerced to {@code NULL} by the column-expression machinery.
   * @return one {@link AnalyticsTableColumn} per legend set on the data element.
   */
  private List<AnalyticsTableColumn> getLegendCaseColumns(
      DataElement dataElement, String valueExpression) {
    return dataElement.getLegendSets().stream()
        .map(
            ls -> {
              String column = dataElement.getUid() + PartitionUtils.SEP + ls.getUid();
              String sql = buildLegendCaseExpression(ls, valueExpression) + " as " + column;
              return AnalyticsTableColumn.builder()
                  .name(column)
                  .dataType(CHARACTER_11)
                  .selectExpression(sql)
                  .build();
            })
        .toList();
  }

  /**
   * Renders a {@code CASE WHEN start <= value AND value < end THEN 'legendUid' ... END} expression
   * for the given legend set. Mirrors the {@code l.startvalue <= v AND l.endvalue > v} predicate
   * used by the correlated-subquery path so semantics match across engines. A legend set without
   * legends gives {@code null}, since a {@code CASE} expression requires at least one condition. If
   * ranges overlap, the first legend in {@link #LEGEND_RANGE_ORDER} which contains the value wins.
   */
  private String buildLegendCaseExpression(LegendSet legendSet, String valueExpression) {
    if (legendSet.getLegends().isEmpty()) {
      return "null";
    }

    StringBuilder sb = new StringBuilder("(case ");
    for (Legend legend : legendSet.getLegends().stream().sorted(LEGEND_RANGE_ORDER).toList()) {
      sb.append("when ")
          .append(valueExpression)
          .append(" >= ")
          .append(legend.getStartValue())
          .append(" and ")
          .append(valueExpression)
          .append(" < ")
          .append(legend.getEndValue())
          .append(" then '")
          .append(legend.getUid())
          .append("' ");
    }
    sb.append("else null end)");
    return sb.toString();
  }

  /**
   * For numeric and date value types, returns a data filter clause for checking whether the value
   * is valid according to the value type. For other value types, returns the empty string.
   *
   * @param dataElement the {@link DataElement}.
   * @return a data filter clause.
   */
  private String getDataFilterClause(DataElement dataElement) {
    ValueType valueType = dataElement.getValueType();

    if (valueType.isNumeric() || valueType.isDate()) {
      String jsonExpression =
          sqlBuilder.jsonExtract("eventdatavalues", dataElement.getUid(), "value");
      String regex = valueType.isNumeric() ? NUMERIC_REGEXP : DATE_REGEXP;

      return " and " + sqlBuilder.regexpMatch(jsonExpression, regex);
    }

    return EMPTY;
  }

  /**
   * Returns a list of years for which data exist.
   *
   * @param params the {@link AnalyticsTableUpdateParams}.
   * @param program the {@link Program}.
   * @param firstYear the first year to include.
   * @param lastYear the last data year to include.
   * @return a list of years for which data exists.
   */
  private List<Integer> getDataYears(
      AnalyticsTableUpdateParams params, Program program, Integer firstYear, Integer lastYear) {
    Set<Integer> distinctYears = new HashSet<>();
    String fromDate = toMediumDate(params.getFromDate());
    String dateExpression = eventDateExpression;

    if (program.isWithoutRegistration()) {
      dateExpression = "ev.occurreddate";
    }

    String fromDateClause =
        params.getFromDate() != null
            ? replace(
                "and (${eventDateExpression}) >= '${fromDate}'",
                Map.of(
                    "eventDateExpression", dateExpression,
                    "fromDate", fromDate))
            : EMPTY;

    if (program.isRegistration()) {
      String sqlTrackerEvents =
          trackerEventsYearsQuery(params, program, firstYear, lastYear, fromDateClause);
      distinctYears.addAll(jdbcTemplate.queryForList(sqlTrackerEvents, Integer.class));
    } else {
      String sqlSingleEvents =
          singleEventsYearsQuery(params, program, firstYear, lastYear, fromDateClause);
      distinctYears.addAll(jdbcTemplate.queryForList(sqlSingleEvents, Integer.class));
    }

    return distinctYears.stream().toList();
  }

  /**
   * Generates a query statement to retrieve all years that have a single event registered within
   * the range of years informed.
   *
   * @param params the {@link AnalyticsTableUpdateParams}.
   * @param program {@link Program}.
   * @param firstYear the initial year of the range.
   * @param lastYear the end year of the range.
   * @param fromDateClause the respectice event date clause.
   * @return the SQL statement.
   */
  private String singleEventsYearsQuery(
      AnalyticsTableUpdateParams params,
      Program program,
      Integer firstYear,
      Integer lastYear,
      String fromDateClause) {
    String programStageId =
        String.valueOf(
            program.isSingleProgramStage()
                ? program.getProgramStages().stream().toList().get(0).getId()
                : EMPTY);
    return replaceQualify(
        sqlBuilder,
        """
                select temp.supportedyear from \
                (select distinct extract(year from ${eventDateExpression}) as supportedyear \
                from ${singleevent} ev \
                inner join ${programstage} ps on ev.programstageid=ps.programstageid \
                where ev.lastupdated <= '${startTime}' \
                and (${eventDateExpression}) is not null \
                and (${eventDateExpression}) > '1000-01-01' \
                and ev.programstageid = ${programStageId} \
                and ${evDeletedClause} \
                ${fromDateClause}) as temp \
                where temp.supportedyear >= ${firstYear} \
                and temp.supportedyear <= ${latestYear}""",
        Map.of(
            "eventDateExpression", "ev.occurreddate",
            "startTime", toLongDate(params.getStartTime()),
            "programStageId", programStageId,
            "fromDateClause", fromDateClause,
            "firstYear", String.valueOf(firstYear),
            "evDeletedClause", sqlBuilder.isFalse("ev", "deleted"),
            "latestYear", String.valueOf(lastYear)));
  }

  /**
   * Generates a query statement to retrieve all years that have a tracker event registered within
   * the range of years informed.
   *
   * @param params the {@link AnalyticsTableUpdateParams}.
   * @param program {@link Program}.
   * @param firstYear the initial year of the range.
   * @param lastYear the end year of the range.
   * @param fromDateClause the respectice event date clause.
   * @return the SQL statement.
   */
  private String trackerEventsYearsQuery(
      AnalyticsTableUpdateParams params,
      Program program,
      Integer firstYear,
      Integer lastYear,
      String fromDateClause) {
    return qualifyResourceTables(
        replaceQualify(
            sqlBuilder,
            """
                select temp.supportedyear from \
                (select distinct extract(year from ${eventDateExpression}) as supportedyear \
                from ${trackerevent} ev \
                inner join ${enrollment} en on ev.enrollmentid = en.enrollmentid \
                where ev.lastupdated <= '${startTime}' and en.programid = ${programId} \
                and ${programStageFilter} \
                and (${eventDateExpression}) is not null \
                and (${eventDateExpression}) > '1000-01-01' \
                and ${evDeletedClause} \
                ${fromDateClause}) as temp \
                where temp.supportedyear >= ${firstYear} \
                and temp.supportedyear <= ${latestYear}""",
            Map.of(
                "eventDateExpression", eventDateExpression,
                "evDeletedClause", sqlBuilder.isFalse("ev", "deleted"),
                "startTime", toLongDate(params.getStartTime()),
                "programId", String.valueOf(program.getId()),
                "programStageFilter", getProgramStageFilter(program),
                "fromDateClause", fromDateClause,
                "firstYear", String.valueOf(firstYear),
                "latestYear", String.valueOf(lastYear))));
  }

  /**
   * Returns a filter on the stage of a tracker event, for the stages of the given program. The
   * program of a tracker event is only reachable through a join. A database which reads the event
   * table through a federated connection (Doris) does not push a filter on a joined table to the
   * source database, so it reads every tracker event of every program for each program. It does
   * push a filter on a column of the event table itself. A program without stages has no events, so
   * the filter for it matches no row.
   *
   * @param program the {@link Program}.
   * @return a filter on {@code ev.programstageid}.
   */
  private String getProgramStageFilter(Program program) {
    if (program.getProgramStages().isEmpty()) {
      return "1 = 0";
    }

    String ids =
        program.getProgramStages().stream()
            .mapToLong(ProgramStage::getId)
            .sorted()
            .mapToObj(String::valueOf)
            .collect(joining(","));
    return "ev.programstageid in (" + ids + ")";
  }

  /**
   * Returns a numeric regexp match expression for the given value.
   *
   * @param value the value.
   * @return a numeric regexp match expression.
   */
  private String getNumericClause(String value) {
    return " and " + sqlBuilder.regexpMatch(value, "'" + NUMERIC_LENIENT_REGEXP + "'");
  }

  /**
   * Retrieve years for partition tables. Year will become a partition key. The default return value
   * is the list with the recent year.
   *
   * @param dataYears the list of years coming from inner join of event and enrollment tables.
   * @return list of partition key values.
   */
  private List<Integer> getYearsForPartitionTable(List<Integer> dataYears) {
    return ListUtils.mutableCopy(!dataYears.isEmpty() ? dataYears : List.of(Year.now().getValue()));
  }

  /**
   * Indicates whether the analytics event tables are created with a centroid value for each data
   * element or tracked entity attributes of type org unit or geometry.
   *
   * @return whether geospatial support is enabled.
   */
  private boolean hasCentroidForOuColumns() {
    return settingsProvider.getCurrentSettings().getOrgUnitCentroidsInEventsAnalytics();
  }
}
