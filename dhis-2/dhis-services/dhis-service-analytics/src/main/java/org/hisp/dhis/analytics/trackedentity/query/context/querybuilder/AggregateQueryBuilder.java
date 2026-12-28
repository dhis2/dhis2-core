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

import static java.util.stream.Collectors.toSet;
import static java.util.stream.Collectors.toUnmodifiableSet;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifierHelper.getEventLevelName;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifierHelper.getEventLevelRequestKey;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifierHelper.isDataElement;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifierHelper.isOrgUnitObject;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.CREATED;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.ENROLLMENTDATE;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.ENROLLMENT_STATUS;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.EVENT_DATE;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.EVENT_STATUS;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.INCIDENTDATE;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.LASTUPDATED;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.OCCURREDDATE;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.OU;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.OUNAME;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.PROGRAM_STATUS;
import static org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension.SCHEDULED_DATE;
import static org.hisp.dhis.analytics.trackedentity.query.context.QueryContextConstants.TRACKED_ENTITY_ALIAS;
import static org.hisp.dhis.common.DimensionConstants.DIMENSION_IDENTIFIER_SEP;
import static org.hisp.dhis.common.DimensionalObjectUtils.getDimensionFromParam;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import lombok.Getter;
import org.hisp.dhis.analytics.common.ContextParams;
import org.hisp.dhis.analytics.common.ValueTypeMapping;
import org.hisp.dhis.analytics.common.params.AnalyticsSortingParams;
import org.hisp.dhis.analytics.common.params.dimension.DimensionAliases;
import org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifier;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam;
import org.hisp.dhis.analytics.common.params.dimension.DimensionParam.StaticDimension;
import org.hisp.dhis.analytics.common.query.Field;
import org.hisp.dhis.analytics.common.query.GroupableCondition;
import org.hisp.dhis.analytics.common.query.IndexedOrder;
import org.hisp.dhis.analytics.common.query.Renderable;
import org.hisp.dhis.analytics.event.data.stage.DefaultStageDatePeriodBucketSqlRenderer;
import org.hisp.dhis.analytics.event.data.stage.StageDatePeriodBucketSqlRenderer;
import org.hisp.dhis.analytics.trackedentity.EventValue;
import org.hisp.dhis.analytics.trackedentity.TrackedEntityQueryParams;
import org.hisp.dhis.analytics.trackedentity.TrackedEntityRequestParams;
import org.hisp.dhis.analytics.trackedentity.query.DataElementCondition;
import org.hisp.dhis.analytics.trackedentity.query.EventOrgUnitCondition;
import org.hisp.dhis.analytics.trackedentity.query.OrganisationUnitCondition;
import org.hisp.dhis.analytics.trackedentity.query.PeriodStaticDimensionCondition;
import org.hisp.dhis.analytics.trackedentity.query.RenderableDataValue;
import org.hisp.dhis.analytics.trackedentity.query.ScopedColumnResolver;
import org.hisp.dhis.analytics.trackedentity.query.StatusCondition;
import org.hisp.dhis.analytics.trackedentity.query.context.TrackedEntityStaticField;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.QueryContext;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.RenderableSqlQuery;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.SqlQueryBuilder;
import org.hisp.dhis.analytics.trackedentity.query.context.sql.SqlQueryBuilders;
import org.hisp.dhis.db.sql.PostgreSqlAnalyticsSqlBuilder;
import org.hisp.dhis.period.PeriodDimension;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

/**
 * Builds the SELECT and GROUP BY of a tracked entity aggregate (grouped) query. Owns the SELECT in
 * aggregate mode: the requested dimensions become both select columns and group-by keys, plus a
 * trailing aggregate value column.
 */
@Service
@Order(0)
public class AggregateQueryBuilder implements SqlQueryBuilder {

  /**
   * Renders the period bucket a grouped date is reduced to. Only {@link
   * StageDatePeriodBucketSqlRenderer#renderPeriodBucketExpression} is used, which is a pure
   * function over a date expression. TE analytics executes on PostgreSQL, so this renderer must use
   * PostgreSQL even when the shared analytics renderer uses Doris or ClickHouse. The period items
   * are read off the dimension by {@link PeriodBucketColumn}.
   */
  private final StageDatePeriodBucketSqlRenderer periodBucketRenderer =
      new DefaultStageDatePeriodBucketSqlRenderer(new PostgreSqlAnalyticsSqlBuilder());

