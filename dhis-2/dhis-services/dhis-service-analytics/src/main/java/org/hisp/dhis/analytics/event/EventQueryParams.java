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
package org.hisp.dhis.analytics.event;

import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toSet;
import static org.apache.commons.collections4.CollectionUtils.isNotEmpty;
import static org.apache.commons.lang3.StringUtils.isBlank;
import static org.apache.commons.lang3.StringUtils.isNotBlank;
import static org.hisp.dhis.analytics.AnalyticsConstants.KEY_USER_ORGUNIT;
import static org.hisp.dhis.analytics.OrgUnitFieldType.ATTRIBUTE;
import static org.hisp.dhis.analytics.SortOrder.ASC;
import static org.hisp.dhis.analytics.SortOrder.DESC;
import static org.hisp.dhis.analytics.table.EventAnalyticsColumnName.EVENT_STATUS_COLUMN_NAME;
import static org.hisp.dhis.analytics.table.EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME;
import static org.hisp.dhis.analytics.table.EventAnalyticsColumnName.OU_COLUMN_NAME;
import static org.hisp.dhis.analytics.table.EventAnalyticsColumnName.SCHEDULED_DATE_COLUMN_NAME;
import static org.hisp.dhis.common.DimensionConstants.DATA_X_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.DIMENSION_IDENTIFIER_SEP;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.PERIOD_DIM_ID;
import static org.hisp.dhis.common.DimensionalObjectUtils.asList;
import static org.hisp.dhis.common.DimensionalObjectUtils.asTypedList;
import static org.hisp.dhis.common.RequestTypeAware.EndpointAction.AGGREGATE;
import static org.hisp.dhis.common.RequestTypeAware.EndpointAction.QUERY;
import static org.hisp.dhis.common.RequestTypeAware.EndpointItem.ENROLLMENT;
import static org.hisp.dhis.common.ValueType.ORGANISATION_UNIT;

import com.google.common.base.MoreObjects;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Date;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.Getter;
import org.apache.commons.collections4.MapUtils;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.AnalyticsAggregationType;
import org.hisp.dhis.analytics.DataQueryParams;
import org.hisp.dhis.analytics.EventOutputType;
import org.hisp.dhis.analytics.MeasureFilter;
import org.hisp.dhis.analytics.OrgUnitField;
import org.hisp.dhis.analytics.QueryKey;
import org.hisp.dhis.analytics.QueryParamsBuilder;
import org.hisp.dhis.analytics.SortOrder;
import org.hisp.dhis.analytics.TimeField;
import org.hisp.dhis.analytics.event.data.ou.TrackerOrgUnitDimension;
import org.hisp.dhis.analytics.event.data.programindicator.disag.PiDisagInfo;
import org.hisp.dhis.analytics.table.model.Partitions;
import org.hisp.dhis.common.AnalyticsDateFilter;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DateRange;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.common.DimensionalObject;
import org.hisp.dhis.common.DisplayProperty;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.common.OrganisationUnitSelectionMode;
import org.hisp.dhis.common.QueryFilter;
import org.hisp.dhis.common.QueryItem;
import org.hisp.dhis.common.RequestTypeAware.EndpointAction;
import org.hisp.dhis.common.RequestTypeAware.EndpointItem;
import org.hisp.dhis.common.ValueTypedDimensionalItemObject;
import org.hisp.dhis.commons.collection.ListUtils;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.event.EventStatus;
import org.hisp.dhis.eventvisualization.Value;
import org.hisp.dhis.legend.Legend;
import org.hisp.dhis.option.Option;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.PeriodDimension;
import org.hisp.dhis.program.AnalyticsType;
import org.hisp.dhis.program.EnrollmentStatus;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramDataElementDimensionItem;
import org.hisp.dhis.program.ProgramDataElementOptionDimensionItem;
import org.hisp.dhis.program.ProgramIndicator;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.program.ProgramTrackedEntityAttributeDimensionItem;
import org.hisp.dhis.program.ProgramTrackedEntityAttributeOptionDimensionItem;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.hisp.dhis.util.DateUtils;
import org.hisp.dhis.util.OrganisationUnitCriteriaUtils;

/**
 * Class representing query parameters for retrieving event data from the event analytics service.
 * Example instantiation:
 *
 * <pre>
 * {
 *     &#64;code
 *     EventQueryParams params = new EventQueryParams.Builder()
 *         .addItem( qiA )
 *         .addItemFilter( qiB )
 *         .withOrganisationUnits( ouA, ouB )
 *         .build();
 * }
 * </pre>
 *
 * @author Lars Helge Overland
 */
public class EventQueryParams extends DataQueryParams {
  public static final String EVENT_COORDINATE_FIELD = "EVENT";

  public static final String ENROLLMENT_COORDINATE_FIELD = "ENROLLMENT";

  public static final String TRACKER_COORDINATE_FIELD = "TRACKER";

  public record GeometrySource(String coordinateField, String source) {}

  /** The stage date and reporting period for one planned first/last value query. */
  public record FirstOrLastStagePeriod(QueryItem dateItem, PeriodDimension period) {
    /** The analytics column of the stage date, such as occurreddate or scheduleddate. */
    public String dateColumn() {
      return dateItem.getItemId();
    }

    /** The program stage whose events are ranked. */
    public ProgramStage programStage() {
      return dateItem.getProgramStage();
    }

    /** The last day of the reporting period, used as the selection cutoff. */
    public Date endDate() {
      return period.getEndDate();
    }

    /** The ISO identifier of the reporting period, used as the row label. */
    public String isoPeriod() {
      return period.getIsoDate();
    }
  }

  @Getter private FirstOrLastStagePeriod firstOrLastStagePeriod;

  /** The query items. */
  private List<QueryItem> items = new ArrayList<>();

  /** The query item filters. */
  private List<QueryItem> itemFilters = new ArrayList<>();

  /**
   * The headers to be returned. Does not make sense to be repeated and should keep ordering, hence
   * a {@link LinkedHashSet}.
   */
  protected Set<String> headers = new LinkedHashSet<>();

  /** The dimensional object for which to produce aggregated data. */
  private Value value;

  /** The incoming "value" param from the request. */
  private String requestValue;

  /** The program stage the "value" data element is read from in enrollment aggregate queries. */
  private ProgramStage valueProgramStage;

  /** Program indicators specified as dimensional items of the data dimension. */
  private List<ProgramIndicator> itemProgramIndicators = new ArrayList<>();

  /** The program indicator for which to produce aggregated data. */
  private ProgramIndicator programIndicator;

  /** The {@link Option} set as a dimension for aggregated queries. */
  private Option option;

  /** Columns to sort ascending. */
  private List<QueryItem> asc = new ArrayList<>();

  /** Columns to sort descending. */
  private List<QueryItem> desc = new ArrayList<>();

  /** The organisation unit selection mode. */
  private OrganisationUnitSelectionMode organisationUnitMode;

  /** The page number. */
  private Integer page;

  /** The page size. */
  private Integer pageSize;

  /** The paging flag. */
  private boolean paging;

  /** The total pages flag. */
  private boolean totalPages;

  /** The value sort order. */
  private SortOrder sortOrder;

  /** The max limit of records to return. */
  private Integer limit;

  /**
   * Indicates the event output type which can be by event, enrollment type or tracked entity
   * instance.
   */
  private EventOutputType outputType;

  /** Indicates the event status. */
  private Set<EventStatus> eventStatus = new LinkedHashSet<>();

  /** Indicates whether the data dimension items should be collapsed into a single dimension. */
  private boolean collapseDataDimensions;

  /** Indicates whether request is intended to fetch events with coordinates only. */
  private boolean coordinatesOnly;

  /** Indicates whether request is intended to fetch events with geometry only. */
  private boolean geometryOnly;

  /** Indicates whether the query originates from an aggregate data query. */
  private boolean aggregateData;

  /** Size of cluster in meter. */
  private Long clusterSize;

  /**
   * The coordinate fields to use as basis for spatial event analytics. The list is built as
   * collection of coordinate field and fallback fields. The order defines priority of geometry
   * fields.
   */
  private List<String> coordinateFields;

  /** The ordered source labels for resolved coordinate fields. */
  private List<GeometrySource> geometrySources = List.of();

  /** Bounding box for events to include in clustering. */
  private String bbox;

  /** Indicates whether to include underlying points for each cluster. */
  private boolean includeClusterPoints;

  /** Indicates the enrollment status. */
  private Set<EnrollmentStatus> enrollmentStatus = new LinkedHashSet<>();

  /** flag to enable row context in grid response */
  private boolean rowContext = false;

  /** Indicates whether to include metadata details to response. */
  protected boolean includeMetadataDetails;

  /**
   * Identifier scheme to use for data and attribute values. Applies to data elements with option
   * sets and legend sets, which are stored as codes and UIDs respectively.
   */
  protected IdScheme dataIdScheme;

  /** Info needed for disaggregating a program indicator */
  private PiDisagInfo piDisagInfo;

  /**
   * A map that holds time fields({@link TimeField}) and their respective range of dates({@link
   * DateRange}).
   */
  @Getter protected Map<TimeField, List<DateRange>> timeDateRanges = new EnumMap<>(TimeField.class);

