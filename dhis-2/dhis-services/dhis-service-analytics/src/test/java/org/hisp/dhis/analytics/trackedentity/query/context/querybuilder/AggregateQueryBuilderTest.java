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
package org.hisp.dhis.analytics.trackedentity.query.context.querybuilder;

import static org.hisp.dhis.common.IdScheme.UID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.common.CommonRequestParams;
import org.hisp.dhis.analytics.common.ContextParams;
import org.hisp.dhis.analytics.common.params.AnalyticsSortingParams;
import org.hisp.dhis.analytics.common.params.CommonParsedParams;
import org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifier;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParamType;
import org.hisp.dhis.analytics.common.params.dimension.ElementWithOffset;
import org.hisp.dhis.analytics.common.query.Field;
import org.hisp.dhis.analytics.common.query.RootConditionRenderer;
import org.hisp.dhis.analytics.event.data.stage.DefaultStageDatePeriodBucketSqlRenderer;
import org.hisp.dhis.analytics.trackedentity.EventValue;
import org.hisp.dhis.analytics.trackedentity.TrackedEntityQueryParams;
import org.hisp.dhis.analytics.trackedentity.TrackedEntityRequestParams;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.RenderableSqlQuery;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.SqlParameterManager;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.QueryItem;
import org.hisp.dhis.common.SortDirection;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.db.model.Database;
import org.hisp.dhis.db.sql.AnalyticsSqlBuilder;
import org.hisp.dhis.db.sql.ClickHouseAnalyticsSqlBuilder;
import org.hisp.dhis.db.sql.DorisAnalyticsSqlBuilder;
import org.hisp.dhis.db.sql.PostgreSqlAnalyticsSqlBuilder;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.PeriodDimension;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.trackedentity.TrackedEntityType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

/** Tests the grouping of event scoped dimensions by {@link AggregateQueryBuilder}. */
class AggregateQueryBuilderTest {

  private static final String PROGRAM_UID = "IpHINAT79UW";

  private static final String PROGRAM_STAGE_UID = "A03MvHHogjR";

  private static final String TET_UID = "nEenWmSyUEp";

  private static final String DATA_ELEMENT_UID = "UXz7xuGCEhU";

  private AggregateQueryBuilder builder;

  private TrackedEntityType trackedEntityType;

  @BeforeEach
  void setUp() {
    builder = new AggregateQueryBuilder();
    trackedEntityType = new TrackedEntityType();
    trackedEntityType.setUid(TET_UID);
  }

  @Test
  void groupedKeysIncludeEventScopedOrgUnit() {
    DimensionIdentifier<DimensionParam> eventOu = eventScopedDimension(StaticDimension.OU);

    Set<String> groupedKeys = AggregateQueryBuilder.getGroupedDimensionKeys(contextParams(eventOu));

    assertTrue(
        groupedKeys.contains(eventOu.getKey()),
        "expected " + eventOu.getKey() + " to be grouped, got " + groupedKeys);
  }

  @Test
  void groupedKeysIncludeEventScopedStatus() {
    DimensionIdentifier<DimensionParam> eventStatus =
        eventScopedDimension(StaticDimension.EVENT_STATUS);

    Set<String> groupedKeys =
        AggregateQueryBuilder.getGroupedDimensionKeys(contextParams(eventStatus));

    assertTrue(groupedKeys.contains(eventStatus.getKey()));
  }

  /**
   * The select column is aliased to the header name, because the grid reads each row by header
   * name, while the group by repeats the bare expression, since an alias is not a valid group by
   * key.
   */
  @Test
  void eventScopedOrgUnitIsSelectedUnderItsHeaderNameAndGroupedByExpression() {
    DimensionIdentifier<DimensionParam> eventOu = eventScopedDimension(StaticDimension.OU);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(eventOu);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(eventOu),
            List.of());

    String expectedExpression = SqlQueryHelper.buildCollapsedEventSubquery(eventOu, "ou").render();