  /**
   * Alias of the collapsed program-stage event table joined when aggregating over an event value.
   */
  private static final String EVENT_VALUE_ALIAS = "ev";

  /** The static columns the tracked entity table carries, by the header name of the dimension. */
  private static final Set<String> TRACKED_ENTITY_COLUMNS =
      Arrays.stream(TrackedEntityStaticField.values())
          .map(TrackedEntityStaticField::getAlias)
          .collect(toUnmodifiableSet());

  /**
   * The event table column behind each event scoped dimension that can be grouped on, and whether
   * it holds a date grouped by period bucket. An org unit reaches this map only as a static
   * dimension; once its items have been resolved it arrives as a dimensional object and is
   * recognised by {@link
   * org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifierHelper#isOrgUnitObject}.
   */
  private static final Map<StaticDimension, GroupableColumn> GROUPABLE_EVENT_COLUMNS =
      Map.of(
          OU, new GroupableColumn("ou", false),
          EVENT_DATE, new GroupableColumn("occurreddate", true),
          SCHEDULED_DATE, new GroupableColumn("scheduleddate", true),
          EVENT_STATUS, new GroupableColumn("status", false));

  /**
   * The enrollment table column behind each enrollment scoped dimension that can be grouped on. The
   * set is explicit rather than taken from {@link StaticDimension#getColumnName()}, because not
   * every static dimension names a column the enrollment table has: an end date is {@code
   * completeddate} there, and an event status has no enrollment column at all. Both are left out,
   * so they are rejected instead of reaching the database.
   */
  private static final Map<StaticDimension, GroupableColumn> GROUPABLE_ENROLLMENT_COLUMNS =
      Map.of(
          OU, new GroupableColumn("ou", false),
          OUNAME, new GroupableColumn("ouname", false),
          ENROLLMENTDATE, new GroupableColumn("enrollmentdate", true),
          INCIDENTDATE, new GroupableColumn("occurreddate", true),
          OCCURREDDATE, new GroupableColumn("occurreddate", true),
          ENROLLMENT_STATUS, new GroupableColumn("enrollmentstatus", false),
          PROGRAM_STATUS, new GroupableColumn("enrollmentstatus", false));

  /**
   * The tracked entity table column behind each tracked entity date. A date is grouped by period
   * bucket, so it is owned here like a scoped date; every other tracked entity dimension is grouped
   * on its column as it is and keeps its restriction with the builder that owns it.
   */
  private static final Map<StaticDimension, GroupableColumn> GROUPABLE_TRACKED_ENTITY_DATE_COLUMNS =
      Map.of(
          CREATED, new GroupableColumn("created", true),
          LASTUPDATED, new GroupableColumn("lastupdated", true));

  /**
   * Stands for a stage data element, whose value is read out of the event's data values rather than
   * from a column of its own.
   */
  private static final String DATA_VALUES_COLUMN = "eventdatavalues";

  /**
   * The table column a groupable scoped dimension or tracked entity date reads, and whether it
   * holds a date grouped by period bucket rather than as a raw timestamp.
   */
  private record GroupableColumn(String column, boolean dateBucketed) {}

  /**
   * A sort on a scoped dimension or a tracked entity date is claimed here so that the order clause
   * is built from the expression the query groups on, see {@link #addGroupedDimension}. Whether the
   * dimension really is grouped can only be decided with the query context, so it is checked again
   * in {@link #buildSqlQuery}.
   */
  @Getter
  private final List<Predicate<AnalyticsSortingParams>> sortingFilters =
      List.of(sortingParams -> groupableColumn(sortingParams.getOrderBy()).isPresent());

  @Getter
  private final List<Predicate<DimensionIdentifier<DimensionParam>>> dimensionFilters =
      List.of(
          dimension ->
              OrgUnitQueryBuilder.isOu(dimension)
                  || TrackedEntityQueryBuilder.isTrackedEntity(dimension)
                  || groupableColumn(dimension).isPresent());