  /**
   * Date ranges of period filters that carry a time field, applied in "AND" with {@link
   * #timeDateRanges}. Only populated when the query has both a period dimension and a period
   * filter.
   */
  @Getter
  protected Map<TimeField, List<DateRange>> filterTimeDateRanges = new EnumMap<>(TimeField.class);

  /**
   * Date ranges of period filters without a time field, applied in "AND" on the default time
   * column. Only populated when the query has both a period dimension and a period filter.
   */
  @Getter protected List<DateRange> filterDateRanges = new ArrayList<>();

  /** Flag to enable enhanced OR conditions. */
  @Getter protected boolean enhancedCondition = false;

  @Getter protected EndpointItem endpointItem;

  @Getter protected EndpointAction endpointAction;

  @Getter protected boolean multipleQueries = false;

  @Getter protected List<OrganisationUnit> userOrgUnits = new ArrayList<>();

  /**
   * Org units when ENROLLMENT_OU is used as a dimension, already expanded from any keyword form and
   * therefore carrying their hierarchy level.
   */
  private List<OrganisationUnit> enrollmentOuDimensionItems = new ArrayList<>();

  /** Org units when ENROLLMENT_OU is used as a filter. */
  private List<OrganisationUnit> enrollmentOuFilterItems = new ArrayList<>();

  /**
   * Org units when REGISTRATION_OU is used as a dimension, already expanded from any keyword form
   * and therefore carrying their hierarchy level.
   */
  private List<OrganisationUnit> registrationOuDimensionItems = new ArrayList<>();

  /** Org units when REGISTRATION_OU is used as a filter. */
  private List<OrganisationUnit> registrationOuFilterItems = new ArrayList<>();

  /**
   * Whether REGISTRATION_OU was named as a dimension, independently of whether it carries items. A
   * dimension without items projects the output columns without restricting any rows.
   */
  private boolean registrationOuDimensionRequested = false;

  /**
   * Uids of the category dimensions added as filters by user security constraints, as opposed to
   * category filters requested by the client. In enrollment queries, these filters also match
   * enrollments with the default attribute option combo, which have no value in the category
   * columns.
   */
  private Set<String> categoryConstraintDimensions = new HashSet<>();

  // -------------------------------------------------------------------------
  // Constructors
  // -------------------------------------------------------------------------

  private EventQueryParams() {}

  @Override
  protected EventQueryParams instance() {
    EventQueryParams params = new EventQueryParams();

    params.dimensions = new ArrayList<>(this.dimensions);
    params.filters = new ArrayList<>(this.filters);
    params.headers = new LinkedHashSet<>(this.headers);
    params.includeNumDen = this.includeNumDen;
    params.displayProperty = this.displayProperty;
    params.aggregationType = this.aggregationType;
    params.hierarchyMeta = this.hierarchyMeta;
    params.showHierarchy = this.showHierarchy;
    params.skipRounding = this.skipRounding;
    params.startDate = this.startDate;
    params.endDate = this.endDate;
    params.timeField = this.timeField;
    params.orgUnitField = this.orgUnitField;
    params.skipData = this.skipData;
    params.skipMeta = this.skipMeta;
    params.partitions = new Partitions(this.partitions);
    params.tableName = this.tableName;
    params.periodType = this.periodType;
    params.program = this.program;
    params.programStage = this.programStage;
    params.items = new ArrayList<>(this.items);
    params.itemFilters = new ArrayList<>(this.itemFilters);
    params.value = this.value;
    params.requestValue = this.requestValue;
    params.valueProgramStage = this.valueProgramStage;
    params.firstOrLastStagePeriod = this.firstOrLastStagePeriod;
    params.itemProgramIndicators = new ArrayList<>(this.itemProgramIndicators);
    params.programIndicator = this.programIndicator;
    params.option = this.option;
    params.asc = new ArrayList<>(this.asc);
    params.desc = new ArrayList<>(this.desc);
    params.measureCriteria = new HashMap<>(this.measureCriteria);
    params.completedOnly = this.completedOnly;
    params.organisationUnitMode = this.organisationUnitMode;
    params.page = this.page;
    params.pageSize = this.pageSize;
    params.paging = this.paging;
    params.totalPages = this.totalPages;
    params.sortOrder = this.sortOrder;
    params.limit = this.limit;
    params.outputType = this.outputType;
    params.outputIdScheme = this.outputIdScheme;
    params.eventStatus = new LinkedHashSet<>(this.eventStatus);
    params.collapseDataDimensions = this.collapseDataDimensions;
    params.coordinatesOnly = this.coordinatesOnly;
    params.geometryOnly = this.geometryOnly;
    params.aggregateData = this.aggregateData;
    params.clusterSize = this.clusterSize;
    params.coordinateFields = this.coordinateFields;
    params.geometrySources = new ArrayList<>(this.geometrySources);
    params.bbox = this.bbox;
    params.includeClusterPoints = this.includeClusterPoints;
    params.enrollmentStatus = new LinkedHashSet<>(this.enrollmentStatus);
    params.includeMetadataDetails = this.includeMetadataDetails;
    params.dataIdScheme = this.dataIdScheme;
    params.periodType = this.periodType;
    params.explainOrderId = this.explainOrderId;
    params.timeDateRanges = copyOf(this.timeDateRanges);
    params.filterTimeDateRanges = copyOf(this.filterTimeDateRanges);
    params.filterDateRanges = new ArrayList<>(this.filterDateRanges);
    params.skipPartitioning = this.skipPartitioning;
    params.enhancedCondition = this.enhancedCondition;
    params.endpointItem = this.endpointItem;
    params.endpointAction = this.endpointAction;
    params.rowContext = this.rowContext;
    params.multipleQueries = this.multipleQueries;
    params.userOrganisationUnitsCriteria = this.userOrganisationUnitsCriteria;
    params.userOrgUnits = this.userOrgUnits;
    params.outputFormat = this.outputFormat;
    params.piDisagInfo = this.piDisagInfo;
    params.enrollmentOuDimensionItems = new ArrayList<>(this.enrollmentOuDimensionItems);
    params.enrollmentOuFilterItems = new ArrayList<>(this.enrollmentOuFilterItems);
    params.registrationOuDimensionItems = new ArrayList<>(this.registrationOuDimensionItems);
    params.registrationOuFilterItems = new ArrayList<>(this.registrationOuFilterItems);
    params.registrationOuDimensionRequested = this.registrationOuDimensionRequested;
    params.categoryConstraintDimensions = new HashSet<>(this.categoryConstraintDimensions);
    return params;
  }

  public static EventQueryParams fromDataQueryParams(DataQueryParams dataQueryParams) {
    EventQueryParams params = new EventQueryParams();

    dataQueryParams.copyTo(params);

    EventQueryParams.Builder builder = new EventQueryParams.Builder(params);

    // Add items.
    addProgramDataElements(dataQueryParams, builder);
    addProgramDataElementOptions(dataQueryParams, builder);
    addProgramAttributes(dataQueryParams, builder);
    addProgramAttributeOptions(dataQueryParams, builder);

    // Add filters.
    addProgramDataElementsFilter(dataQueryParams, builder);
    addProgramDataElementOptionsFilter(dataQueryParams, builder);
    addProgramAttributesFilter(dataQueryParams, builder);
    addProgramAttributeOptionsFilter(dataQueryParams, builder);

    addProgramIndicators(dataQueryParams, builder);

    addMeasureCriteria(dataQueryParams, builder);
    return builder.withAggregateData(true).removeDimension(DATA_X_DIM_ID).build();
  }

  /**
   * Add program indicators to the given {@link Builder}, if any.
   *
   * @param dataQueryParams the {@link DataQueryParams}.
   * @param builder the {@link Builder}.
   */
  private static void addProgramIndicators(DataQueryParams dataQueryParams, Builder builder) {
    for (DimensionalItemObject object : dataQueryParams.getProgramIndicators()) {
      ProgramIndicator programIndicator = (ProgramIndicator) object;
      builder.addItemProgramIndicator(programIndicator);
    }
  }

  private static void addMeasureCriteria(DataQueryParams dataQueryParams, Builder builder) {
    for (Map.Entry<MeasureFilter, Double> entry : dataQueryParams.getMeasureCriteria().entrySet()) {
      builder.addMeasureCriteria(entry.getKey(), entry.getValue());
    }
  }

  /**
   * Add program data element options filters to the given {@link Builder}, if any.
   *
   * @param dataQueryParams the {@link DataQueryParams}.
   * @param builder the {@link Builder}.
   */
  private static void addProgramDataElementOptionsFilter(
      DataQueryParams dataQueryParams, Builder builder) {
    for (DimensionalItemObject object : dataQueryParams.getFilterProgramDataElementOptions()) {
      ProgramDataElementOptionDimensionItem element =
          (ProgramDataElementOptionDimensionItem) object;
      DataElement dataElement = element.getDataElement();
      QueryItem item =
          new QueryItem(
              dataElement,
              (dataElement.getLegendSets().isEmpty() ? null : dataElement.getLegendSets().get(0)),
              dataElement.getValueType(),
              dataElement.getAggregationType(),
              dataElement.getOptionSet());
      item.setProgram(element.getProgram());
      item.setOption(element.getOption());
      builder.addItemFilter(item);
    }
  }