    assertEquals(
        List.of(
            expectedExpression + " as \"" + PROGRAM_STAGE_UID + ".ou\"", "count(1) as \"value\""),
        query.getSelectFields().stream().map(Field::render).toList());
    assertEquals(
        List.of(expectedExpression), query.getGroupByFields().stream().map(Field::render).toList());
  }

  /**
   * Every grouped field of one program stage reads the same event, so the status is read from the
   * event the collapse chooses for the whole scope. That event is never a scheduled one, which is
   * the same row {@code value=} aggregates over.
   */
  @Test
  void eventScopedStatusReadsTheSameEventAsEveryOtherFieldOfTheStage() {
    DimensionIdentifier<DimensionParam> eventStatus =
        eventScopedDimension(StaticDimension.EVENT_STATUS);
    DimensionIdentifier<DimensionParam> eventOu = eventScopedDimension(StaticDimension.OU);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(eventStatus);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(eventStatus),
            List.of());

    assertEquals(
        List.of(SqlQueryHelper.buildCollapsedEventSubquery(eventStatus, "status").render()),
        query.getGroupByFields().stream().map(Field::render).toList());

    // The two fields differ only in the selected column, never in the chosen row.
    String status = SqlQueryHelper.buildCollapsedEventSubquery(eventStatus, "status").render();
    String ou = SqlQueryHelper.buildCollapsedEventSubquery(eventOu, "ou").render();
    assertEquals(
        status.replace("ev.\"status\"", "ev.\"ou\""),
        ou,
        "the collapse must choose the same event for every field of the stage");
  }

  /**
   * A request addresses an event scoped dimension by its stage, while the parsed dimension also
   * carries the program the stage belongs to, so the two forms must be matched to each other.
   */
  @Test
  void groupedKeysMatchTheStageScopedRequestForm() {
    DimensionIdentifier<DimensionParam> eventOu = eventScopedDimension(StaticDimension.OU);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        ContextParams.<TrackedEntityRequestParams, TrackedEntityQueryParams>builder()
            .typedParsed(
                TrackedEntityQueryParams.builder()
                    .aggregate(true)
                    .trackedEntityType(trackedEntityType)
                    .build())
            .commonRaw(
                new CommonRequestParams()
                    .withDimension(Set.of(PROGRAM_STAGE_UID + ".ou:USER_ORGUNIT")))
            .commonParsed(
                CommonParsedParams.builder().dimensionIdentifiers(List.of(eventOu)).build())
            .build();

    assertEquals(Set.of(eventOu.getKey()), AggregateQueryBuilder.getGroupedDimensionKeys(ctx));
    assertEquals(
        Set.of(PROGRAM_STAGE_UID + ".ou"), AggregateQueryBuilder.getGroupedRequestKeys(ctx));
  }

  /**
   * A date dimension is grouped on the period the request asked for, not on the raw timestamp, so
   * {@code EVENT_DATE:THIS_YEAR} answers with a year.
   */
  @Test
  void eventScopedDateIsGroupedByItsPeriodBucket() {
    DimensionIdentifier<DimensionParam> eventDate =
        eventScopedDimension(StaticDimension.EVENT_DATE, "THIS_YEAR");
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(eventDate);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(eventDate),
            List.of());

    String dateExpression =
        SqlQueryHelper.buildCollapsedEventSubquery(eventDate, "occurreddate").render();
    String expected =
        new DefaultStageDatePeriodBucketSqlRenderer(new PostgreSqlAnalyticsSqlBuilder())
            .renderPeriodBucketExpression(dateExpression, "yearly");

    assertEquals(List.of(expected), query.getGroupByFields().stream().map(Field::render).toList());
    assertEquals(
        List.of(expected + " as \"" + PROGRAM_STAGE_UID + ".eventdate\"", "count(1) as \"value\""),
        query.getSelectFields().stream().map(Field::render).toList());
  }

  /**
   * A tracked entity date is grouped on the period the request asked for, like a program or stage
   * date, so {@code CREATED:2017} answers with one row for {@code 2017} rather than one row per
   * timestamp.
   */
  @ParameterizedTest
  @CsvSource({"CREATED,created,2017,yearly", "LASTUPDATED,lastupdated,201701,monthly"})
  void trackedEntityDateIsGroupedByItsPeriodBucket(
      StaticDimension staticDimension, String column, String period, String bucket) {
    DimensionIdentifier<DimensionParam> date = trackedEntityDimension(staticDimension, period);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx = contextParams(date);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()), List.of(), List.of(date), List.of());

    String expected =
        new DefaultStageDatePeriodBucketSqlRenderer(new PostgreSqlAnalyticsSqlBuilder())
            .renderPeriodBucketExpression("t_1.\"" + column + "\"", bucket);

    assertEquals(List.of(expected), query.getGroupByFields().stream().map(Field::render).toList());
    assertEquals(
        List.of(expected + " as \"" + column + "\"", "count(1) as \"value\""),
        query.getSelectFields().stream().map(Field::render).toList());
  }

  /**
   * A tracked entity date without a single period type, such as one without items or restricted to
   * a date range, is grouped on the date as it is, as a program or stage date is.
   */
  @ParameterizedTest
  @CsvSource(
      value = {"''", "2019-01-01_2019-12-31", "2017;201701"},
      emptyValue = "")
  void trackedEntityDateWithoutASinglePeriodTypeIsGroupedRaw(String items) {
    DimensionIdentifier<DimensionParam> date =
        trackedEntityDimension(
            StaticDimension.CREATED, items.isEmpty() ? new String[0] : items.split(";"));
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx = contextParams(date);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()), List.of(), List.of(date), List.of());

    assertEquals(
        List.of("t_1.\"created\""), query.getGroupByFields().stream().map(Field::render).toList());
  }

  /**
   * A grouped tracked entity date is restricted on the same column it is grouped on, here rather
   * than by {@link PeriodQueryBuilder}, so that one builder owns its restriction, select column and
   * ordering.
   */
  @Test
  void groupedTrackedEntityDateIsRestrictedByThisBuilder() {
    DimensionIdentifier<DimensionParam> date =
        trackedEntityDimension(StaticDimension.CREATED, "2017").withDefaultGroupId();
    QueryContext queryContext = QueryContext.of(contextParams(date), new SqlParameterManager());

    assertTrue(AggregateQueryBuilder.isGroupedInAggregate(queryContext, date));

    RenderableSqlQuery query =
        builder.buildSqlQuery(queryContext, List.of(), List.of(date), List.of());

    assertEquals(1, query.getGroupableConditions().size());
    String restriction = RootConditionRenderer.of(query.getGroupableConditions()).render();
    assertTrue(
        restriction.contains("t_1.\"created\""),
        "the restriction must read the tracked entity column, got " + restriction);
  }

  /**
   * A period label does not sort as a date: as text, {@code 2015W10} comes before {@code 2015W2}. A
   * sort on a bucketed tracked entity date therefore orders by the earliest date of each bucket,
   * which for buckets of one period type is the order of their start dates.
   */
  @ParameterizedTest
  @EnumSource(SortDirection.class)
  void sortingOnABucketedTrackedEntityDateOrdersByTheEarliestDateOfEachBucket(
      SortDirection direction) {
    DimensionIdentifier<DimensionParam> groupedDate =
        trackedEntityDimension(StaticDimension.CREATED, "2015W2", "2015W10");
    AnalyticsSortingParams sort =
        AnalyticsSortingParams.builder()
            .index(0)
            .orderBy(
                DimensionIdentifier.of(
                    ElementWithOffset.emptyElementWithOffset(),
                    ElementWithOffset.emptyElementWithOffset(),
                    DimensionParam.ofObject(
                        StaticDimension.CREATED.name(),
                        DimensionParamType.SORTING,
                        UID,
                        List.of())))
            .sortDirection(direction)
            .build();

    assertTrue(builder.getSortingFilters().stream().allMatch(f -> f.test(sort)));

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(contextParams(groupedDate), new SqlParameterManager()),
            List.of(),
            List.of(groupedDate),
            List.of(sort));

    assertTrue(
        query.getGroupByFields().get(0).render().contains("\"weekly\""),
        "the grouped date must be bucketed by week, got "
            + query.getGroupByFields().get(0).render());
    assertEquals(
        List.of(
            org.hisp.dhis.analytics.common.query.Order.of(() -> "min(t_1.\"created\")", direction)
                .render()),
        query.getOrderClauses().stream().map(clause -> clause.getRenderable().render()).toList());
  }

  /**
   * A repeated date dimension adds alternatives to one dimension, as its restrictions are joined
   * with OR. The period bucket is therefore decided by the items of every entry together, whatever
   * the order of the parameters: one shared period type buckets, mixed types group the raw date.
   */
  @ParameterizedTest
  @CsvSource(
      value = {"2017,2015,yearly", "2015,2017,yearly", "2017,201501,''", "201501,2017,''"},
      emptyValue = "")
  void repeatedTrackedEntityDateIsGroupedOnTheItemsOfEveryEntry(
      String first, String second, String bucket) {
    DimensionIdentifier<DimensionParam> firstDate =
        trackedEntityDimension(StaticDimension.CREATED, first);
    DimensionIdentifier<DimensionParam> secondDate =
        trackedEntityDimension(StaticDimension.CREATED, second);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(contextParams(firstDate, secondDate), new SqlParameterManager()),
            List.of(),
            List.of(firstDate, secondDate),
            List.of());

    String rawDate = "t_1.\"created\"";
    String expected =
        bucket.isEmpty()
            ? rawDate
            : new DefaultStageDatePeriodBucketSqlRenderer(new PostgreSqlAnalyticsSqlBuilder())
                .renderPeriodBucketExpression(rawDate, bucket);

    assertEquals(List.of(expected), query.getGroupByFields().stream().map(Field::render).toList());
  }

  /**
   * The periods a repeated date dimension is reported under in the metaData are those of every
   * entry, whatever the order of the parameters, and none when the entries mix period types.
   */
  @ParameterizedTest
  @CsvSource(
      value = {"2017,2015,2015;2017", "2015,2017,2015;2017", "2017,201501,''", "201501,2017,''"},
      emptyValue = "")
  void repeatedTrackedEntityDateListsThePeriodsOfEveryEntry(
      String first, String second, String periods) {
    DimensionIdentifier<DimensionParam> firstDate =
        trackedEntityDimension(StaticDimension.CREATED, first);
    DimensionIdentifier<DimensionParam> secondDate =
        trackedEntityDimension(StaticDimension.CREATED, second);

    Set<String> expected = periods.isEmpty() ? Set.of() : Set.of(periods.split(";"));

    assertEquals(
        expected,
        AggregateQueryBuilder.getGroupedPeriods(contextParams(firstDate, secondDate), firstDate)
            .stream()
            .map(PeriodDimension::getIsoDate)
            .collect(Collectors.toSet()));
  }

  private DimensionIdentifier<DimensionParam> trackedEntityDimension(
      StaticDimension staticDimension, String... items) {
    return DimensionIdentifier.of(
        ElementWithOffset.emptyElementWithOffset(),
        ElementWithOffset.emptyElementWithOffset(),
        DimensionParam.ofObject(
            staticDimension.name(), DimensionParamType.DIMENSIONS, UID, List.of(items)));
  }

  @ParameterizedTest
  @EnumSource(Database.class)
  void dateGroupingUsesPostgresRegardlessOfAnalyticsDatabase(Database database) {
    AnalyticsSqlBuilder analyticsSqlBuilder =
        switch (database) {
          case DORIS -> new DorisAnalyticsSqlBuilder("catalog", "driver.jar");
          case CLICKHOUSE -> new ClickHouseAnalyticsSqlBuilder("analytics");
          case POSTGRESQL -> new PostgreSqlAnalyticsSqlBuilder();
        };

    try (var springContext = new AnnotationConfigApplicationContext()) {
      springContext.registerBean(AnalyticsSqlBuilder.class, () -> analyticsSqlBuilder);
      springContext.register(
          DefaultStageDatePeriodBucketSqlRenderer.class, AggregateQueryBuilder.class);
      springContext.refresh();
      AggregateQueryBuilder aggregateBuilder = springContext.getBean(AggregateQueryBuilder.class);

      for (var dimension :
          List.of(
              eventScopedDimension(StaticDimension.EVENT_DATE, "2021"),
              eventScopedDimension(StaticDimension.SCHEDULED_DATE, "2021"),
              enrollmentScopedDimension(StaticDimension.ENROLLMENTDATE, "2021"),
              enrollmentScopedDimension(StaticDimension.INCIDENTDATE, "2021"))) {
        var query =
            aggregateBuilder.buildSqlQuery(
                QueryContext.of(contextParams(dimension), new SqlParameterManager()),
                List.of(),
                List.of(dimension),
                List.of());

        String groupBy = query.getGroupByFields().get(0).render();
        assertTrue(
            groupBy.startsWith(
                "(select \"yearly\" from analytics_rs_dateperiodstructure as dps_stage where "
                    + "dps_stage.\"dateperiod\" = cast("),
            groupBy);
        assertTrue(query.getSelectFields().get(0).render().startsWith(groupBy + " as "));
      }
    }
  }

  /** Without a resolvable period the date column is grouped as it is, matching the reference. */
  @Test
  void eventScopedDateWithoutPeriodItemsIsGroupedRaw() {
    DimensionIdentifier<DimensionParam> eventDate =
        eventScopedDimension(StaticDimension.EVENT_DATE);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(eventDate);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(eventDate),
            List.of());

    assertEquals(
        List.of(SqlQueryHelper.buildCollapsedEventSubquery(eventDate, "occurreddate").render()),
        query.getGroupByFields().stream().map(Field::render).toList());
  }

  /**
   * An enrollment scoped dimension is read from the enrollment chosen for each tracked entity by
   * the offset, the same enrollment the row level endpoint sorts and filters on.
   */
  @Test
  void enrollmentScopedOrgUnitIsGroupedByTheChosenEnrollment() {
    DimensionIdentifier<DimensionParam> enrollmentOu =
        enrollmentScopedDimension(StaticDimension.OU);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(enrollmentOu);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(enrollmentOu),
            List.of());

    String expected = SqlQueryHelper.buildOrderSubQuery(enrollmentOu, () -> "ou").render();

    assertEquals(List.of(expected), query.getGroupByFields().stream().map(Field::render).toList());
    assertEquals(
        List.of(expected + " as \"" + PROGRAM_UID + ".ou\"", "count(1) as \"value\""),
        query.getSelectFields().stream().map(Field::render).toList());
  }

  @Test
  void enrollmentScopedStatusIsGroupedOnTheEnrollmentStatusColumn() {
    DimensionIdentifier<DimensionParam> programStatus =
        enrollmentScopedDimension(StaticDimension.PROGRAM_STATUS);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(programStatus);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(programStatus),
            List.of());

    assertEquals(
        List.of(
            SqlQueryHelper.buildOrderSubQuery(programStatus, () -> "enrollmentstatus").render()),
        query.getGroupByFields().stream().map(Field::render).toList());
  }

  @Test
  void enrollmentScopedDateIsGroupedByItsPeriodBucket() {
    DimensionIdentifier<DimensionParam> enrollmentDate =
        enrollmentScopedDimension(StaticDimension.ENROLLMENTDATE, "THIS_YEAR");
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(enrollmentDate);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(enrollmentDate),
            List.of());

    String expected =
        new DefaultStageDatePeriodBucketSqlRenderer(new PostgreSqlAnalyticsSqlBuilder())
            .renderPeriodBucketExpression(
                SqlQueryHelper.buildOrderSubQuery(enrollmentDate, () -> "enrollmentdate").render(),
                "yearly");

    assertEquals(List.of(expected), query.getGroupByFields().stream().map(Field::render).toList());
  }

  /**
   * The end date has no column of that name on the enrollment table, so it is not groupable and
   * must be rejected rather than reaching the database.
   */
  @Test
  void enrollmentScopedEndDateIsNotGroupable() {
    DimensionIdentifier<DimensionParam> endDate =
        enrollmentScopedDimension(StaticDimension.ENDDATE, "THIS_YEAR");

    assertEquals(Set.of(), AggregateQueryBuilder.getGroupedDimensionKeys(contextParams(endDate)));
  }

  /** An event status has no column on the enrollment table, so a program scoped one is rejected. */
  @Test
  void enrollmentScopedEventStatusIsNotGroupable() {
    DimensionIdentifier<DimensionParam> eventStatus =
        enrollmentScopedDimension(StaticDimension.EVENT_STATUS, "ACTIVE");

    assertEquals(
        Set.of(), AggregateQueryBuilder.getGroupedDimensionKeys(contextParams(eventStatus)));
  }

  /**
   * A grouped dimension carrying items filters on the same row it groups on, so that the rows come
   * back restricted to what was asked for. Without this the restriction would run over a separately
   * chosen event and could answer with a group outside the requested items.
   */
  @Test
  void groupedEventScopedOrgUnitWithItemsIsRestrictedOnTheGroupedExpression() {
    DimensionIdentifier<DimensionParam> stageOu = stageScopedOuDimensionWithItems();
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(stageOu);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(stageOu),
            List.of());

    assertEquals(1, query.getGroupableConditions().size());
    String condition = query.getGroupableConditions().get(0).getRenderable().render();
    assertTrue(
        condition.contains("partition by trackedentity"),
        "expected the restriction to read the collapsed event row, got " + condition);
  }

  /** A grouped dimension without items adds no restriction. */
  @Test
  void groupedEventScopedOrgUnitWithoutItemsAddsNoRestriction() {
    DimensionIdentifier<DimensionParam> eventOu = eventScopedDimension(StaticDimension.OU);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(eventOu);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(eventOu),
            List.of());

    assertEquals(List.of(), query.getGroupableConditions());
  }

  /**
   * A stage data element is grouped on the value it holds in the single event chosen for each
   * tracked entity, read out of that event's data values.
   */
  @Test
  void stageDataElementIsGroupedByItsValueInTheChosenEvent() {
    DimensionIdentifier<DimensionParam> dataElement = stageDataElementDimension();
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(dataElement);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(dataElement),
            List.of());

    List<String> groupBy = query.getGroupByFields().stream().map(Field::render).toList();

    assertEquals(1, groupBy.size());
    assertTrue(
        groupBy.get(0).contains("partition by trackedentity"),
        "expected the collapsed event row, got " + groupBy.get(0));
    assertTrue(
        groupBy.get(0).contains("-> '" + DATA_ELEMENT_UID + "' ->> 'value'"),
        "expected the data element value extraction, got " + groupBy.get(0));
    assertEquals(
        List.of(
            groupBy.get(0) + " as \"" + PROGRAM_STAGE_UID + "." + DATA_ELEMENT_UID + "\"",
            "count(1) as \"value\""),
        query.getSelectFields().stream().map(Field::render).toList());
  }

  /**
   * The restriction of a grouped data element compares the very expression it is grouped on, so
   * that the query does not filter on one event and group on another.
   */
  @Test
  void groupedStageDataElementIsRestrictedOnTheGroupedExpression() {
    DimensionIdentifier<DimensionParam> dataElement = stageDataElementDimension("EQ:yes");
    QueryContext queryContext =
        QueryContext.of(contextParams(dataElement), new SqlParameterManager());

    RenderableSqlQuery query =
        builder.buildSqlQuery(queryContext, List.of(), List.of(dataElement), List.of());

    String groupedExpression = query.getGroupByFields().get(0).render();

    assertEquals(
        List.of(groupedExpression + " = :1"),
        query.getGroupableConditions().stream()
            .map(condition -> condition.getRenderable().render())
            .toList());
    assertEquals("yes", queryContext.getParametersPlaceHolder().get("1"));
  }

  private DimensionIdentifier<DimensionParam> stageDataElementDimension(String... items) {
    DataElement dataElement = new DataElement();
    dataElement.setUid(DATA_ELEMENT_UID);
    dataElement.setValueType(ValueType.TEXT);

    DimensionParam dimensionParam =
        DimensionParam.ofObject(
            new QueryItem(dataElement), DimensionParamType.DIMENSIONS, UID, List.of(items));

    Program program = new Program();
    program.setUid(PROGRAM_UID);
    program.setTrackedEntityType(trackedEntityType);

    ProgramStage programStage = new ProgramStage();
    programStage.setUid(PROGRAM_STAGE_UID);
    programStage.setProgram(program);

    return DimensionIdentifier.of(
        ElementWithOffset.of(program), ElementWithOffset.of(programStage), dimensionParam);
  }

  private DimensionIdentifier<DimensionParam> stageScopedOuDimensionWithItems() {
    OrganisationUnit orgUnit = new OrganisationUnit();
    orgUnit.setUid("ou1");

    DimensionParam dimensionParam =
        DimensionParam.ofObject(
            new BaseDimensionalObject("ou", DimensionType.ORGANISATION_UNIT, List.of(orgUnit)),
            DimensionParamType.DIMENSIONS,
            UID,
            List.of("ou1"));

    Program program = new Program();
    program.setUid(PROGRAM_UID);
    program.setTrackedEntityType(trackedEntityType);

    ProgramStage programStage = new ProgramStage();
    programStage.setUid(PROGRAM_STAGE_UID);
    programStage.setProgram(program);

    return DimensionIdentifier.of(
            ElementWithOffset.of(program), ElementWithOffset.of(programStage), dimensionParam)
        .withDefaultGroupId();
  }

  private DimensionIdentifier<DimensionParam> enrollmentScopedDimension(
      StaticDimension staticDimension, String... items) {
    DimensionParam dimensionParam =
        DimensionParam.ofObject(
            staticDimension.name(), DimensionParamType.DIMENSIONS, UID, List.of(items));

    Program program = new Program();
    program.setUid(PROGRAM_UID);
    program.setTrackedEntityType(trackedEntityType);

    return DimensionIdentifier.of(
        ElementWithOffset.of(program), ElementWithOffset.emptyElementWithOffset(), dimensionParam);
  }

  /**
   * A stage offset is part of how a request addresses a dimension, so the short form carrying one
   * has to match the resolved dimension, which carries the offset on both the program and the
   * stage.
   */
  @Test
  void groupedKeysMatchTheStageScopedRequestFormWithAnOffset() {
    DimensionIdentifier<DimensionParam> eventOu =
        eventScopedDimensionWithOffset(StaticDimension.OU, 1);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        rawContextParams(eventOu, PROGRAM_STAGE_UID + "[1].ou");

    assertEquals(Set.of(eventOu.getKey()), AggregateQueryBuilder.getGroupedDimensionKeys(ctx));
    assertEquals(
        Set.of(PROGRAM_STAGE_UID + "[1].ou"), AggregateQueryBuilder.getGroupedRequestKeys(ctx));
  }

  /** The fully qualified form carrying offsets keeps matching. */
  @Test
  void groupedKeysMatchTheFullyQualifiedRequestFormWithAnOffset() {
    DimensionIdentifier<DimensionParam> eventOu =
        eventScopedDimensionWithOffset(StaticDimension.OU, 1);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        rawContextParams(eventOu, PROGRAM_UID + "[1]." + PROGRAM_STAGE_UID + "[1].ou");

    assertEquals(Set.of(eventOu.getKey()), AggregateQueryBuilder.getGroupedDimensionKeys(ctx));
  }

  /** A request without an offset must not match a dimension parsed with one. */
  @Test
  void groupedKeysDoNotMatchAnOffsetlessRequestAgainstAnOffsetDimension() {
    DimensionIdentifier<DimensionParam> eventOu =
        eventScopedDimensionWithOffset(StaticDimension.OU, 1);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        rawContextParams(eventOu, PROGRAM_STAGE_UID + ".ou");

    assertEquals(Set.of(), AggregateQueryBuilder.getGroupedDimensionKeys(ctx));
  }

  /**
   * Sorting on a grouped scoped dimension must order by the expression the query groups on.
   * Ordering by anything else is invalid grouped SQL, because the other expressions reference the
   * tracked entity table columns that the grouping replaced.
   */
  @Test
  void sortingOnAGroupedScopedDimensionOrdersByTheGroupedExpression() {
    DimensionIdentifier<DimensionParam> eventOu = eventScopedDimension(StaticDimension.OU);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(eventOu);

    AnalyticsSortingParams sort =
        AnalyticsSortingParams.builder()
            .index(0)
            .orderBy(eventOu)
            .sortDirection(SortDirection.ASC)
            .build();

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(eventOu),
            List.of(sort));

    assertEquals(1, query.getOrderClauses().size());
    String rendered = query.getOrderClauses().get(0).getRenderable().render();
    String groupedExpression = query.getGroupByFields().get(0).render();
    assertTrue(
        rendered.contains(groupedExpression),
        "expected the order clause to reuse the grouped expression, got " + rendered);
  }

  /**
   * A sorting parameter carries no items, so it cannot say which period a date is bucketed into.
   * The order clause has to come from the grouped dimension: it orders by the earliest date of each
   * bucket, an aggregate that is valid grouped SQL, rather than by the raw date, which is not, or
   * by the period label, which does not sort as a date.
   */
  @Test
  void sortingOnAGroupedBucketedDateOrdersByTheEarliestDateOfEachBucket() {
    DimensionIdentifier<DimensionParam> groupedDate =
        eventScopedDimension(StaticDimension.EVENT_DATE, "202107", "202108");
    DimensionIdentifier<DimensionParam> sortDate =
        eventScopedSortingDimension(StaticDimension.EVENT_DATE);
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        contextParams(groupedDate);

    RenderableSqlQuery query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(groupedDate),
            List.of(
                AnalyticsSortingParams.builder()
                    .index(0)
                    .orderBy(sortDate)
                    .sortDirection(SortDirection.DESC)
                    .build()));

    assertEquals(1, query.getOrderClauses().size());
    String groupedExpression = query.getGroupByFields().get(0).render();
    assertTrue(
        groupedExpression.contains("dateperiodstructure"),
        "the grouped date must be bucketed, got " + groupedExpression);
    String order = query.getOrderClauses().get(0).getRenderable().render();
    assertTrue(
        order.startsWith("min(") && order.contains("\"occurreddate\""),
        "the order clause must take the earliest event date of each bucket, got " + order);
    assertFalse(
        order.contains("dateperiodstructure"),
        "the order clause must not sort by the period label, got " + order);
  }

  private DimensionIdentifier<DimensionParam> eventScopedSortingDimension(
      StaticDimension staticDimension) {
    DimensionParam dimensionParam =
        DimensionParam.ofObject(staticDimension.name(), DimensionParamType.SORTING, UID, List.of());

    Program program = new Program();
    program.setUid(PROGRAM_UID);
    program.setTrackedEntityType(trackedEntityType);

    ProgramStage programStage = new ProgramStage();
    programStage.setUid(PROGRAM_STAGE_UID);
    programStage.setProgram(program);

    return DimensionIdentifier.of(
        ElementWithOffset.of(program), ElementWithOffset.of(programStage), dimensionParam);
  }

  /**
   * A tracked entity dimension's restriction stays with the builder that owns it. This builder only
   * takes over the restriction of a scoped dimension or a tracked entity date, whose expression it
   * alone can produce, so claiming any other tracked entity dimension would drop its restriction
   * entirely and answer over every item instead of the requested ones.
   */
  @Test
  void trackedEntityDimensionsAreNotClaimedFromTheirOwnBuilder() {
    DimensionIdentifier<DimensionParam> registrationOu = trackedEntityOuDimensionWithItems();
    ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> ctx =
        rawContextParams(registrationOu, "ou");
    QueryContext queryContext = QueryContext.of(ctx, new SqlParameterManager());

    assertTrue(
        AggregateQueryBuilder.getGroupedDimensionKeys(ctx).contains(registrationOu.getKey()),
        "the registration org unit is grouped");
    assertFalse(
        AggregateQueryBuilder.isGroupedInAggregate(queryContext, registrationOu),
        "a tracked entity dimension must keep its own builder's restriction");

    RenderableSqlQuery query =
        builder.buildSqlQuery(queryContext, List.of(), List.of(registrationOu), List.of());

    assertEquals(
        List.of(),
        query.getGroupableConditions(),
        "this builder must not contribute a restriction for a tracked entity dimension");
  }

  private DimensionIdentifier<DimensionParam> trackedEntityOuDimensionWithItems() {
    OrganisationUnit orgUnit = new OrganisationUnit();
    orgUnit.setUid("a04CZxe0PSe");

    return DimensionIdentifier.of(
            ElementWithOffset.emptyElementWithOffset(),
            ElementWithOffset.emptyElementWithOffset(),
            DimensionParam.ofObject(
                new BaseDimensionalObject("ou", DimensionType.ORGANISATION_UNIT, List.of(orgUnit)),
                DimensionParamType.DIMENSIONS,
                UID,
                List.of("a04CZxe0PSe")))
        .withDefaultGroupId();
  }

  /** The builder claims a sort on a groupable scoped dimension so it can own the order clause. */
  @Test
  void sortingFilterClaimsGroupableScopedDimensions() {
    AnalyticsSortingParams scoped =
        AnalyticsSortingParams.builder()
            .index(0)
            .orderBy(eventScopedDimension(StaticDimension.OU))
            .sortDirection(SortDirection.ASC)
            .build();

    assertTrue(builder.getSortingFilters().stream().allMatch(f -> f.test(scoped)));
  }

  @Test
  void filterOnGroupedDateDoesNotAddAGroupOrChangeItsBucket() {
    DimensionIdentifier<DimensionParam> date =
        eventScopedDimension(StaticDimension.EVENT_DATE, "2021").withDefaultGroupId();
    DimensionIdentifier<DimensionParam> filter =
        DimensionIdentifier.of(
                date.getProgram(),
                date.getProgramStage(),
                DimensionParam.ofObject(
                    "EVENT_DATE", DimensionParamType.FILTERS, UID, List.of("GE:2021-07-01")))
            .withDefaultGroupId();
    var ctx =
        contextParams(date).toBuilder()
            .commonParsed(
                CommonParsedParams.builder().dimensionIdentifiers(List.of(filter, date)).build())
            .build();
    var query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(filter, date),
            List.of());

    assertEquals(1, query.getGroupByFields().size());
    assertEquals(2, query.getSelectFields().size());
    assertTrue(query.getGroupByFields().get(0).render().contains("\"yearly\""));
    assertEquals(2, query.getGroupableConditions().size());
    assertFalse(
        RootConditionRenderer.of(query.getGroupableConditions()).render().contains(" or "),
        "dimension and filter restrictions must intersect");
  }

  @Test
  void groupedStageAndValueReadTheSameJoinedEventEvenWhenItsValueIsMissing() {
    var dimension = eventScopedDimension(StaticDimension.OU);
    DataElement dataElement = new DataElement();
    dataElement.setUid(DATA_ELEMENT_UID);
    dataElement.setValueType(ValueType.NUMBER);
    var ctx = contextParams(dimension);
    ctx =
        ctx.toBuilder()
            .typedParsed(
                ctx.getTypedParsed().toBuilder()
                    .eventValue(
                        new EventValue(dimension.getProgramStage().getElement(), dataElement, 0))
                    .aggregationType(AggregationType.AVERAGE)
                    .build())
            .build();
    var query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(dimension),
            List.of());

    assertEquals(1, query.getLeftJoins().size());
    assertFalse(query.getLeftJoins().get(0).render().contains("jsonb_exists"));
    assertEquals("ev.\"ou\"", query.getGroupByFields().get(0).render());
    assertTrue(query.getSelectFields().get(1).render().contains("ev.\"eventdatavalues\""));
  }

  /**
   * A snapshot cannot choose which tied event wins. Instead, verify that all coordinates, the
   * restriction, the sort and the value reference one joined selection, with no independent
   * subquery that could choose a different tied row.
   */
  @Test
  void matchingGroupedFieldsRestrictionsAndSortingShareOneEventSelection() {
    var ou = eventScopedDimension(StaticDimension.OU);
    var status = eventScopedDimension(StaticDimension.EVENT_STATUS, "ACTIVE");
    var date = eventScopedDimension(StaticDimension.EVENT_DATE);
    DataElement dataElement = new DataElement();
    dataElement.setUid(DATA_ELEMENT_UID);
    dataElement.setValueType(ValueType.NUMBER);
    var valueDimension =
        DimensionIdentifier.of(
            ou.getProgram(),
            ou.getProgramStage(),
            DimensionParam.ofObject(
                new QueryItem(dataElement), DimensionParamType.DIMENSIONS, UID, List.of()));
    var dimensions = List.of(ou, status, date, valueDimension);
    var ctx = contextParams(ou);
    ctx =
        ctx.toBuilder()
            .typedParsed(
                ctx.getTypedParsed().toBuilder()
                    .eventValue(new EventValue(ou.getProgramStage().getElement(), dataElement, 0))
                    .aggregationType(AggregationType.AVERAGE)
                    .build())
            .commonRaw(
                new CommonRequestParams()
                    .withDimension(
                        Set.of(
                            ou.getKey(), status.getKey(), date.getKey(), valueDimension.getKey())))
            .commonParsed(CommonParsedParams.builder().dimensionIdentifiers(dimensions).build())
            .build();
    var sort =
        AnalyticsSortingParams.builder()
            .index(0)
            .orderBy(status)
            .sortDirection(SortDirection.ASC)
            .build();

    var query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()), List.of(), dimensions, List.of(sort));

    assertEquals(1, query.getLeftJoins().size());
    var groups = query.getGroupByFields().stream().map(Field::render).toList();
    assertEquals(4, groups.size());
    assertEquals(
        List.of("ev.\"ou\"", "ev.\"status\"", "ev.\"occurreddate\""), groups.subList(0, 3));
    assertTrue(groups.get(3).contains("ev.\"eventdatavalues\""));
    assertTrue(groups.stream().noneMatch(expression -> expression.contains("select")));
    assertEquals(5, query.getSelectFields().size());
    assertTrue(query.getSelectFields().get(4).render().contains("ev.\"eventdatavalues\""));
    assertEquals(
        "ev.\"status\" in (:1)", RootConditionRenderer.of(query.getGroupableConditions()).render());
    assertEquals(1, query.getOrderClauses().size());
    assertTrue(query.getOrderClauses().get(0).getRenderable().render().contains("ev.\"status\""));
    assertFalse(query.getOrderClauses().get(0).getRenderable().render().contains("select"));
  }

  @ParameterizedTest
  @CsvSource({"0,0,true", "-1,-1,true", "1,1,true", "0,-1,false", "1,0,false"})
  void eventValueSharingRespectsEffectiveOffset(
      int groupedOffset, int valueOffset, boolean shared) {
    var dimension = eventScopedDimensionWithOffset(StaticDimension.OU, groupedOffset);
    DataElement dataElement = new DataElement();
    dataElement.setUid(DATA_ELEMENT_UID);
    dataElement.setValueType(ValueType.NUMBER);
    var ctx = contextParams(dimension);
    ctx =
        ctx.toBuilder()
            .typedParsed(
                ctx.getTypedParsed().toBuilder()
                    .eventValue(
                        new EventValue(
                            dimension.getProgramStage().getElement(), dataElement, valueOffset))
                    .aggregationType(AggregationType.COUNT)
                    .build())
            .build();
    var query =
        builder.buildSqlQuery(
            QueryContext.of(ctx, new SqlParameterManager()),
            List.of(),
            List.of(dimension),
            List.of());
    assertEquals(!shared, query.getLeftJoins().get(0).render().contains("jsonb_exists"));
    assertEquals(shared, query.getGroupByFields().get(0).render().equals("ev.\"ou\""));
  }

  private ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> rawContextParams(
      DimensionIdentifier<DimensionParam> dimension, String rawDimension) {
    return ContextParams.<TrackedEntityRequestParams, TrackedEntityQueryParams>builder()
        .typedParsed(
            TrackedEntityQueryParams.builder()
                .aggregate(true)
                .trackedEntityType(trackedEntityType)
                .build())
        .commonRaw(new CommonRequestParams().withDimension(Set.of(rawDimension)))
        .commonParsed(CommonParsedParams.builder().dimensionIdentifiers(List.of(dimension)).build())
        .build();
  }

  private DimensionIdentifier<DimensionParam> eventScopedDimensionWithOffset(
      StaticDimension staticDimension, int offset) {
    DimensionParam dimensionParam =
        DimensionParam.ofObject(
            staticDimension.name(), DimensionParamType.DIMENSIONS, UID, List.of());

    Program program = new Program();
    program.setUid(PROGRAM_UID);
    program.setTrackedEntityType(trackedEntityType);

    ProgramStage programStage = new ProgramStage();
    programStage.setUid(PROGRAM_STAGE_UID);
    programStage.setProgram(program);

    // The parser applies a stage offset to both the program and the stage.
    return DimensionIdentifier.of(
        ElementWithOffset.of(program, offset),
        ElementWithOffset.of(programStage, offset),
        dimensionParam);
  }

  @SafeVarargs
  private ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> contextParams(
      DimensionIdentifier<DimensionParam>... dimensions) {
    return ContextParams.<TrackedEntityRequestParams, TrackedEntityQueryParams>builder()
        .typedParsed(
            TrackedEntityQueryParams.builder()
                .aggregate(true)
                .trackedEntityType(trackedEntityType)
                .build())
        .commonRaw(
            new CommonRequestParams()
                .withDimension(
                    Stream.of(dimensions)
                        .map(DimensionIdentifier::getKey)
                        .collect(Collectors.toSet())))
        .commonParsed(
            CommonParsedParams.builder().dimensionIdentifiers(List.of(dimensions)).build())
        .build();
  }

  private DimensionIdentifier<DimensionParam> eventScopedDimension(
      StaticDimension staticDimension, String... items) {
    DimensionParam dimensionParam =
        DimensionParam.ofObject(
            staticDimension.name(), DimensionParamType.DIMENSIONS, UID, List.of(items));

    Program program = new Program();
    program.setUid(PROGRAM_UID);
    program.setTrackedEntityType(trackedEntityType);

    ProgramStage programStage = new ProgramStage();
    programStage.setUid(PROGRAM_STAGE_UID);
    programStage.setProgram(program);

    // A request without an explicit offset parses to no offset, not to offset zero.
    return DimensionIdentifier.of(
        ElementWithOffset.of(program), ElementWithOffset.of(programStage), dimensionParam);
  }
}