  @Override
  public RenderableSqlQuery buildSqlQuery(
      QueryContext queryContext,
      List<DimensionIdentifier<DimensionParam>> acceptedHeaders,
      List<DimensionIdentifier<DimensionParam>> acceptedDimensions,
      List<AnalyticsSortingParams> acceptedSortingParams) {
    if (!queryContext.isAggregate()) {
      return RenderableSqlQuery.builder().build();
    }

    RenderableSqlQuery.RenderableSqlQueryBuilder builder = RenderableSqlQuery.builder();

    List<DimensionIdentifier<DimensionParam>> groupedDimensions =
        getGroupedDimensions(queryContext.getContextParams());
    EventValue eventValue = queryContext.getContextParams().getTypedParsed().getEventValue();
    EventValue sharedValue =
        groupedDimensions.stream().anyMatch(dimension -> matchesEventValue(dimension, eventValue))
            ? eventValue
            : null;

    if (eventValue != null) {
      builder.leftJoin(
          sharedValue == null
              ? SqlQueryHelper.buildEventValueLeftJoin(
                  eventValue, queryContext.getTetTableSuffix(), EVENT_VALUE_ALIAS)
              : SqlQueryHelper.buildGroupedEventValueLeftJoin(
                  eventValue, queryContext.getTetTableSuffix(), EVENT_VALUE_ALIAS));
    }

    // Only dimension entries define the grouping and its period granularity. Filters may have
    // the same key, but must not replace that expression or contribute a second column.
    Map<String, Renderable> orderExpressions = new LinkedHashMap<>();
    groupedDimensions.forEach(
        dimension ->
            orderExpressions.put(
                dimension.getKey(),
                addGroupedDimension(
                    builder, dimension, queryContext.getContextParams(), sharedValue)));

    // Keep restrictions separate from projection. A filter on a grouped dimension reads the
    // same selected row, but its conditions must intersect the dimension's own restrictions.
    acceptedDimensions.stream()
        .filter(dimension -> orderExpressions.containsKey(dimension.getKey()))
        .filter(dimension -> groupableColumn(dimension).isPresent())
        .filter(SqlQueryBuilders::hasRestrictions)
        .forEach(
            dimension ->
                builder.groupableCondition(
                    GroupableCondition.of(
                        dimension.getDimension().getType() + ":" + dimension.getGroupId(),
                        groupedRestriction(
                            queryContext,
                            dimension,
                            groupableColumn(dimension).orElseThrow(),
                            sharedValue))));

    acceptedSortingParams.stream()
        .filter(sortingParam -> orderExpressions.containsKey(sortingParam.getOrderBy().getKey()))
        .forEach(
            sortingParam ->
                builder.orderClause(
                    IndexedOrder.of(
                        sortingParam.getIndex(),
                        org.hisp.dhis.analytics.common.query.Order.of(
                            orderExpressions.get(sortingParam.getOrderBy().getKey()),
                            sortingParam.getSortDirection()))));

    // The aggregate value column is the last select column and is not grouped.
    builder.selectField(
        Field.ofUnquoted("", () -> valueExpression(queryContext.getContextParams()), "value"));

    return builder.build();
  }

  /**
   * Contributes a dimension as both a select column and a group by key. A dimension {@link
   * #groupableColumn} names no column for is a tracked entity attribute or static field other than
   * a date: a column on the main table, so one alias free field serves both clauses. Any other
   * dimension is an expression, a subquery for a program or stage scoped dimension and possibly a
   * period bucket for a date, so it needs two fields: the select column is aliased to the header
   * name, because the grid reads each row by header name, while the group by repeats the bare
   * expression, since an alias is not a valid group by key.
   *
   * <p>A date the request asked for by period is grouped on its period bucket: the column of the
   * single event or enrollment chosen for each tracked entity, or of the tracked entity itself,
   * reduced to the period it falls in. A date without a resolvable period is grouped as it is,
   * which is how the enrollment aggregate endpoint answers the same request.
   *
   * @return the expression a sort on the dimension orders by. That is the grouped expression,
   *     except for a period bucket: a period label does not sort as a date, {@code 2015W10} comes
   *     before {@code 2015W2} as text, so a bucket is ordered by the earliest date it holds.
   *     Buckets of one period type do not overlap, so this is the order of their start dates.
   */
  private Renderable addGroupedDimension(
      RenderableSqlQuery.RenderableSqlQueryBuilder builder,
      DimensionIdentifier<DimensionParam> dimension,
      ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> contextParams,
      EventValue sharedValue) {
    Optional<GroupableColumn> column = groupableColumn(dimension);

    if (column.isEmpty()) {
      Field field = Field.ofDimensionIdentifier(dimension);
      builder.selectField(field);
      builder.groupByField(field);
      return field;
    }

    Renderable expression = columnExpression(dimension, column.get().column(), sharedValue);
    Optional<String> bucket =
        column.get().dateBucketed()
            ? PeriodBucketColumn.of(entriesOf(contextParams, dimension))
            : Optional.empty();
    Renderable groupedExpression =
        bucket
            .<Renderable>map(
                periodBucket ->
                    () ->
                        periodBucketRenderer.renderPeriodBucketExpression(
                            expression.render(), periodBucket))
            .orElse(expression);

    builder.selectField(Field.ofUnquoted(groupedExpression, groupedDimensionName(dimension)));
    builder.groupByField(Field.ofUnquoted(groupedExpression, ""));

    return bucket.isPresent() ? () -> "min(" + expression.render() + ")" : groupedExpression;
  }