  /**
   * Add program attribute options filters to the given {@link Builder}, if any.
   *
   * @param dataQueryParams the {@link DataQueryParams}.
   * @param builder the {@link Builder}.
   */
  private static void addProgramAttributeOptionsFilter(
      DataQueryParams dataQueryParams, Builder builder) {
    for (DimensionalItemObject object : dataQueryParams.getFilterProgramAttributeOptions()) {
      ProgramTrackedEntityAttributeOptionDimensionItem element =
          (ProgramTrackedEntityAttributeOptionDimensionItem) object;
      TrackedEntityAttribute attribute = element.getAttribute();
      QueryItem item =
          new QueryItem(
              attribute,
              (attribute.getLegendSets().isEmpty() ? null : attribute.getLegendSets().get(0)),
              attribute.getValueType(),
              attribute.getAggregationType(),
              attribute.getOptionSet());
      item.setProgram(element.getProgram());
      item.setOption(element.getOption());
      builder.addItemFilter(item);
    }
  }

  /**
   * Add program attribute filters to the given {@link Builder}, if any.
   *
   * @param dataQueryParams the {@link DataQueryParams}.
   * @param builder the {@link Builder}.
   */
  private static void addProgramAttributesFilter(DataQueryParams dataQueryParams, Builder builder) {
    for (DimensionalItemObject object : dataQueryParams.getFilterProgramAttributes()) {
      ProgramTrackedEntityAttributeDimensionItem element =
          (ProgramTrackedEntityAttributeDimensionItem) object;
      TrackedEntityAttribute attribute = element.getAttribute();
      QueryItem item =
          new QueryItem(
              attribute,
              (attribute.getLegendSets().isEmpty() ? null : attribute.getLegendSets().get(0)),
              attribute.getValueType(),
              attribute.getAggregationType(),
              attribute.getOptionSet());
      item.setProgram(element.getProgram());
      builder.addItemFilter(item);
    }
  }

  /**
   * Add program data element filters to the given {@link Builder}, if any.
   *
   * @param dataQueryParams the {@link DataQueryParams}.
   * @param builder the {@link Builder}.
   */
  private static void addProgramDataElementsFilter(
      DataQueryParams dataQueryParams, Builder builder) {
    for (DimensionalItemObject object : dataQueryParams.getFilterProgramDataElements()) {
      ProgramDataElementDimensionItem element = (ProgramDataElementDimensionItem) object;
      DataElement dataElement = element.getDataElement();
      QueryItem item =
          new QueryItem(
              dataElement,
              (dataElement.getLegendSets().isEmpty() ? null : dataElement.getLegendSets().get(0)),
              dataElement.getValueType(),
              dataElement.getAggregationType(),
              dataElement.getOptionSet());
      item.setProgram(element.getProgram());
      builder.addItemFilter(item);
    }
  }

  /**
   * Add program attribute options to the given {@link Builder}, if any.
   *
   * @param dataQueryParams the {@link DataQueryParams}.
   * @param builder the {@link Builder}.
   */
  private static void addProgramAttributeOptions(DataQueryParams dataQueryParams, Builder builder) {
    for (DimensionalItemObject object : dataQueryParams.getProgramAttributeOptions()) {
      ProgramTrackedEntityAttributeOptionDimensionItem element =
          (ProgramTrackedEntityAttributeOptionDimensionItem) object;
      TrackedEntityAttribute attribute = element.getAttribute();
      QueryItem item =
          new QueryItem(
              attribute,
              (attribute.getLegendSets().isEmpty() ? null : attribute.getLegendSets().get(0)),
              attribute.getValueType(),
              attribute.getAggregationType(),
              attribute.getOptionSet());
      item.setProgram(element.getProgram());
      item.setOption(element.getOption());
      builder.addItem(item);
    }
  }

  /**
   * Add program attributes to the given {@link Builder}, if any.
   *
   * @param dataQueryParams the {@link DataQueryParams}.
   * @param builder the {@link Builder}.
   */
  private static void addProgramAttributes(DataQueryParams dataQueryParams, Builder builder) {
    for (DimensionalItemObject object : dataQueryParams.getProgramAttributes()) {
      ProgramTrackedEntityAttributeDimensionItem element =
          (ProgramTrackedEntityAttributeDimensionItem) object;
      TrackedEntityAttribute attribute = element.getAttribute();
      QueryItem item =
          new QueryItem(
              attribute,
              (attribute.getLegendSets().isEmpty() ? null : attribute.getLegendSets().get(0)),
              attribute.getValueType(),
              attribute.getAggregationType(),
              attribute.getOptionSet());
      item.setProgram(element.getProgram());
      builder.addItem(item);
    }
  }

  /**
   * Add program data element options to the given {@link Builder}, if any.
   *
   * @param dataQueryParams the {@link DataQueryParams}.
   * @param builder the {@link Builder}.
   */
  private static void addProgramDataElementOptions(
      DataQueryParams dataQueryParams, Builder builder) {
    for (DimensionalItemObject object : dataQueryParams.getProgramDataElementOptions()) {
      ProgramDataElementOptionDimensionItem element =
          (ProgramDataElementOptionDimensionItem) object;
      DataElement dataElement = element.getDataElement();
      QueryItem item =
          new QueryItem(
              dataElement,
              (dataElement.getLegendSets().isEmpty() ? null : dataElement.getLegendSets().get(0)),
              dataElement.getValueType(),
              dataElement.getAggregationType(),
              dataElement.getOptionSet());
      item.setProgram(element.getProgram());
      item.setOption(element.getOption());
      builder.addItem(item);
    }
  }

  /**
   * Add program data elements to the given {@link Builder}, if any.
   *
   * @param dataQueryParams the {@link DataQueryParams}.
   * @param builder the {@link Builder}.
   */
  private static void addProgramDataElements(DataQueryParams dataQueryParams, Builder builder) {
    for (DimensionalItemObject object : dataQueryParams.getProgramDataElements()) {
      ProgramDataElementDimensionItem element = (ProgramDataElementDimensionItem) object;
      DataElement dataElement = element.getDataElement();
      QueryItem item =
          new QueryItem(
              dataElement,
              (dataElement.getLegendSets().isEmpty() ? null : dataElement.getLegendSets().get(0)),
              dataElement.getValueType(),
              dataElement.getAggregationType(),
              dataElement.getOptionSet());
      item.setProgram(element.getProgram());
      builder.addItem(item);
    }
  }

  /**
   * Returns the cache key component for an org unit item. The level is included for org units as it
   * determines which uidlevel column is used in the SQL.
   */
  private static String getOrgUnitKeyComponent(DimensionalItemObject item) {
    return item instanceof OrganisationUnit ou ? ou.getUid() + ":" + ou.getLevel() : item.getUid();
  }

  /**
   * Returns true if a query item or item filter has a filter with a user org unit keyword
   * (USER_ORGUNIT, USER_ORGUNIT_CHILDREN, USER_ORGUNIT_GRANDCHILDREN), for example a stage.ou or an
   * org unit data element filter.
   */
  private boolean hasUserOrgUnitItemFilter() {
    return Stream.concat(items.stream(), itemFilters.stream())
        .flatMap(item -> item.getFilters().stream())
        .map(QueryFilter::getFilter)
        .filter(Objects::nonNull)
        .anyMatch(filter -> filter.contains(KEY_USER_ORGUNIT));
  }

