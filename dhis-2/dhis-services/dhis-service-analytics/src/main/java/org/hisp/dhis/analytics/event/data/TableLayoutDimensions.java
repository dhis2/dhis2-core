/*
 * Copyright (c) 2004-2024, University of Oslo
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

import static org.apache.commons.lang3.StringUtils.defaultIfEmpty;
import static org.hisp.dhis.analytics.AnalyticsMetaDataKey.DIMENSIONS;
import static org.hisp.dhis.analytics.AnalyticsMetaDataKey.ITEMS;
import static org.hisp.dhis.analytics.event.data.PeriodDimensionSplitter.toDateFieldKey;
import static org.hisp.dhis.analytics.tracker.ResponseHelper.getItemDisplayProperty;
import static org.hisp.dhis.analytics.tracker.ResponseHelper.getItemUid;
import static org.hisp.dhis.common.DimensionConstants.CATEGORYOPTIONCOMBO_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.DATA_X_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.PERIOD_DIM_ID;
import static org.hisp.dhis.common.ValueType.BOOLEAN;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.annotation.CheckForNull;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hisp.dhis.analytics.EventAnalyticsDimensionalItem;
import org.hisp.dhis.analytics.event.EventQueryParams;
import org.hisp.dhis.analytics.event.data.ou.TrackerOrgUnitDimension;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.common.MetadataItem;
import org.hisp.dhis.common.QueryItem;
import org.hisp.dhis.common.ValueTypedDimensionalItemObject;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.legend.Legend;
import org.hisp.dhis.option.Option;
import org.hisp.dhis.option.OptionSet;
import org.hisp.dhis.period.PeriodDimension;

/**
 * Resolves the keys of the rows and columns parameters of an event table layout to the items they
 * show, e.g. the org units of {@code ou} or the periods of {@code stageUid.EVENT_DATE}.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class TableLayoutDimensions {

  private static final Map<String, String> COLUMN_NAMES =
      Map.of(
          DATA_X_DIM_ID, "data",
          CATEGORYOPTIONCOMBO_DIM_ID, "categoryoptioncombo",
          PERIOD_DIM_ID, "period",
          ORGUNIT_DIM_ID, "organisationunit");

  private static final Option OPT_TRUE = new Option("Yes", "1");

  private static final Option OPT_FALSE = new Option("No", "0");

  /**
   * How one key of the rows or columns parameter is shown in a table layout.
   *
   * @param items the items of the key, one table row or column each.
   * @param headerName the name of the key in the grid headers and the metadata.
   * @param columnPrefix the text put before each item in a column header, or null for none.
   * @param rowHeaderColumn the column name of the row header when the key is in the rows.
   * @param optionSet the option set of the grid column of the key, or null for none.
   */
  record LayoutDimension(
      List<EventAnalyticsDimensionalItem> items,
      String headerName,
      @CheckForNull String columnPrefix,
      String rowHeaderColumn,
      @CheckForNull OptionSet optionSet) {}

  /**
   * Resolves a key of the rows or columns parameter to the items it shows in the table layout.
   *
   * @param grid the normalized {@link Grid}, with its metadata.
   * @param params the {@link EventQueryParams}.
   * @param key the key, as given in the rows or columns parameter.
   * @param unknownKeyError the error to throw when the key is not part of the request.
   * @return the {@link LayoutDimension} of the key.
   * @throws IllegalQueryException if the key is not part of the request.
   */
  static LayoutDimension getLayoutDimension(
      Grid grid, EventQueryParams params, String key, ErrorCode unknownKeyError) {
    Optional<TrackerOrgUnitDimension> trackerOrgUnitDimension =
        TrackerOrgUnitDimension.fromUidHeader(key);

    if (trackerOrgUnitDimension.isPresent()) {
      List<EventAnalyticsDimensionalItem> items =
          trackerOrgUnitDimension.get().dimensionItems(params).stream()
              .map(ou -> new EventAnalyticsDimensionalItem(ou, key))
              .toList();
      return new LayoutDimension(items, key, key, key, null);
    }

    Optional<QueryItem> queryItem = getQueryItem(params, key);

    if (queryItem.isPresent()) {
      return getQueryItemLayoutDimension(grid, params, key, queryItem.get());
    }

    if (hasDimension(params, key)) {
      boolean bareItems = ORGUNIT_DIM_ID.equals(key) || PERIOD_DIM_ID.equals(key);
      return new LayoutDimension(
          params.getEventReportDimensionalItemArrayExploded(key),
          key,
          bareItems ? null : key,
          defaultIfEmpty(COLUMN_NAMES.get(key), key),
          null);
    }

    List<DimensionalItemObject> dateFieldPeriods = getDateFieldPeriods(params, key);

    if (!dateFieldPeriods.isEmpty()) {
      List<EventAnalyticsDimensionalItem> items =
          dateFieldPeriods.stream()
              .map(period -> new EventAnalyticsDimensionalItem(period, key))
              .toList();
      return new LayoutDimension(
          items, toDateFieldKey(key), null, COLUMN_NAMES.get(PERIOD_DIM_ID), null);
    }

    throw new IllegalQueryException(unknownKeyError, key);
  }

  /**
   * Returns the query item that the given key of the rows or columns parameter refers to. A stage
   * date, org unit or status is referred to by its dimension, e.g. {@code stageUid.EVENT_DATE},
   * while its grid header is {@code stageUid.eventdate}.
   */
  private static Optional<QueryItem> getQueryItem(EventQueryParams params, String key) {
    return params.getItems().stream()
        .filter(
            item ->
                key.equals(
                    item.hasCustomHeader() ? item.getCustomHeader().key() : getItemUid(item)))
        .findFirst();
  }

  /**
   * Indicates whether the request has a dimension with exactly the given identifier. A stage
   * prefixed key such as {@code stageUid.ou} does not match the {@code ou} dimension.
   */
  private static boolean hasDimension(EventQueryParams params, String key) {
    return params.getDimensions().stream().anyMatch(d -> key.equals(d.getDimension()));
  }

  /**
   * Returns the periods of the request that use the given date field, e.g. {@code EVENT_DATE}. A
   * date dimension without a stage prefix is part of the period dimension.
   */
  private static List<DimensionalItemObject> getDateFieldPeriods(
      EventQueryParams params, String dateField) {
    return params.getDimensionOptions(PERIOD_DIM_ID).stream()
        .filter(
            item ->
                item instanceof PeriodDimension period && dateField.equals(period.getDateField()))
        .toList();
  }

  /**
   * Resolves a query item to the items it shows in the table layout. A data element or attribute
   * shows its options, booleans or legends. A stage date, org unit or status shows the items listed
   * by the response metadata.
   */
  private static LayoutDimension getQueryItemLayoutDimension(
      Grid grid, EventQueryParams params, String key, QueryItem item) {
    String headerName = getItemUid(item);

    if (!item.hasCustomHeader()
        && item.getItem() instanceof ValueTypedDimensionalItemObject valueItem) {
      return getValueItemLayoutDimension(
          grid, params, key, headerName, valueItem, item.getOptionSet());
    }

    List<EventAnalyticsDimensionalItem> items = getListedItems(grid, key, headerName);
    boolean bareItems = item.getValueType().isOrganisationUnit() || item.getValueType().isDate();
    String columnPrefix =
        bareItems ? null : getItemDisplayProperty(item, params.getDisplayProperty());

    return new LayoutDimension(items, headerName, columnPrefix, key, item.getOptionSet());
  }

  /**
   * Resolves a data element or attribute to its options, booleans or legends. Each column header
   * starts with the name of the data element or attribute.
   */
  private static LayoutDimension getValueItemLayoutDimension(
      Grid grid,
      EventQueryParams params,
      String key,
      String headerName,
      ValueTypedDimensionalItemObject valueItem,
      @CheckForNull OptionSet optionSet) {
    List<EventAnalyticsDimensionalItem> items = new ArrayList<>();
    addEventReportDimensionalItems(valueItem, items, grid, key, headerName);
    return new LayoutDimension(
        items,
        headerName,
        valueItem.getDisplayProperty(params.getDisplayProperty()),
        key,
        optionSet);
  }

  /**
   * Lists the items of the given grid header in the order of the response metadata, named by their
   * metadata item. When the metadata lists no items, as for an event status without items, the
   * distinct values of the grid column are listed in the order they appear.
   *
   * @param grid the normalized {@link Grid}, with its metadata.
   * @param key the key, as given in the rows or columns parameter.
   * @param headerName the name of the grid header and of the metadata dimension.
   * @return the items of the key.
   */
  @SuppressWarnings("unchecked")
  private static List<EventAnalyticsDimensionalItem> getListedItems(
      Grid grid, String key, String headerName) {
    Map<String, List<String>> dimensions =
        (Map<String, List<String>>) grid.getMetaData().get(DIMENSIONS.getKey());
    List<String> ids =
        dimensions == null ? List.of() : dimensions.getOrDefault(headerName, List.of());

    if (ids.isEmpty() && grid.headerExists(headerName)) {
      ids =
          grid.getColumn(grid.getIndexOfHeader(headerName)).stream()
              .filter(Objects::nonNull)
              .map(String::valueOf)
              .distinct()
              .toList();
    }

    return ids.stream()
        .map(
            id ->
                new EventAnalyticsDimensionalItem(
                    new Option(getMetadataItemName(grid, id, id), id), key))
        .toList();
  }

  /** Returns the name of the given metadata item, or the fallback when the item has no name. */
  @SuppressWarnings("unchecked")
  static String getMetadataItemName(Grid grid, String id, String fallback) {
    Map<String, Object> items = (Map<String, Object>) grid.getMetaData().get(ITEMS.getKey());
    Object item = items == null ? null : items.get(id);
    return item instanceof MetadataItem metadataItem
        ? defaultIfEmpty(metadataItem.getName(), fallback)
        : fallback;
  }

  /**
   * Adds dimensional items to the given list of objects. Send in a list of {@link
   * EventAnalyticsDimensionalItem} and add properties from {@link ValueTypedDimensionalItemObject}
   * parameter.
   *
   * @param eventDimensionalItemObject the {@link ValueTypedDimensionalItemObject} object to get
   *     properties from.
   * @param dimensionalItems the list of {@link EventAnalyticsDimensionalItem} objects.
   * @param grid the {@link Grid} from the event analytics request.
   * @param layoutKey the key of the rows or columns parameter the items belong to.
   * @param metadataDimension the name of the metadata dimension that lists the requested legends.
   */
  @SuppressWarnings("unchecked")
  static void addEventReportDimensionalItems(
      ValueTypedDimensionalItemObject eventDimensionalItemObject,
      List<EventAnalyticsDimensionalItem> dimensionalItems,
      Grid grid,
      String layoutKey,
      String metadataDimension) {
    if (eventDimensionalItemObject.getValueType() == BOOLEAN) {
      dimensionalItems.add(new EventAnalyticsDimensionalItem(OPT_TRUE, layoutKey));
      dimensionalItems.add(new EventAnalyticsDimensionalItem(OPT_FALSE, layoutKey));
    }

    if (eventDimensionalItemObject.hasOptionSet()) {
      for (Option option : eventDimensionalItemObject.getOptionSet().getOptions()) {
        dimensionalItems.add(new EventAnalyticsDimensionalItem(option, layoutKey));
      }
    } else if (eventDimensionalItemObject.hasLegendSet()) {
      List<String> legendOptions =
          (List<String>)
              ((Map<String, Object>) grid.getMetaData().get(DIMENSIONS.getKey()))
                  .get(metadataDimension);

      if (legendOptions == null || legendOptions.isEmpty()) {
        List<Legend> legends = eventDimensionalItemObject.getLegendSet().getSortedLegends();
        addLegends(dimensionalItems, layoutKey, legends);
      } else {
        addLegendOptions(dimensionalItems, grid, layoutKey, legendOptions);
      }
    }
  }

  /** Adds the given legends into the list of dimensionalItems. */
  private static void addLegends(
      List<EventAnalyticsDimensionalItem> dimensionalItems,
      String parentUid,
      List<Legend> legends) {
    for (Legend legend : legends) {
      for (int i = legend.getStartValue().intValue(); i < legend.getEndValue().intValue(); i++) {
        dimensionalItems.add(
            new EventAnalyticsDimensionalItem(
                new Option(String.valueOf(i), String.valueOf(i)), parentUid));
      }
    }
  }

  /** Adds the given legendOptions into the list of dimensionalItems. */
  @SuppressWarnings("unchecked")
  private static void addLegendOptions(
      List<EventAnalyticsDimensionalItem> dimensionalItems,
      Grid grid,
      String parentUid,
      List<String> legendOptions) {
    for (String legend : legendOptions) {
      MetadataItem metadataItem =
          (MetadataItem) ((Map<String, Object>) grid.getMetaData().get(ITEMS.getKey())).get(legend);

      dimensionalItems.add(
          new EventAnalyticsDimensionalItem(new Option(metadataItem.getName(), legend), parentUid));
    }
  }
}