  /**
   * Returns the restriction of a grouped dimension this builder owns, read from the same column the
   * dimension is grouped on. The builders that own the restriction of a dimension the query does
   * not group by step aside for one it does, see {@link #isGroupedInAggregate}, so that a request
   * does not filter on one event and group on another.
   *
   * <p>A date is restricted on the date itself rather than on its period bucket, so an explicit
   * period and a date range restrict the same way.
   */
  private Renderable groupedRestriction(
      QueryContext queryContext,
      DimensionIdentifier<DimensionParam> dimension,
      GroupableColumn column,
      EventValue sharedValue) {
    ScopedColumnResolver columnResolver =
        name -> columnExpression(dimension, name, sharedValue).render();

    if (isOrgUnitUid(dimension)) {
      return dimension.isEventDimension()
          ? EventOrgUnitCondition.of(dimension, queryContext, columnResolver)
          : OrganisationUnitCondition.of(dimension, queryContext, columnResolver);
    }

    if (isGroupableDataElement(dimension)) {
      return DataElementCondition.of(
          queryContext,
          dimension,
          valueTypeMapping ->
              dataElementExpression(dimension, valueTypeMapping, sharedValue).render());
    }

    if (column.dateBucketed()) {
      return PeriodStaticDimensionCondition.of(dimension, queryContext, columnResolver);
    }

    return StatusCondition.of(dimension, queryContext, columnResolver);
  }

  /**
   * Whether the dimension holds an org unit uid, which is the {@code ou} dimension in either of the
   * shapes it is parsed into. The other org unit dimensions, such as {@code ouname}, hold a name
   * rather than a uid.
   *
   * @param dimension the dimension identifier.
   * @return true when the dimension holds an org unit uid.
   */
  public static boolean isOrgUnitUid(DimensionIdentifier<DimensionParam> dimension) {
    return isOrgUnitObject(dimension) || isStaticOrgUnit(dimension);
  }

  private static boolean isStaticOrgUnit(DimensionIdentifier<DimensionParam> dimension) {
    return dimension.getDimension().isStaticDimension()
        && dimension.getDimension().getStaticDimension() == OU;
  }

  /**
   * Whether this builder owns the given dimension's restriction, select column and ordering, which
   * is the case only for a scoped dimension or a tracked entity date the aggregate query groups by.
   * A builder that would otherwise contribute any of the three must step aside when this holds, so
   * that the query filters, groups and orders on the same event, enrollment or date bucket.
   *
   * <p>Any other tracked entity dimension is deliberately excluded even when grouped: this builder
   * does not produce its restriction, so claiming it would drop the restriction altogether and
   * answer over every item rather than the requested ones.
   */
  public static boolean isGroupedInAggregate(
      QueryContext queryContext, DimensionIdentifier<DimensionParam> dimension) {
    return queryContext.isAggregate()
        && groupableColumn(dimension).isPresent()
        && getGroupedDimensionKeys(queryContext.getContextParams()).contains(dimension.getKey());
  }