  /** Returns a unique key representing this query. The key is suitable for caching. */
  @Override
  public String getKey() {
    QueryKey key = super.getQueryKey();

    items.forEach(e -> key.add("item", "[" + e.getKey() + "]"));
    itemFilters.forEach(e -> key.add("itemFilter", "[" + e.getKey() + "]"));
    headers.forEach(header -> key.add("headers", "[" + header + "]"));
    itemProgramIndicators.forEach(e -> key.add("itemProgramIndicator", e.getUid()));
    eventStatus.forEach(status -> key.add("eventStatus", "[" + status + "]"));
    asc.forEach(e -> key.add("asc", "[" + e.getItem().getUid() + "]"));
    desc.forEach(e -> key.add("desc", "[" + e.getItem().getUid() + "]"));

    categoryConstraintDimensions.stream()
        .sorted()
        .forEach(uid -> key.add("categoryConstraintDimension", uid));

    if (hasRegistrationOu()) {
      key.add("registrationOuDimensionRequested", registrationOuDimensionRequested);
      registrationOuDimensionItems.forEach(
          ou -> key.add("registrationOuDimension", ou.getUid() + ":" + ou.getLevel()));
      registrationOuFilterItems.forEach(
          ou -> key.add("registrationOuFilter", ou.getUid() + ":" + ou.getLevel()));
    }

    // Period filters applied in "AND" with the period dimension are stored outside the filters.
    if (hasFilterDateRanges()) {
      key.add("filterTimeDateRanges", filterTimeDateRanges);
      key.add("filterDateRanges", filterDateRanges);
    }

    // Enrollment OU selections are also stored outside the generic dimensions and filters.
    if (hasEnrollmentOu()) {
      enrollmentOuDimensionItems.forEach(
          ou -> key.add("enrollmentOuDimension", getOrgUnitKeyComponent(ou)));
      enrollmentOuFilterItems.forEach(
          ou -> key.add("enrollmentOuFilter", getOrgUnitKeyComponent(ou)));
    }

    // Item filters such as stage.ou:USER_ORGUNIT are resolved against the user org units only when
    // the SQL is built, so the result depends on the user and the key must say for which.
    if (hasUserOrgUnitItemFilter()) {
      userOrgUnits.stream()
          .map(OrganisationUnit::getUid)
          .sorted()
          .forEach(uid -> key.add("userOrgUnit", uid));
    }

    return key.addIgnoreNull("value", value, () -> value.getUid())
        .addIgnoreNull("requestValue", requestValue)
        .addIgnoreNull("valueProgramStage", valueProgramStage, () -> valueProgramStage.getUid())
        .addIgnoreNull("programIndicator", programIndicator, () -> programIndicator.getUid())
        .addIgnoreNull("programStage", programStage, () -> programStage.getUid())
        .addIgnoreNull("organisationUnitMode", organisationUnitMode)
        .addIgnoreNull("page", page)
        .addIgnoreNull("pageSize", pageSize)
        .addIgnoreNull("paging", paging)
        .addIgnoreNull("sortOrder", sortOrder)
        .addIgnoreNull("limit", limit)
        .addIgnoreNull("outputType", outputType)
        .addIgnoreNull("outputIdScheme", outputIdScheme)
        .addIgnoreNull("collapseDataDimensions", collapseDataDimensions)
        .addIgnoreNull("coordinatesOnly", coordinatesOnly)
        .addIgnoreNull("geometryOnly", geometryOnly)
        .addIgnoreNull("aggregateData", aggregateData)
        .addIgnoreNull("clusterSize", clusterSize)
        .addIgnoreNull("coordinateFields", coordinateFields)
        .addIgnoreNull("geometrySources", geometrySources.isEmpty() ? null : geometrySources)
        .addIgnoreNull("bbox", bbox)
        .addIgnoreNull("includeClusterPoints", includeClusterPoints)
        .addIgnoreNull("enrollmentStatus", enrollmentStatus)
        .addIgnoreNull("includeMetadataDetails", includeMetadataDetails)
        .addIgnoreNull("dataIdScheme", dataIdScheme)
        .addIgnoreNull("option", option)
        .build();
  }

  // -------------------------------------------------------------------------
  // Logic
  // -------------------------------------------------------------------------

  /**
   * Replaces periods with start and end dates, using the earliest start date from the periods as
   * start date and the latest end date from the periods as end date. Before removing the period
   * dimension or filter, DateRange list is created. This saves the complete date information from
   * PE Dimension prior removal of dimension.
   *
   * <p>When heterogeneous date fields are specified, set a specific start/date pair for each of
   * them.
   *
   * <p>When both a period dimension and a period filter are present, the filter periods are kept
   * apart in {@link #filterTimeDateRanges} and {@link #filterDateRanges}, so they can be applied in
   * "AND" with the dimension periods.
   */
  void replacePeriodsWithDates() {
    List<PeriodDimension> dimensionPeriods = asTypedList(getDimensionOptions(PERIOD_DIM_ID));
    List<PeriodDimension> filterPeriods = asTypedList(getFilterOptions(PERIOD_DIM_ID));

    if (dimensionPeriods.isEmpty()) {
      addPeriodDates(filterPeriods);
    } else {
      addPeriodDates(dimensionPeriods);
      addFilterPeriodDates(filterPeriods);
    }

    // Sorting lists of data ranges.
    Stream.of(timeDateRanges.values(), filterTimeDateRanges.values(), List.of(filterDateRanges))
        .flatMap(Collection::stream)
        .forEach(ranges -> ranges.sort(Comparator.comparing(DateRange::getStartDate)));

    removeDimensionOrFilter(PERIOD_DIM_ID);

    // Also extract dates from stage date QueryItems (stageId.EVENT_DATE, stageId.SCHEDULED_DATE)
    extractDatesFromStageDateItems();
  }

  private void addPeriodDates(List<PeriodDimension> periods) {
    for (PeriodDimension period : periods) {
      Date start = period.getStartDate();
      Date end = period.getEndDate();
      DateRange dateRange = new DateRange(start, end);

      // The "dateField" can be: SCHEDULED_DATE, INCIDENT_DATE, etc. See {@link
      // org.hisp.dhis.analytics.TimeField}
      boolean blankDateField = isBlank(period.getDateField());

      if (blankDateField) {
        // Needed because of some internal flows.
        setDates(start, end);
      } else {
        Optional<AnalyticsDateFilter> optDateFilter = AnalyticsDateFilter.of(period.getDateField());

        optDateFilter.ifPresent(
            dateFilter -> addDateRange(timeDateRanges, dateFilter.getTimeField(), dateRange));
      }
    }
  }

  /**
   * Collects the date ranges of period filters, which apply in "AND" with the period dimension.
   * Periods without a date field are collected in {@link #filterDateRanges}.
   */
  private void addFilterPeriodDates(List<PeriodDimension> periods) {
    for (PeriodDimension period : periods) {
      DateRange dateRange = new DateRange(period.getStartDate(), period.getEndDate());

      if (isBlank(period.getDateField())) {
        filterDateRanges.add(dateRange);
      } else {
        AnalyticsDateFilter.of(period.getDateField())
            .ifPresent(
                dateFilter ->
                    addDateRange(filterTimeDateRanges, dateFilter.getTimeField(), dateRange));
      }
    }
  }

  /** Copies the given date ranges, so the copy can be changed without affecting the original. */
  private static Map<TimeField, List<DateRange>> copyOf(
      Map<TimeField, List<DateRange>> dateRanges) {
    Map<TimeField, List<DateRange>> copy = new EnumMap<>(TimeField.class);
    dateRanges.forEach((timeField, ranges) -> copy.put(timeField, new ArrayList<>(ranges)));
    return copy;
  }

  private static void addDateRange(
      Map<TimeField, List<DateRange>> dateRanges, TimeField timeField, DateRange dateRange) {
    dateRanges.computeIfAbsent(timeField, key -> new ArrayList<>()).add(dateRange);
  }

  /**
   * Extracts start/end dates from stage-scoped date QueryItems (e.g., stageId.EVENT_DATE:201910 or
   * stageId.SCHEDULED_DATE:THIS_YEAR). These items store their period constraints as comparison
   * operator filters (GE, GT, LE, LT, EQ). This is needed for partition selection.
   */
  private void extractDatesFromStageDateItems() {
    for (QueryItem item : getItemsAndItemFilters()) {
      if (item.hasProgramStage() && isStageDateItem(item)) {
        Date start = null;
        Date end = null;

        for (QueryFilter filter : item.getFilters()) {
          Date filterDate = DateUtils.parseDate(filter.getFilter());
          if (filterDate != null) {
            switch (filter.getOperator()) {
              case GE, GT -> start = filterDate;
              case LE, LT -> end = filterDate;
              case EQ -> {
                start = filterDate;
                end = filterDate;
              }
              default -> {}
            }
          }
        }

        if (start != null || end != null) {
          setDates(start, end);
        }
      }
    }
  }

  /**
   * Returns the latest end date, including the end dates of stage date item filters. The dates are
   * resolved on a copy, so this object is left unchanged.
   */
  public Date getLatestEndDateIncludingStageDates() {
    EventQueryParams copy = new Builder(this).build();
    copy.extractDatesFromStageDateItems();
    return copy.getLatestEndDate();
  }

  /**
   * Checks if the QueryItem is a stage date item (EVENT_DATE or SCHEDULED_DATE).
   *
   * @param item the QueryItem to check
   * @return true if the item is a stage date item
   */
  private boolean isStageDateItem(QueryItem item) {
    String itemId = item.getItemId();
    return OCCURRED_DATE_COLUMN_NAME.equals(itemId) || SCHEDULED_DATE_COLUMN_NAME.equals(itemId);
  }

  /**
   * Ensures the older start date and the newer end date.
   *
   * @param start {@link Date}
   * @param end {@link Date}
   */
  private void setDates(Date start, Date end) {
    if (startDate == null || (start != null && start.before(startDate))) {
      startDate = start;
    }

    if (endDate == null || (end != null && end.after(endDate))) {
      endDate = end;
    }
  }

  /**
   * Indicates whether we should use start/end dates in SQL query instead of periods.
   *
   * @return true when multiple periods are set or has start/end dates
   */
  public boolean useStartEndDates() {
    return hasStartEndDate();
  }

  public boolean hasStageInValue() {
    return isNotBlank(requestValue) && requestValue.contains(DIMENSION_IDENTIFIER_SEP);
  }

  /**
   * Returns true if any query item is a stage-specific dimension identifier. This includes only the
   * special dimensions: stageUid.EVENT_DATE, stageUid.SCHEDULED_DATE, stageUid.EVENT_STATUS, and
   * stageUid.ou. Regular data elements with a stage prefix (e.g., stageUid.dataElementUid) are NOT
   * considered stage-specific dimension identifiers.
   */
  public boolean hasStageSpecificItem() {
    return getItemsAndItemFilters().stream()
        .anyMatch(item -> item.hasProgramStage() && isStageSpecificDimension(item));
  }