  /**
   * Returns the expression reading the given column from the tracked entity, or from the single
   * event or enrollment chosen for each tracked entity. The enrollment expression is the one the
   * row level endpoint already sorts and filters on, so a grouped enrollment dimension agrees with
   * a sort on the same dimension.
   *
   * <p>When {@code value=} matches a grouped stage and effective offset, every grouped field in
   * that scope reads the joined event used by the value aggregation. Other scopes retain their
   * scalar selections and the existing timestamp tie-break behavior. Event selection excludes
   * scheduled events and does not require a grouped data element to be present.
   *
   * <p>The consequence is that {@code EVENT_STATUS} never groups a tracked entity under {@code
   * SCHEDULE}, since a scheduled event is never the chosen row.
   */
  private static Renderable columnExpression(
      DimensionIdentifier<DimensionParam> dimension, String column, EventValue sharedValue) {
    if (isGroupableDataElement(dimension)) {
      return dataElementExpression(
          dimension,
          ValueTypeMapping.fromValueType(dimension.getDimension().getValueType()),
          sharedValue);
    }

    if (matchesEventValue(dimension, sharedValue)) {
      return Field.of(EVENT_VALUE_ALIAS, () -> column, "");
    }

    if (dimension.isTeDimension()) {
      return Field.of(TRACKED_ENTITY_ALIAS, () -> column, "");
    }

    return dimension.isEventDimension()
        ? SqlQueryHelper.buildCollapsedEventSubquery(dimension, column)
        : SqlQueryHelper.buildOrderSubQuery(dimension, () -> column);
  }

  /**
   * Returns the expression reading a stage data element's value out of the single event chosen for
   * each tracked entity.
   */
  private static Renderable dataElementExpression(
      DimensionIdentifier<DimensionParam> dimension,
      ValueTypeMapping valueTypeMapping,
      EventValue sharedValue) {
    if (matchesEventValue(dimension, sharedValue)) {
      return RenderableDataValue.of(
          EVENT_VALUE_ALIAS, dimension.getDimension().getUid(), valueTypeMapping);
    }
    return SqlQueryHelper.buildCollapsedEventValueSubquery(
        dimension,
        RenderableDataValue.of(
            SqlQueryHelper.COLLAPSED_EVENT_ALIAS,
            dimension.getDimension().getUid(),
            valueTypeMapping));
  }

  /** Event collapse ignores enrollment offsets and selects an occurrence across enrollments. */
  private static boolean matchesEventValue(
      DimensionIdentifier<DimensionParam> dimension, EventValue eventValue) {
    return eventValue != null
        && dimension.isEventDimension()
        && dimension
            .getProgramStage()
            .getElement()
            .getUid()
            .equals(eventValue.programStage().getUid())
        && OffsetHelper.getOffset(dimension.getProgramStage().getOffsetWithDefault())
            .equals(OffsetHelper.getOffset(eventValue.offset()));
  }

  /**
   * Whether the dimension is a stage data element the query can group on. A legend set is not
   * grouped: the row level path renders the legend rather than the value, and a grouped legend is
   * not part of this contract.
   */
  private static boolean isGroupableDataElement(DimensionIdentifier<DimensionParam> dimension) {
    return isDataElement(dimension) && !dimension.hasLegendSet();
  }

  /**
   * Returns the table column a dimension is grouped on when this builder owns its restriction,
   * select column and ordering: a program or stage scoped dimension, or a tracked entity date. It
   * is empty for any other dimension, including the tracked entity dimensions grouped on their own
   * column. An event scoped dimension reads the event table, an enrollment scoped one the
   * enrollment table and a tracked entity date the tracked entity table, so each has its own
   * supported set.
   */
  static Optional<GroupableColumn> groupableColumn(DimensionIdentifier<DimensionParam> dimension) {
    if (isGroupableDataElement(dimension)) {
      return Optional.of(new GroupableColumn(DATA_VALUES_COLUMN, false));
    }

    if (dimension.isEventDimension()) {
      return columnOf(dimension, GROUPABLE_EVENT_COLUMNS);
    }

    if (dimension.isEnrollmentDimension()) {
      return columnOf(dimension, GROUPABLE_ENROLLMENT_COLUMNS);
    }

    if (dimension.isTeDimension()) {
      return columnOf(dimension, GROUPABLE_TRACKED_ENTITY_DATE_COLUMNS);
    }

    return Optional.empty();
  }

  /**
   * Returns the column the given table holds for the dimension, looked up by its static dimension,
   * or by {@code ou} for an org unit whose items have been resolved.
   */
  private static Optional<GroupableColumn> columnOf(
      DimensionIdentifier<DimensionParam> dimension,
      Map<StaticDimension, GroupableColumn> columns) {
    if (isOrgUnitObject(dimension)) {
      return Optional.ofNullable(columns.get(OU));
    }

    if (!dimension.getDimension().isStaticDimension()) {
      return Optional.empty();
    }

    return Optional.ofNullable(columns.get(dimension.getDimension().getStaticDimension()));
  }