  /**
   * Returns the program stage of stage-prefixed items requested without items (e.g. {@code
   * stageUid.EVENT_STATUS} or {@code stageUid.dataElementUid}). Such items carry no filter, so no
   * per-item stage condition is rendered for them and the stage must be restricted at query level.
   * Stage-prefixed items in a single event query always share one stage.
   */
  public Optional<ProgramStage> getStageOfUnfilteredStageItems() {
    return getItemsAndItemFilters().stream()
        .filter(QueryItem::hasProgramStage)
        .filter(item -> !item.hasFilter())
        .map(QueryItem::getProgramStage)
        .findFirst();
  }

  /**
   * Returns true if the item is a stage-specific dimension identifier (EVENT_DATE, SCHEDULED_DATE,
   * ou, or EVENT_STATUS). These are special dimensions that can be prefixed with a program stage.
   */
  private boolean isStageSpecificDimension(QueryItem item) {
    String itemId = item.getItemId();
    return OCCURRED_DATE_COLUMN_NAME.equals(itemId)
        || SCHEDULED_DATE_COLUMN_NAME.equals(itemId)
        || OU_COLUMN_NAME.equals(itemId)
        || EVENT_STATUS_COLUMN_NAME.equals(itemId);
  }

  /**
   * Returns true if any query item is a stage-specific date dimension (EVENT_DATE or
   * SCHEDULED_DATE).
   */
  public boolean hasStageDateItem() {
    return getItemsAndItemFilters().stream()
        .anyMatch(item -> item.hasProgramStage() && isStageDateItem(item));
  }

  /**
   * Returns duplicate stage dimension identifiers (stageUid.itemId combinations). A duplicate
   * occurs when the same stage and identifier are used more than once. Items with different offsets
   * (e.g., stageUid[0].itemId vs stageUid[-1].itemId) are not considered duplicates.
   */
  public Set<String> getDuplicateStageDimensionIdentifiers() {
    Map<String, Long> counts =
        getItemsAndItemFilters().stream()
            .filter(QueryItem::hasProgramStage)
            .map(
                item -> {
                  String key = item.getProgramStage().getUid() + "." + item.getItemId();
                  // Include offset in key when explicitly set (not default)
                  if (item.hasRepeatableStageParams()
                      && !item.getRepeatableStageParams().isDefaultObject()) {
                    key += "." + item.getRepeatableStageParams().getIndex();
                  }
                  return key;
                })
            .collect(groupingBy(Function.identity(), counting()));

    return counts.entrySet().stream()
        .filter(e -> e.getValue() > 1)
        .map(Map.Entry::getKey)
        .collect(toSet());
  }

  /** Returns all distinct program stages from items that have a stage prefix. */
  public Set<ProgramStage> getDistinctStages() {
    return getItemsAndItemFilters().stream()
        .filter(QueryItem::hasProgramStage)
        .map(QueryItem::getProgramStage)
        .collect(toSet());
  }

  /**
   * Returns a list of query items which occur more than once, not including the first duplicate.
   */
  public List<QueryItem> getDuplicateQueryItems() {
    Set<QueryItem> dims = new HashSet<>();
    List<QueryItem> duplicates = new ArrayList<>();

    for (QueryItem dim : items) {
      if (!dims.add(dim)) {
        duplicates.add(dim);
      }
    }

    return duplicates;
  }

  /** Returns a list of items and item filters. */
  public List<QueryItem> getItemsAndItemFilters() {
    return ListUtils.union(items, itemFilters);
  }

  /** Get nameable objects part of items and item filters. */
  public Set<DimensionalItemObject> getDimensionalObjectItems() {
    Set<DimensionalItemObject> objects = new HashSet<>();

    for (QueryItem item : ListUtils.union(items, itemFilters)) {
      objects.add(item.getItem());
    }

    return objects;
  }

  /** Get legend sets part of items and item filters. */
  public Set<Legend> getItemLegends() {
    return getItemsAndItemFilters().stream()
        .filter(QueryItem::hasLegendSet)
        .map(i -> i.getLegendSet().getLegends())
        .flatMap(Set::stream)
        .collect(toSet());
  }

  /** Get options for option sets part of items and item filters. */
  public Set<Option> getItemOptions() {
    return getItemsAndItemFilters().stream()
        .filter(QueryItem::hasOptionSet)
        .map(q -> q.getOptionSet().getOptions())
        .flatMap(List::stream)
        .collect(toSet());
  }

  /**
   * Indicates whether the given time field is valid, i.e. whether it is either a fixed time field
   * or matches the identifier of an attribute or data element of date value type part of the query
   * program.
   */
  public boolean timeFieldIsValid() {
    if (timeField == null) {
      return true;
    }

    if (TimeField.fieldIsValid(timeField)) {
      return true;
    }

    if (program.getTrackedEntityAttributes().stream()
        .anyMatch(at -> at.getValueType().isDate() && timeField.equals(at.getUid()))) {
      return true;
    }

    if (program.getDataElements().stream()
        .anyMatch(de -> de.getValueType().isDate() && timeField.equals(de.getUid()))) {
      return true;
    }

    return false;
  }

  /**
   * Indicates whether the given organisation unit field is valid, i.e. whether it matches the
   * identifier of an attribute or data element of organisation unit value type part of the query
   * program.
   */
  public boolean orgUnitFieldIsValid() {
    if (orgUnitField.getType() != ATTRIBUTE) {
      return true;
    }

    if (program != null) {
      return validateProgramHasOrgUnitField(program);
    }

    if (isNotEmpty(itemProgramIndicators)) {
      // Fail validation if at least one program indicator is invalid.
      return itemProgramIndicators.stream()
          .allMatch(pi -> validateProgramHasOrgUnitField(pi.getProgram()));
    }

    return false;
  }

  private boolean validateProgramHasOrgUnitField(Program program) {
    String orgUnitColumn = orgUnitField.getField();

    if (program.getTrackedEntityAttributes().stream()
        .anyMatch(
            at -> at.getValueType().isOrganisationUnit() && orgUnitColumn.equals(at.getUid()))) {
      return true;
    }

    if (program.getDataElements().stream()
        .anyMatch(
            at -> at.getValueType().isOrganisationUnit() && orgUnitColumn.equals(at.getUid()))) {
      return true;
    }

    return false;
  }

  /** Gets enrollment statuses. */
  public Set<EnrollmentStatus> getEnrollmentStatus() {
    return enrollmentStatus;
  }

  /**
   * Removes items and item filters of type program indicators.
   *
   * <p>TODO add support for program indicators in aggregate event analytics and remove this method.
   */
  public EventQueryParams removeProgramIndicatorItems() {
    items = items.stream().filter(item -> !item.isProgramIndicator()).collect(Collectors.toList());
    itemFilters =
        itemFilters.stream()
            .filter(item -> !item.isProgramIndicator())
            .collect(Collectors.toList());
    return this;
  }

  /**
   * Returns the aggregation type for this query, first by looking at the aggregation type of the
   * query, second by looking at the aggregation type of the value dimension, third by returning
   * AVERAGE;
   */
  public AnalyticsAggregationType getAggregationTypeFallback() {
    if (hasAggregationType()) {
      return aggregationType;
    } else if (hasValueDimension() && value.getDimensionalObject().getAggregationType() != null) {
      return AnalyticsAggregationType.fromAggregationType(
          value.getDimensionalObject().getAggregationType());
    }

    return AnalyticsAggregationType.AVERAGE;
  }

  /**
   * Indicates whether this object is of the given aggregation type. Based on
   * getAggregationTypeFallback
   */
  @Override
  public boolean isAggregationType(AggregationType type) {
    AnalyticsAggregationType typeFallback = getAggregationTypeFallback();

    return typeFallback != null && type.equals(typeFallback.getAggregationType());
  }

  /** Indicates whether this query is of the given organisation unit mode. */
  public boolean isOrganisationUnitMode(OrganisationUnitSelectionMode mode) {
    return organisationUnitMode != null && organisationUnitMode == mode;
  }

  /** Indicates whether any items or item filters are present. */
  public boolean hasItemsOrItemFilters() {
    return !items.isEmpty() || !itemFilters.isEmpty();
  }

  /** Returns true if a program indicator exists with non-default analytics period boundaries. */
  public boolean hasNonDefaultBoundaries() {
    return hasProgramIndicatorDimension() && getProgramIndicator().hasNonDefaultBoundaries();
  }

  public boolean hasAnalyticsVariables() {
    return hasProgramIndicatorDimension() && getProgramIndicator().hasAnalyticsVariables();
  }

  public boolean hasOption() {
    return option != null;
  }

  public boolean hasValue() {
    return value != null && value.getDimensionalObject() != null;
  }

  public boolean hasPiDisagInfo() {
    return piDisagInfo != null;
  }

  public boolean hasFirstOrLastStagePeriod() {
    return firstOrLastStagePeriod != null;
  }

  public boolean isPiDisagDimension(String dimension) {
    return hasPiDisagInfo() && piDisagInfo.isPiDisagDimension(dimension);
  }

  public boolean useIndividualQuery() {
    return this.hasAnalyticsVariables() || this.hasNonDefaultBoundaries();
  }

  public Set<OrganisationUnit> getOrganisationUnitChildren() {
    Set<OrganisationUnit> children = new HashSet<>();

    for (DimensionalItemObject object : getAllDimensionOrFilterItems(ORGUNIT_DIM_ID)) {
      OrganisationUnit unit = (OrganisationUnit) object;
      children.addAll(unit.getChildren());
    }

    return children;
  }

  @Override
  public boolean hasOrganisationUnits() {
    if (super.hasOrganisationUnits()) {
      return true;
    }

    return getItemsAndItemFilters().stream()
        .anyMatch(item -> item.hasProgramStage() && OU_COLUMN_NAME.equals(item.getItemId()));
  }

  public boolean isSorting() {
    return (asc != null && !asc.isEmpty()) || (desc != null && !desc.isEmpty());
  }

  public boolean isPaging() {
    return paging && (page != null || pageSize != null);
  }

  public boolean isTotalPages() {
    return totalPages;
  }

  public int getPageWithDefault() {
    return page != null && page > 0 ? page : 1;
  }

  public int getPageSizeWithDefault() {
    return pageSize != null && pageSize >= 0 ? pageSize : 50;
  }

  public int getOffset() {
    return (getPageWithDefault() - 1) * getPageSizeWithDefault();
  }

  public boolean hasSortOrder() {
    return sortOrder != null;
  }

  public boolean hasLimit() {
    return limit != null && limit > 0;
  }

  public boolean hasEventStatus() {
    return isNotEmpty(getEventStatus());
  }

  public boolean hasTimeDateRanges() {
    return MapUtils.isNotEmpty(getTimeDateRanges());
  }

  /** Returns true if period filters must be applied in "AND" with the period dimension. */
  public boolean hasFilterDateRanges() {
    return MapUtils.isNotEmpty(filterTimeDateRanges) || isNotEmpty(filterDateRanges);
  }

  public Map<TimeField, List<DateRange>> getTimeDateRanges(Set<TimeField> timeFields) {
    return selectDateRanges(getTimeDateRanges(), timeFields);
  }

  public Map<TimeField, List<DateRange>> getFilterTimeDateRanges(Set<TimeField> timeFields) {
    return selectDateRanges(filterTimeDateRanges, timeFields);
  }

  private static Map<TimeField, List<DateRange>> selectDateRanges(
      Map<TimeField, List<DateRange>> dateRanges, Set<TimeField> timeFields) {
    Map<TimeField, List<DateRange>> matchingRanges = new EnumMap<>(TimeField.class);

    timeFields.forEach(
        timeField -> {
          List<DateRange> ranges = dateRanges.get(timeField);
          if (ranges != null && !ranges.isEmpty()) {
            matchingRanges.put(timeField, List.copyOf(ranges));
          }
        });

    return matchingRanges;
  }

  /** Returns true if multiple time dimensions are active (have date ranges or constraints). */
  public boolean hasMultipleTimeDimensions() {
    return getActiveTimeDimensions().size() > 1;
  }

  /**
   * Returns the set of time dimensions that are actively used in this query. A time dimension is
   * considered active if it has date ranges defined.
   */
  public Set<TimeField> getActiveTimeDimensions() {
    return timeDateRanges.keySet();
  }

  /** Returns true if the specified time dimension is active in this query. */
  public boolean hasActiveTimeDimension(TimeField timeField) {
    return timeDateRanges.containsKey(timeField) && isNotEmpty(timeDateRanges.get(timeField));
  }

  /**
   * Returns a new EventQueryParams containing only the specified time dimension, removing all other
   * time dimensions. Used for query splitting.
   */
  public EventQueryParams withSingleTimeDimension(TimeField timeField) {
    EventQueryParams params = new EventQueryParams.Builder(this).build();

    // Clear all time dimensions except the specified one
    Map<TimeField, List<DateRange>> singleTimeDimension = new EnumMap<>(TimeField.class);
    if (timeDateRanges.containsKey(timeField)) {
      singleTimeDimension.put(timeField, timeDateRanges.get(timeField));
    }
    params.timeDateRanges = singleTimeDimension;

    // Set the legacy timeField for backward compatibility
    params.timeField = timeField.name();

    return params;
  }

  /** Returns the number of active time dimensions in this query. */
  public int getActiveTimeDimensionCount() {
    return getActiveTimeDimensions().size();
  }

  /**
   * Checks if a value dimension exists.
   *
   * @return true if a value dimension exists, false if not.
   */
  public boolean hasValueDimension() {
    return value != null && value.getDimensionalObject() != null;
  }

  /**
   * Checks if a value dimension with a numeric value type exists.
   *
   * @return true if a value dimension with a numeric value type exists, false if not.
   */
  public boolean hasNumericValueDimension() {
    return hasValueDimension()
        && value.getDimensionalObject() instanceof ValueTypedDimensionalItemObject
        && ((ValueTypedDimensionalItemObject) value.getDimensionalObject())
            .getValueType()
            .isNumeric();
  }

  /**
   * Checks if a value dimension with a boolean value type exists.
   *
   * @return true if a value dimension with a boolean value type exists, false if not.
   */
  public boolean hasBooleanValueDimension() {
    return hasValueDimension()
        && value.getDimensionalObject() instanceof ValueTypedDimensionalItemObject
        && ((ValueTypedDimensionalItemObject) value.getDimensionalObject())
            .getValueType()
            .isBoolean();
  }

  /**
   * Checks if a value dimension with a text value type exists.
   *
   * @return true if a value dimension with a text value type exists, false if not.
   */
  public boolean hasTextValueDimension() {
    return hasValueDimension()
        && value.getDimensionalObject() instanceof ValueTypedDimensionalItemObject
        && ((ValueTypedDimensionalItemObject) value.getDimensionalObject()).getValueType().isText();
  }

  /**
   * Checks if a value dimension with a date value type exists.
   *
   * @return true if a value dimension with a date value type exists, false if not.
   */
  public boolean hasDateValueDimension() {
    return hasValueDimension()
        && value.getDimensionalObject() instanceof ValueTypedDimensionalItemObject
        && ((ValueTypedDimensionalItemObject) value.getDimensionalObject()).getValueType().isDate();
  }

  @Override
  public boolean hasProgramIndicatorDimension() {
    return programIndicator != null;
  }

  public boolean hasEventProgramIndicatorDimension() {
    return programIndicator != null
        && AnalyticsType.EVENT.equals(programIndicator.getAnalyticsType());
  }

  public boolean hasEnrollmentProgramIndicatorDimension() {
    return programIndicator != null
        && AnalyticsType.ENROLLMENT.equals(programIndicator.getAnalyticsType());
  }

  /**
   * Indicates whether the EventQueryParams has exactly one Period dimension.
   *
   * @return true when exactly one Period dimension exists.
   */
  public boolean hasSinglePeriod() {
    return getPeriods().size() == 1;
  }

  /**
   * Indicates whether the EventQueryParams has Period filters.
   *
   * @return true when any Period filters exists.
   */
  public boolean hasFilterPeriods() {
    return isNotEmpty(getFilterPeriods());
  }

  /**
   * Verifies whether there is an org. unit filter associated with a query item.
   *
   * @return true if the org. unit filter is present, false otherwise.
   */
  public boolean hasOrgUnitFilterInItem() {
    Set<QueryItem> itemsSet =
        Stream.concat(getItems().stream(), getItemFilters().stream())
            .filter(QueryItem::hasFilter)
            .filter(item -> item.getValueType() == ORGANISATION_UNIT)
            .collect(toSet());

    return isNotEmpty(itemsSet);
  }

  public boolean hasHeaders() {
    return isNotEmpty(getHeaders());
  }

  /**
   * Indicates whether the program of this query requires registration of tracked entity instances.
   */
  public boolean isProgramRegistration() {
    return program != null && program.isRegistration();
  }

  public boolean hasClusterSize() {
    return clusterSize != null;
  }

  public boolean hasEnrollmentStatuses() {
    return isNotEmpty(enrollmentStatus);
  }

  public boolean hasBbox() {
    return bbox != null && !bbox.isEmpty();
  }

  public boolean hasDataIdScheme() {
    return dataIdScheme != null;
  }

  public boolean hasEnrollmentOuDimension() {
    return isNotEmpty(enrollmentOuDimensionItems);
  }

  /**
   * Returns true if the category dimension with the given uid was added as a filter by a user
   * security constraint, rather than requested by the client.
   *
   * @param dimension the dimension uid.
   */
  public boolean isCategoryConstraintDimension(String dimension) {
    return categoryConstraintDimensions.contains(dimension);
  }

  /** Returns true if REGISTRATION_OU was named as a dimension, with or without items. */
  public boolean hasRegistrationOuDimension() {
    return registrationOuDimensionRequested;
  }

  public boolean hasRegistrationOuFilter() {
    return isNotEmpty(registrationOuFilterItems);
  }

  /** Returns true if REGISTRATION_OU was named at all, as a dimension or as a filter. */
  public boolean hasRegistrationOu() {
    return hasRegistrationOuDimension() || hasRegistrationOuFilter();
  }

  /**
   * Returns true if the REGISTRATION_OU dimension carries org units, which is the condition for the
   * aggregate disaggregation column to exist. A dimension named without org units projects the
   * query output columns but has nothing to group by.
   */
  public boolean hasRegistrationOuAggregateColumn() {
    return isNotEmpty(registrationOuDimensionItems);
  }