  /**
   * Returns the name a grouped dimension is reported under, which is also the alias its select
   * column carries. An event scoped dimension is named by its stage scoped form so that the
   * response matches the enrollment aggregate endpoint. Every other dimension keeps its resolved
   * key.
   *
   * <p>This name drops the stage offset, so two offsets of one stage would be reported under one
   * name; such a request is rejected rather than answered ambiguously. Request identity keeps the
   * offset and is answered by {@link
   * org.hisp.dhis.analytics.common.params.dimension.DimensionIdentifierHelper#getEventLevelRequestKey}.
   */
  public static String groupedDimensionName(DimensionIdentifier<DimensionParam> dimension) {
    return getEventLevelName(dimension).orElseGet(dimension::getKey);
  }

  /**
   * Returns the SQL expression of the aggregate value column. Without a value the query counts
   * TEIs. Over a tracked entity attribute the function is applied to the attribute column; over a
   * program-stage data element it is applied to the value extracted from the collapsed event row.
   * An explicit COUNT then counts non-null values, matching the event/enrollment aggregate
   * contract.
   */
  private static String valueExpression(
      ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> contextParams) {
    TrackedEntityQueryParams params = contextParams.getTypedParsed();

    EventValue eventValue = params.getEventValue();
    if (eventValue != null) {
      String value =
          RenderableDataValue.of(
                  EVENT_VALUE_ALIAS,
                  eventValue.dataElement().getUid(),
                  ValueTypeMapping.fromValueType(eventValue.dataElement().getValueType()))
              .render();
      return params.getAggregationType().getValue() + "(" + value + ")";
    }

    if (params.getAttributeValue() == null) {
      return "count(1)";
    }

    return params.getAggregationType().getValue()
        + "("
        + TRACKED_ENTITY_ALIAS
        + ".\""
        + params.getAttributeValue().getUid()
        + "\")";
  }

  /**
   * Returns the keys of the dimensions the query groups by: the ones asked for in the {@code
   * dimension} param that can also be grouped on. Those are the registration org unit, the tracked
   * entity static fields, the attributes, and the program or stage scoped dimensions that {@link
   * #groupableColumn} names a column for. The raw request is needed because the parsed dimensions
   * also contain the attributes the mapper adds for row level display, and those must stay out of
   * the GROUP BY. What is grouped here is also what can be sorted on.
   *
   * <p>A scoped dimension is read from the selected enrollment or event, using a scalar subquery or
   * the shared event-value join. A dimension neither the tracked entity table nor that selection
   * can produce, such as an unscoped {@code enrollmentdate} or a program scoped event status, is
   * rejected rather than silently applied as a restriction.
   */
  public static Set<String> getGroupedDimensionKeys(
      ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> contextParams) {
    return getGroupedDimensions(contextParams).stream()
        .map(DimensionIdentifier::getKey)
        .collect(toSet());
  }

  /**
   * Returns the {@code dimension} parameters the query groups by, in the form the request wrote
   * them. A request addresses an event scoped dimension by its stage, {@code A03MvHHogjR.ou}, while
   * the parsed dimension also carries the program the stage belongs to, so the two forms differ and
   * {@link #getGroupedDimensionKeys} cannot answer for the raw request.
   */
  public static Set<String> getGroupedRequestKeys(
      ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> contextParams) {
    Set<String> requestedKeys = requestedKeys(contextParams);

    return getGroupedDimensions(contextParams).stream()
        .flatMap(dimension -> requestKeysOf(dimension).stream())
        .filter(requestedKeys::contains)
        .collect(toSet());
  }

  /**
   * Returns the parsed dimensions the query groups by: those asked for in the {@code dimension}
   * param that can also be grouped on.
   */
  public static List<DimensionIdentifier<DimensionParam>> getGroupedDimensions(
      ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> contextParams) {
    Set<String> requestedKeys = requestedKeys(contextParams);
    Map<String, DimensionIdentifier<DimensionParam>> dimensions = new LinkedHashMap<>();
    contextParams.getCommonParsed().getDimensionIdentifiers().stream()
        .filter(dimension -> dimension.getDimension().isDimension())
        .filter(AggregateQueryBuilder::isGroupable)
        .filter(dimension -> requestedKeys.stream().anyMatch(requestKeysOf(dimension)::contains))
        .forEach(dimension -> dimensions.putIfAbsent(dimension.getKey(), dimension));
    return List.copyOf(dimensions.values());
  }