  /**
   * Returns true if REGISTRATION_OU restricts the query, i.e. carries org units as a dimension or
   * as a filter. A dimension named without items does not restrict anything and so does not count
   * as an organisation unit condition.
   */
  public boolean hasRegistrationOuRestriction() {
    return isNotEmpty(registrationOuDimensionItems) || isNotEmpty(registrationOuFilterItems);
  }

  public List<OrganisationUnit> getRegistrationOuDimensionItems() {
    return registrationOuDimensionItems;
  }

  public List<OrganisationUnit> getRegistrationOuFilterItems() {
    return registrationOuFilterItems;
  }

  /** Returns the REGISTRATION_OU org units from both the dimension and the filter. */
  public List<OrganisationUnit> getAllRegistrationOuItems() {
    return ListUtils.union(registrationOuDimensionItems, registrationOuFilterItems);
  }

  public boolean hasEnrollmentOuFilter() {
    return isNotEmpty(enrollmentOuFilterItems);
  }

  public boolean hasEnrollmentOu() {
    return hasEnrollmentOuDimension() || hasEnrollmentOuFilter();
  }

  /** Returns the first sort item that reads an enrollment org unit column, if any. */
  public Optional<String> getEnrollmentOuSortColumn() {
    return Stream.concat(asc.stream(), desc.stream())
        .map(QueryItem::getItemId)
        .filter(TrackerOrgUnitDimension.ENROLLMENT_OU.outputColumns()::contains)
        .findFirst();
  }

  public List<OrganisationUnit> getEnrollmentOuDimensionItems() {
    return enrollmentOuDimensionItems;
  }

  public List<OrganisationUnit> getEnrollmentOuFilterItems() {
    return enrollmentOuFilterItems;
  }

  /** Returns all enrollment OU items from both dimension and filter. */
  public List<OrganisationUnit> getAllEnrollmentOuItems() {
    return ListUtils.union(enrollmentOuDimensionItems, enrollmentOuFilterItems);
  }

  /**
   * Returns a negative integer in case of ascending sort order, a positive in case of descending
   * sort order and 0 in case of no sort order.
   */
  public int getSortOrderAsInt() {
    if (ASC == sortOrder) {
      return -1;
    }

    return DESC == sortOrder ? 1 : 0;
  }

  /** Returns true when the request is incoming from analytics enrollments/aggregate end point. */
  public boolean isAggregatedEnrollments() {
    return endpointAction == EndpointAction.AGGREGATE && endpointItem == ENROLLMENT;
  }

  /** Returns true when the request is incoming from analytics events/aggregate end point. */
  public boolean isAggregatedEvents() {
    return endpointAction == AGGREGATE && endpointItem == EndpointItem.EVENT;
  }

  @Override
  public String toString() {
    return MoreObjects.toStringHelper(this)
        .add("Program", program)
        .add("Stage", programStage)
        .add("Start date", startDate)
        .add("End date", endDate)
        .add("Items", items)
        .add("Item filters", itemFilters)
        .add("Value", value)
        .add("Item program indicators", itemProgramIndicators)
        .add("Program indicator", programIndicator)
        .add("Option", option)
        .add("Aggregation type", aggregationType)
        .add("Dimensions", dimensions)
        .add("Filters", filters)
        .toString();
  }

  // -------------------------------------------------------------------------
  // Get methods
  // -------------------------------------------------------------------------

  public List<QueryItem> getItems() {
    return items;
  }

  public List<QueryItem> getItemFilters() {
    return itemFilters;
  }

  public Set<String> getHeaders() {
    return headers;
  }

  public Value getValue() {
    return value;
  }

  public String getRequestValue() {
    return requestValue;
  }

  public ProgramStage getValueProgramStage() {
    return valueProgramStage;
  }

  public boolean hasValueProgramStage() {
    return valueProgramStage != null;
  }

  public List<ProgramIndicator> getItemProgramIndicators() {
    return itemProgramIndicators;
  }

  public ProgramIndicator getProgramIndicator() {
    return programIndicator;
  }

  public Option getOption() {
    return option;
  }

  public List<QueryItem> getAsc() {
    return asc;
  }

  @Override
  public List<DimensionalObject> getDimensions() {
    return dimensions;
  }

  public List<QueryItem> getDesc() {
    return desc;
  }

  public OrganisationUnitSelectionMode getOrganisationUnitMode() {
    return organisationUnitMode;
  }

  public Integer getPage() {
    return page;
  }

  public Integer getPageSize() {
    return pageSize;
  }

  public boolean getPaging() {
    return paging;
  }

  public SortOrder getSortOrder() {
    return sortOrder;
  }

  public Integer getLimit() {
    return limit;
  }

  public EventOutputType getOutputType() {
    return outputType;
  }

  @Override
  public IdScheme getOutputIdScheme() {
    return outputIdScheme;
  }

  public Set<EventStatus> getEventStatus() {
    return eventStatus;
  }

  public boolean isCollapseDataDimensions() {
    return collapseDataDimensions;
  }

  public boolean isCoordinatesOnly() {
    return coordinatesOnly;
  }

  public boolean isGeometryOnly() {
    return geometryOnly;
  }

  public boolean isAggregateData() {
    return aggregateData;
  }

  public boolean isComingFromQuery() {
    return endpointAction == QUERY;
  }

  public boolean isEnrollmentAggregateQuery() {
    return endpointAction == AGGREGATE && endpointItem == ENROLLMENT;
  }

  public Long getClusterSize() {
    return clusterSize;
  }

  public List<String> getCoordinateFields() {
    return coordinateFields;
  }

  public List<GeometrySource> getGeometrySources() {
    return geometrySources;
  }

  public boolean hasGeometrySources() {
    return isNotEmpty(geometrySources);
  }

  public String getBbox() {
    return bbox;
  }

  public boolean isIncludeClusterPoints() {
    return includeClusterPoints;
  }

  @Override
  public boolean isIncludeMetadataDetails() {
    return includeMetadataDetails;
  }

  public IdScheme getDataIdScheme() {
    return dataIdScheme;
  }

  public boolean isRowContext() {
    return rowContext;
  }

  public PiDisagInfo getPiDisagInfo() {
    return piDisagInfo;
  }

  // -------------------------------------------------------------------------
  // Builder of immutable instances
  // -------------------------------------------------------------------------

  /** Builder for {@link DataQueryParams} instances. */
  public static class Builder implements QueryParamsBuilder {
    private EventQueryParams params;

    public Builder() {
      this.params = new EventQueryParams();
    }

    public Builder(DataQueryParams dataQueryParams) {
      EventQueryParams eventQueryParams = EventQueryParams.fromDataQueryParams(dataQueryParams);

      this.params = eventQueryParams.instance();
    }

    public Builder(EventQueryParams params) {
      this.params = params.instance();
    }

    public Builder withProgram(Program program) {
      this.params.program = program;
      return this;
    }

    public Builder withProgramStage(ProgramStage programStage) {
      this.params.programStage = programStage;
      return this;
    }

    public Builder withStartDate(Date startDate) {
      this.params.startDate = startDate;
      return this;
    }

    public Builder withEndDate(Date endDate) {
      this.params.endDate = endDate;
      return this;
    }

    public Builder withPeriods(List<? extends DimensionalItemObject> periods, String periodType) {
      return withPeriods(periods, periodType, null);
    }

    /**
     * Sets the period dimension with the given display name, which is used as the period header
     * label.
     */
    public Builder withPeriods(
        List<? extends DimensionalItemObject> periods,
        String periodType,
        String dimensionDisplayName) {
      this.params.setDimensionOptions(
          PERIOD_DIM_ID,
          DimensionType.PERIOD,
          periodType.toLowerCase(),
          dimensionDisplayName,
          asList(periods));
      this.params.periodType = periodType;
      return this;
    }

    @Override
    public Builder addDimension(DimensionalObject dimension) {
      this.params.addDimension(dimension);
      return this;
    }

    public Builder removeDimension(String dimension) {
      this.params.dimensions.remove(new BaseDimensionalObject(dimension));
      return this;
    }

    @Override
    public Builder removeDimensionOrFilter(String dimension) {
      this.params.dimensions.remove(new BaseDimensionalObject(dimension));
      this.params.filters.remove(new BaseDimensionalObject(dimension));
      return this;
    }

    public Builder withOrganisationUnits(List<? extends DimensionalItemObject> organisationUnits) {
      this.params.setDimensionOptions(
          ORGUNIT_DIM_ID, DimensionType.ORGANISATION_UNIT, null, asList(organisationUnits));
      return this;
    }

    @Override
    public Builder addFilter(DimensionalObject filter) {
      this.params.addFilter(filter);
      return this;
    }

    public Builder withHeaders(Set<String> headers) {
      if (isNotEmpty(headers)) {
        this.params.headers.addAll(headers);
      }

      return this;
    }

    public Builder addItem(QueryItem item) {
      this.params.items.add(item);
      return this;
    }

    public Builder removeItems() {
      this.params.items.clear();
      return this;
    }

    public Builder removeItemFilters() {
      this.params.itemFilters.clear();
      return this;
    }