  /**
   * Returns the periods a grouped date dimension is bucketed into, which are the values its column
   * can take, or none when it is grouped on its raw date. Every {@code dimension} parameter naming
   * the dimension counts, see {@link #entriesOf}.
   */
  public static List<PeriodDimension> getGroupedPeriods(
      ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> contextParams,
      DimensionIdentifier<DimensionParam> dimension) {
    return PeriodBucketColumn.periods(entriesOf(contextParams, dimension));
  }

  /**
   * Returns the parsed entries of every {@code dimension} parameter naming the given dimension. A
   * request may repeat a dimension, {@code dimension=CREATED:2017&dimension=CREATED:2015}, and the
   * entries share one restriction group, so they are alternatives: the period the dimension is
   * grouped on must be read from all of them, or it would depend on the order of the parameters.
   */
  private static List<DimensionIdentifier<DimensionParam>> entriesOf(
      ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> contextParams,
      DimensionIdentifier<DimensionParam> dimension) {
    return contextParams.getCommonParsed().getDimensionIdentifiers().stream()
        .filter(entry -> entry.getDimension().isDimension())
        .filter(entry -> entry.getKey().equals(dimension.getKey()))
        .toList();
  }

  /**
   * Whether the dimension can be a group by key: a tracked entity dimension with a column on the
   * tracked entity table, or an event scoped dimension whose value the query can read from the
   * single event chosen for each tracked entity.
   */
  private static boolean isGroupable(DimensionIdentifier<DimensionParam> dimension) {
    if (dimension.isTeDimension()) {
      return OrgUnitQueryBuilder.isOu(dimension) || hasTrackedEntityColumn(dimension);
    }

    return groupableColumn(dimension).isPresent();
  }

  /**
   * Returns the keys a request can address the dimension by: its resolved key, and for an event
   * scoped dimension also the shorter stage scoped form.
   */
  private static Set<String> requestKeysOf(DimensionIdentifier<DimensionParam> dimension) {
    return getEventLevelRequestKey(dimension)
        .map(key -> Set.of(dimension.getKey(), key))
        .orElseGet(() -> Set.of(dimension.getKey()));
  }

  private static Set<String> requestedKeys(
      ContextParams<TrackedEntityRequestParams, TrackedEntityQueryParams> contextParams) {
    return contextParams.getCommonRaw().getDimension().stream()
        .map(AggregateQueryBuilder::canonicalDimensionKey)
        .collect(toSet());
  }

  /**
   * Whether the dimension has a column on the tracked entity table to group on. A static dimension
   * has one when it is one of the tracked entity fields the table flattens, so an enrollment or
   * event level field such as {@code enrollmentdate} or {@code eventstatus} has none even when it
   * is requested without a program or stage prefix. An attribute always has its own column. A
   * period dimension has none: the table carries no period column.
   */
  private static boolean hasTrackedEntityColumn(DimensionIdentifier<DimensionParam> dimension) {
    DimensionParam dimensionParam = dimension.getDimension();

    if (dimensionParam.isStaticDimension()) {
      return TRACKED_ENTITY_COLUMNS.contains(dimensionParam.getStaticDimension().getHeaderName());
    }

    return TrackedEntityQueryBuilder.isTrackedEntity(dimension)
        && !dimensionParam.isPeriodDimension();
  }

  /**
   * Returns the key a raw {@code dimension} parameter is parsed into, so that a request can be
   * matched against the parsed dimensions. Two resolutions are applied to the dimension id, in the
   * order the request parsing applies them: a keyword alias is replaced by the dimension it stands
   * for, e.g. {@code ENROLLMENT_OU} by {@code ou}, and a static dimension is resolved to its
   * canonical header name, e.g. {@code LAST_UPDATED} to {@code lastupdated}. Any program and stage
   * prefix is kept.
   *
   * @see DimensionAliases#canonicalize(String)
   */
  public static String canonicalDimensionKey(String rawDimension) {
    String key = getDimensionFromParam(rawDimension);
    int separator = key.lastIndexOf(DIMENSION_IDENTIFIER_SEP);
    String prefix = separator < 0 ? "" : key.substring(0, separator + 1);
    String dimension = DimensionAliases.canonicalize(key.substring(separator + 1));

    return prefix
        + StaticDimension.of(dimension).map(StaticDimension::getHeaderName).orElse(dimension);
  }

  @Override
  public boolean alwaysRun() {
    return true;
  }
}