    public Builder addItemFilter(QueryItem item) {
      this.params.itemFilters.add(item);
      return this;
    }

    public Builder addItemProgramIndicator(ProgramIndicator programIndicator) {
      this.params.itemProgramIndicators.add(programIndicator);
      return this;
    }

    public Builder removeItemProgramIndicators() {
      this.params.itemProgramIndicators.clear();
      return this;
    }

    public Builder withValue(Value value) {
      this.params.value = value;
      return this;
    }

    public Builder withRequestValue(String requestValue) {
      this.params.requestValue = requestValue;
      return this;
    }

    public Builder withValueProgramStage(ProgramStage valueProgramStage) {
      this.params.valueProgramStage = valueProgramStage;
      return this;
    }

    public Builder withProgramIndicator(ProgramIndicator programIndicator) {
      this.params.programIndicator = programIndicator;
      return this;
    }

    public Builder withOption(Option option) {
      this.params.option = option;
      return this;
    }

    public Builder withOrganisationUnitMode(OrganisationUnitSelectionMode organisationUnitMode) {
      this.params.organisationUnitMode = organisationUnitMode;
      return this;
    }

    public Builder withSkipMeta(boolean skipMeta) {
      this.params.skipMeta = skipMeta;
      return this;
    }

    public Builder withSkipData(boolean skipData) {
      this.params.skipData = skipData;
      return this;
    }

    public Builder withCompletedOnly(boolean completedOnly) {
      this.params.completedOnly = completedOnly;
      return this;
    }

    public Builder withHierarchyMeta(boolean hierarchyMeta) {
      this.params.hierarchyMeta = hierarchyMeta;
      return this;
    }

    public Builder withCoordinatesOnly(boolean coordinatesOnly) {
      this.params.coordinatesOnly = coordinatesOnly;
      return this;
    }

    public Builder withGeometryOnly(boolean geometryOnly) {
      this.params.geometryOnly = geometryOnly;
      return this;
    }

    public Builder withDisplayProperty(DisplayProperty displayProperty) {
      this.params.displayProperty = displayProperty;
      return this;
    }

    public Builder withPage(Integer page) {
      this.params.page = page;
      return this;
    }

    public Builder withPageSize(Integer pageSize) {
      this.params.pageSize = pageSize;
      return this;
    }

    public Builder withPaging(boolean paging) {
      this.params.paging = paging;
      return this;
    }

    public Builder withTotalPages(boolean totalPages) {
      this.params.totalPages = totalPages;
      return this;
    }

    public Builder withPartitions(Partitions partitions) {
      this.params.partitions = partitions;
      return this;
    }

    public Builder withTableName(String tableName) {
      this.params.tableName = tableName;
      return this;
    }

    public Builder addAscSortItem(QueryItem sortItem) {
      this.params.asc.add(sortItem);
      return this;
    }

    public Builder addDescSortItem(QueryItem sortItem) {
      this.params.desc.add(sortItem);
      return this;
    }

    public Builder withAggregationType(AnalyticsAggregationType aggregationType) {
      this.params.aggregationType = aggregationType;
      return this;
    }

    public Builder withSkipRounding(boolean skipRounding) {
      this.params.skipRounding = skipRounding;
      return this;
    }

    public Builder withShowHierarchy(boolean showHierarchy) {
      this.params.showHierarchy = showHierarchy;
      return this;
    }

    public Builder withSortOrder(SortOrder sortOrder) {
      this.params.sortOrder = sortOrder;
      return this;
    }

    public Builder withLimit(Integer limit) {
      this.params.limit = limit;
      return this;
    }

    public Builder withOutputType(EventOutputType outputType) {
      this.params.outputType = outputType;
      return this;
    }

    public Builder withEventStatuses(Set<EventStatus> eventStatuses) {
      if (isNotEmpty(eventStatuses)) {
        this.params.eventStatus.addAll(eventStatuses);
      }

      return this;
    }

    public Builder withCollapseDataDimensions(boolean collapseDataDimensions) {
      this.params.collapseDataDimensions = collapseDataDimensions;
      return this;
    }

    public Builder withAggregateData(boolean aggregateData) {
      this.params.aggregateData = aggregateData;
      return this;
    }

    public Builder withTimeField(String timeField) {
      this.params.timeField = timeField;
      return this;
    }

    public Builder withOrgUnitField(OrgUnitField orgUnitField) {
      this.params.orgUnitField = orgUnitField;
      return this;
    }

    public Builder withUserOrganisationUnitsCriteria(String userOrganisationUnitsCriteria) {

      this.params.userOrganisationUnitsCriteria =
          OrganisationUnitCriteriaUtils.getAnalyticsMetaDataKeys(userOrganisationUnitsCriteria);
      return this;
    }

    public Builder withClusterSize(Long clusterSize) {
      this.params.clusterSize = clusterSize;
      return this;
    }

    public Builder withCoordinateFields(List<String> coordinateFields) {
      this.params.coordinateFields = coordinateFields;
      return this;
    }

    public Builder withGeometrySources(List<GeometrySource> geometrySources) {
      this.params.geometrySources = geometrySources == null ? List.of() : geometrySources;
      return this;
    }

    public Builder withBbox(String bbox) {
      this.params.bbox = bbox;
      return this;
    }

    public Builder withIncludeClusterPoints(boolean includeClusterPoints) {
      this.params.includeClusterPoints = includeClusterPoints;
      return this;
    }

    public Builder withEnrollmentStatuses(Set<EnrollmentStatus> enrollmentStatuses) {
      if (isNotEmpty(enrollmentStatuses)) {
        this.params.enrollmentStatus.addAll(enrollmentStatuses);
      }

      return this;
    }

    public Builder withStartEndDatesForPeriods() {
      this.params.replacePeriodsWithDates();
      return this;
    }

    public Builder withFirstOrLastStagePeriod(QueryItem dateItem, PeriodDimension period) {
      this.params.firstOrLastStagePeriod = new FirstOrLastStagePeriod(dateItem, period);
      return this;
    }

    public Builder withoutTimeDateRanges(Set<TimeField> timeFields) {
      if (timeFields != null) {
        timeFields.forEach(this.params.getTimeDateRanges()::remove);
        timeFields.forEach(this.params.filterTimeDateRanges::remove);
      }
      return this;
    }

    public Builder withLocale(Locale locale) {
      this.params.locale = locale;
      return this;
    }

    public Builder withIncludeMetadataDetails(boolean includeMetadataDetails) {
      this.params.includeMetadataDetails = includeMetadataDetails;
      return this;
    }

    public Builder withDataIdScheme(IdScheme dataIdScheme) {
      this.params.dataIdScheme = dataIdScheme;
      return this;
    }

    public Builder withOutputIdScheme(IdScheme outputIdScheme) {
      this.params.outputIdScheme = outputIdScheme;
      return this;
    }

    public Builder withAnalyzeOrderId() {
      this.params.explainOrderId = UUID.randomUUID().toString();
      return this;
    }

    public void withSkipPartitioning(boolean skipPartitioning) {
      this.params.skipPartitioning = skipPartitioning;
    }

    public Builder withEnhancedConditions(boolean enhancedConditions) {
      this.params.enhancedCondition = enhancedConditions;
      return this;
    }

    public EventQueryParams build() {
      return params;
    }

    public Builder withEndpointItem(EndpointItem endpointItem) {
      this.params.endpointItem = endpointItem;
      return this;
    }

    public Builder withEndpointAction(EndpointAction endpointAction) {
      this.params.endpointAction = endpointAction;
      return this;
    }

    public Builder withRowContext(boolean rowContext) {
      this.params.rowContext = rowContext;
      return this;
    }

    public Builder withMultipleQueries(boolean multipleQueries) {
      this.params.multipleQueries = multipleQueries;
      return this;
    }

    public Builder withUserOrgUnits(List<OrganisationUnit> userOrgUnits) {
      this.params.userOrgUnits = userOrgUnits;
      return this;
    }

    public Builder withPiDisagInfo(PiDisagInfo piDisagInfo) {
      this.params.piDisagInfo = piDisagInfo;
      return this;
    }

    public Builder withEnrollmentOuDimension(List<OrganisationUnit> items) {
      this.params.enrollmentOuDimensionItems = new ArrayList<>(items);
      return this;
    }

    public Builder withEnrollmentOuFilter(List<OrganisationUnit> items) {
      this.params.enrollmentOuFilterItems = new ArrayList<>(items);
      return this;
    }

    public Builder withRegistrationOuDimension(List<OrganisationUnit> items) {
      this.params.registrationOuDimensionItems = new ArrayList<>(items);
      this.params.registrationOuDimensionRequested = true;
      return this;
    }

    /**
     * Marks the category dimension with the given uid as added by a user security constraint.
     *
     * @param dimension the dimension uid.
     */
    public Builder addCategoryConstraintDimension(String dimension) {
      this.params.categoryConstraintDimensions.add(dimension);
      return this;
    }

    public Builder withRegistrationOuFilter(List<OrganisationUnit> items) {
      this.params.registrationOuFilterItems = new ArrayList<>(items);
      return this;
    }

    public void addMeasureCriteria(MeasureFilter filter, Double value) {
      this.params.measureCriteria.put(filter, value);
    }
  }
}
