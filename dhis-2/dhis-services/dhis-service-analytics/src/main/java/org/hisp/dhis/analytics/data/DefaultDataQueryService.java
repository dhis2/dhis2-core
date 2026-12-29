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
package org.hisp.dhis.analytics.data;

import static java.util.Objects.requireNonNull;
import static org.apache.commons.collections4.CollectionUtils.addIgnoreNull;
import static org.apache.commons.collections4.CollectionUtils.isNotEmpty;
import static org.apache.commons.lang3.StringUtils.isNotEmpty;
import static org.hisp.dhis.analytics.AnalyticsAggregationType.fromAggregationType;
import static org.hisp.dhis.analytics.DataQueryParams.DISPLAY_NAME_ATTRIBUTEOPTIONCOMBO;
import static org.hisp.dhis.analytics.DataQueryParams.DISPLAY_NAME_CATEGORYOPTIONCOMBO;
import static org.hisp.dhis.analytics.DataQueryParams.DISPLAY_NAME_LATITUDE;
import static org.hisp.dhis.analytics.DataQueryParams.DISPLAY_NAME_LONGITUDE;
import static org.hisp.dhis.analytics.DataQueryParams.getMeasureCriteriaFromParam;
import static org.hisp.dhis.analytics.OutputFormat.ANALYTICS;
import static org.hisp.dhis.common.DimensionConstants.ATTRIBUTEOPTIONCOMBO_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.CATEGORYOPTIONCOMBO_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.DATA_X_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.DIMENSION_IDENTIFIER_SEP;
import static org.hisp.dhis.common.DimensionConstants.LATITUDE_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.LONGITUDE_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_GROUP_DIM_ID;
import static org.hisp.dhis.common.DimensionConstants.PERIOD_DIM_ID;
import static org.hisp.dhis.common.DimensionType.ATTRIBUTE_OPTION_COMBO;
import static org.hisp.dhis.common.DimensionType.CATEGORY_OPTION_COMBO;
import static org.hisp.dhis.common.DimensionType.STATIC;
import static org.hisp.dhis.common.DimensionalObjectUtils.getDimensionFromParam;
import static org.hisp.dhis.common.DimensionalObjectUtils.getDimensionItemsFromParam;
import static org.hisp.dhis.common.DimensionalObjectUtils.getDimensionalItemIds;
import static org.hisp.dhis.common.DimensionalObjectUtils.getItemsFromParam;
import static org.hisp.dhis.common.IdScheme.UID;
import static org.hisp.dhis.feedback.ErrorCode.E7124;
import static org.hisp.dhis.feedback.ErrorCode.E7125;
import static org.hisp.dhis.util.ObjectUtils.firstNonNull;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.analytics.AnalyticsSecurityManager;
import org.hisp.dhis.analytics.DataQueryParams;
import org.hisp.dhis.analytics.DataQueryService;
import org.hisp.dhis.analytics.OrgUnitField;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.category.CategoryOptionGroupSet;
import org.hisp.dhis.common.AnalyticalObject;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DataQueryRequest;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.common.DimensionalObject;
import org.hisp.dhis.common.DisplayProperty;
import org.hisp.dhis.common.EventDataQueryRequest;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.common.Locale;
import org.hisp.dhis.feedback.ErrorMessage;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.setting.UserSettings;
import org.hisp.dhis.user.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author Lars Helge Overland
 */
@Service("org.hisp.dhis.analytics.DataQueryService")
@RequiredArgsConstructor
public class DefaultDataQueryService implements DataQueryService {
  private final DimensionalObjectProvider dimensionalObjectProducer;

  private final IdentifiableObjectManager idObjectManager;

  private final AnalyticsSecurityManager securityManager;

  // -------------------------------------------------------------------------
  // DataQueryService implementation
  // -------------------------------------------------------------------------

  @Override
  @Transactional(readOnly = true)
  public DataQueryParams getFromRequest(DataQueryRequest request) {
    DataQueryParams.Builder params = DataQueryParams.newBuilder();

    IdScheme inputIdScheme = firstNonNull(request.getInputIdScheme(), UID);

    Locale locale = UserSettings.getCurrentSettings().getUserDbLocale();

    if (isNotEmpty(request.getDimension())) {
      params.addDimensions(getDimensionalObjects(request));
    }

    if (isNotEmpty(request.getFilter())) {
      params.addFilters(
          getDimensionalObjects(
              request.getFilter(),
              request.getRelativePeriodDate(),
              request.getUserOrgUnit(),
              request.getDisplayProperty(),
              inputIdScheme));
    }

    if (isNotEmpty(request.getMeasureCriteria())) {
      params.withMeasureCriteria(getMeasureCriteriaFromParam(request.getMeasureCriteria()));
    }

    if (isNotEmpty(request.getPreAggregationMeasureCriteria())) {
      params.withPreAggregationMeasureCriteria(
          getMeasureCriteriaFromParam(request.getPreAggregationMeasureCriteria()));
    }

    if (request.hasAggregationType()) {
      params.withAggregationType(fromAggregationType(request.getAggregationType()));
    }

    return params
        .withStartDate(request.getStartDate())
        .withEndDate(request.getEndDate())
        .withOrder(request.getOrder())
        .withTimeField(request.getTimeField())
        .withOrgUnitField(new OrgUnitField(request.getOrgUnitField()))
        .withSkipMeta(request.isSkipMeta())
        .withSkipData(request.isSkipData())
        .withSkipRounding(request.isSkipRounding())
        .withCompletedOnly(request.isCompletedOnly())
        .withIgnoreLimit(request.isIgnoreLimit())
        .withHierarchyMeta(request.isHierarchyMeta())
        .withHideEmptyRows(request.isHideEmptyRows())
        .withHideEmptyColumns(request.isHideEmptyColumns())
        .withShowHierarchy(request.isShowHierarchy())
        .withIncludeNumDen(request.isIncludeNumDen())
        .withIncludeMetadataDetails(request.isIncludeMetadataDetails())
        .withDisplayProperty(request.getDisplayProperty())
        .withOutputIdScheme(request.getOutputIdScheme())
        .withOutputDataItemIdScheme(request.getOutputDataItemIdScheme())
        .withOutputDataElementIdScheme(request.getOutputDataElementIdScheme())
        .withOutputOrgUnitIdScheme(request.getOutputOrgUnitIdScheme())
        .withDuplicatesOnly(request.isDuplicatesOnly())
        .withApprovalLevel(request.getApprovalLevel())
        .withUserOrgUnitType(request.getUserOrgUnitType())
        .withUserOrganisationUnitsCriteria(request.getUserOrganisationUnitCriteria())
        .withLocale(locale)
        .withOutputFormat(ANALYTICS)
        .build();
  }

  @Override
  @Transactional(readOnly = true)
  public DataQueryParams getFromAnalyticalObject(AnalyticalObject object) {
    requireNonNull(object);

    DataQueryParams.Builder params = DataQueryParams.newBuilder();

    IdScheme idScheme = UID;

    Date date = object.getRelativePeriodDate();

    Locale locale = UserSettings.getCurrentSettings().getUserDbLocale();

    String userOrgUnit =
        object.getRelativeOrganisationUnit() != null
            ? object.getRelativeOrganisationUnit().getUid()
            : null;

    List<OrganisationUnit> userOrgUnits = getUserOrgUnits(null, userOrgUnit);

    object.populateAnalyticalProperties();

    for (DimensionalObject column : object.getColumns()) {
      params.addDimension(
          getDimension(
              column.getDimension(),
              getDimensionalItemIds(column.getItems()),
              date,
              userOrgUnits,
              false,
              null,
              idScheme));
    }

    for (DimensionalObject row : object.getRows()) {
      params.addDimension(
          getDimension(
              row.getDimension(),
              getDimensionalItemIds(row.getItems()),
              date,
              userOrgUnits,
              false,
              null,
              idScheme));
    }

    for (DimensionalObject filter : object.getFilters()) {
      params.addFilter(
          getDimension(
              filter.getDimension(),
              getDimensionalItemIds(filter.getItems()),
              date,
              userOrgUnits,
              false,
              null,
              idScheme));
    }

    return params
        .withCompletedOnly(object.isCompletedOnly())
        .withTimeField(object.getTimeField())
        .withLocale(locale)
        .build();
  }

  // TODO Optimize so that org unit levels + boundary are used in query
  // instead of fetching all org units one by one.

  @Override
  @Transactional(readOnly = true)
  public DimensionalObject getDimension(
      String dimension,
      List<String> items,
      EventDataQueryRequest request,
      List<OrganisationUnit> userOrgUnits,
      boolean allowNull,
      IdScheme inputIdScheme) {
    return getDimension(
        dimension,
        items,
        userOrgUnits,
        new DimensionResolveOptions(
            request.getRelativePeriodDate(),
            request.getDisplayProperty(),
            allowNull,
            inputIdScheme,
            false));
  }

  @Override
  @Transactional(readOnly = true)
  public DimensionalObject getDimension(
      String dimension,
      List<String> items,
      Date relativePeriodDate,
      List<OrganisationUnit> userOrgUnits,
      boolean allowNull,
      DisplayProperty displayProperty,
      IdScheme inputIdScheme) {
    return getDimension(
        dimension,
        items,
        userOrgUnits,
        new DimensionResolveOptions(
            relativePeriodDate, displayProperty, allowNull, inputIdScheme, false));
  }

  @Override
  @Transactional(readOnly = true)
  public List<OrganisationUnit> getUserOrgUnits(DataQueryParams params, String userOrgUnit) {
    List<OrganisationUnit> units = new ArrayList<>();

    User currentUser = securityManager.getCurrentUser(params);

    if (userOrgUnit != null) {
      units.addAll(
          getItemsFromParam(userOrgUnit).stream()
              .map(ou -> idObjectManager.get(OrganisationUnit.class, ou))
              .filter(Objects::nonNull)
              .toList());
    } else if (currentUser != null && params != null && params.getUserOrgUnitType() != null) {
      switch (params.getUserOrgUnitType()) {
        case DATA_CAPTURE:
          units.addAll(currentUser.getOrganisationUnits().stream().sorted().toList());
          break;
        case DATA_OUTPUT:
          units.addAll(currentUser.getDataViewOrganisationUnits().stream().sorted().toList());
          break;
        case TEI_SEARCH:
          units.addAll(currentUser.getTeiSearchOrganisationUnits().stream().sorted().toList());
          break;
      }
    } else if (currentUser != null) {
      units.addAll(currentUser.getOrganisationUnits().stream().sorted().toList());
    }

    return units;
  }

  private List<DimensionalObject> getDimensionalObjects(DataQueryRequest request) {
    List<DimensionalObject> list = new ArrayList<>();
    List<OrganisationUnit> userOrgUnits = getUserOrgUnits(null, request.getUserOrgUnit());

    if (request.getDimension() != null) {
      for (String param : request.getDimension()) {
        String dimension = getDimensionFromParam(param);
        List<String> items = getDimensionItemsFromParam(param);

        if (dimension != null && items != null) {
          addIgnoreNull(
              list,
              getDimension(
                  dimension,
                  items,
                  userOrgUnits,
                  new DimensionResolveOptions(
                      request.getRelativePeriodDate(),
                      request.getDisplayProperty(),
                      false,
                      firstNonNull(request.getInputIdScheme(), UID),
                      request.isGeometryOnly())));
        }
      }
    }

    return list;
  }

  /**
   * Based on the given parameters, this method will return a list of {@link OrganisationUnit} UIDs
   * based on the given items and user organisation units.
   *
   * @param items the list of items that might be included into the resulting organisation unit and
   *     its keywords.
   * @param userOrgUnits the list of organisation units associated with the current user.
   * @return a list of {@link OrganisationUnit} UIDs.
   */
  @Override
  public List<String> getOrgUnitDimensionUid(
      List<String> items, List<OrganisationUnit> userOrgUnits) {
    return dimensionalObjectProducer.getOrgUnitDimensionUid(items, userOrgUnits);
  }

  /**
   * Options controlling how a dimension is resolved by {@link #getDimension(String, List, List,
   * DimensionResolveOptions)}.
   *
   * @param relativePeriodDate the relative period date.
   * @param displayProperty the display property.
   * @param allowNull whether to allow returning null.
   * @param inputIdScheme the input {@link IdScheme}.
   * @param geometryOnly whether to restrict org unit resolution to units with a non-null geometry.
   */
  private record DimensionResolveOptions(
      Date relativePeriodDate,
      DisplayProperty displayProperty,
      boolean allowNull,
      IdScheme inputIdScheme,
      boolean geometryOnly) {}

  /**
   * Returns a {@link DimensionalObject}.
   *
   * @param dimension the dimension identifier.
   * @param items the dimension items.
   * @param userOrgUnits the list of user {@link OrganisationUnit}.
   * @param options the {@link DimensionResolveOptions} controlling resolution.
   * @return a {@link DimensionalObject}.
   */
  private DimensionalObject getDimension(
      String dimension,
      List<String> items,
      List<OrganisationUnit> userOrgUnits,
      DimensionResolveOptions options) {
    IdScheme inputIdScheme = options.inputIdScheme();
    boolean itemsRequested = !items.isEmpty() && !items.contains("ALL_ITEMS");
    if (DATA_X_DIM_ID.equals(dimension)) {
      return dimensionalObjectProducer.getDimension(items, inputIdScheme);
    } else if (CATEGORYOPTIONCOMBO_DIM_ID.equals(dimension)) {
      return requireItems(
          new BaseDimensionalObject(
              dimension,
              CATEGORY_OPTION_COMBO,
              null,
              DISPLAY_NAME_CATEGORYOPTIONCOMBO,
              getCategoryOptionComboList(items, inputIdScheme)),
          itemsRequested,
          options);
    } else if (ATTRIBUTEOPTIONCOMBO_DIM_ID.equals(dimension)) {
      return requireItems(
          new BaseDimensionalObject(
              dimension,
              ATTRIBUTE_OPTION_COMBO,
              null,
              DISPLAY_NAME_ATTRIBUTEOPTIONCOMBO,
              getCategoryOptionComboList(items, inputIdScheme)),
          itemsRequested,
          options);
    } else if (PERIOD_DIM_ID.equals(dimension)) {
      return dimensionalObjectProducer.getPeriodDimension(items, options.relativePeriodDate());
    } else if (ORGUNIT_DIM_ID.equals(dimension)) {
      return dimensionalObjectProducer.getOrgUnitDimension(
          items, options.displayProperty(), userOrgUnits, inputIdScheme, options.geometryOnly());
    } else if (ORGUNIT_GROUP_DIM_ID.equals(dimension)) {
      return requireItems(
          dimensionalObjectProducer.getOrgUnitGroupDimension(items, inputIdScheme),
          itemsRequested,
          options);
    } else if (LONGITUDE_DIM_ID.contains(dimension)) {
      return new BaseDimensionalObject(
          dimension, STATIC, null, DISPLAY_NAME_LONGITUDE, new ArrayList<>());
    } else if (LATITUDE_DIM_ID.contains(dimension)) {
      return new BaseDimensionalObject(
          dimension, STATIC, null, DISPLAY_NAME_LATITUDE, new ArrayList<>());
    } else {
      // Check for stage-specific category or COGS (format: stageUid.categoryUid or
      // stageUid.cogsUid)
      Optional<DimensionalObject> stageSpecificDim =
          getStageSpecificDynamicDimension(
              dimension, items, inputIdScheme, options.displayProperty());
      if (stageSpecificDim.isPresent()) {
        return requireItems(stageSpecificDim.get(), itemsRequested, options);
      }

      Optional<DimensionalObject> baseDimensionalObject =
          dimensionalObjectProducer.getDynamicDimension(
              dimension, items, options.displayProperty(), inputIdScheme);

      if (baseDimensionalObject.isPresent()) {
        return requireItems(baseDimensionalObject.get(), true, options);
      }
    }

    if (options.allowNull()) {
      return null;
    }

    throw new IllegalQueryException(new ErrorMessage(E7125, dimension));
  }

  /**
   * Rejects a dimension without any valid items, as it would not restrict the query and data for
   * all items would be returned. Not applied when null is allowed. This is the case for event and
   * enrollment queries, which are validated by the {@link
   * org.hisp.dhis.analytics.event.EventQueryValidator}.
   *
   * @param object the resolved {@link DimensionalObject}.
   * @param required whether the dimension must have items.
   * @param options the {@link DimensionResolveOptions} controlling resolution.
   * @return the given {@link DimensionalObject}.
   */
  private DimensionalObject requireItems(
      DimensionalObject object, boolean required, DimensionResolveOptions options) {
    if (required && !options.allowNull() && !object.hasItems()) {
      throw new IllegalQueryException(new ErrorMessage(E7124, object.getDimension()));
    }

    return object;
  }

  /**
   * Handles stage-specific dynamic dimensions (Category and CategoryOptionGroupSet). Format:
   * stageUid.categoryUid or stageUid.cogsUid
   *
   * @param dimension the dimension string, potentially with stage prefix
   * @param items the list of items (category options or category option groups)
   * @param inputIdScheme the input id scheme
   * @return an Optional containing the DimensionalObject if it's a stage-specific dynamic dimension
   */
  private Optional<DimensionalObject> getStageSpecificDynamicDimension(
      String dimension,
      List<String> items,
      IdScheme inputIdScheme,
      DisplayProperty displayProperty) {
    // Check if dimension has stage prefix (format: stageUid.dimensionUid)
    if (!dimension.contains(DIMENSION_IDENTIFIER_SEP)) {
      return Optional.empty();
    }

    String[] parts = dimension.split("\\" + DIMENSION_IDENTIFIER_SEP);
    if (parts.length != 2) {
      return Optional.empty();
    }

    String stageUid = parts[0];
    String dimUid = parts[1];

    // Try to load as ProgramStage
    ProgramStage programStage =
        idObjectManager.getObject(ProgramStage.class, inputIdScheme, stageUid);
    if (programStage == null) {
      return Optional.empty();
    }

    // Try to load as Category or CategoryOptionGroupSet
    DimensionalObject dimObject = null;
    DimensionType dimensionType = null;
    Class<? extends DimensionalItemObject> itemClass = null;

    Category category = idObjectManager.getObject(Category.class, inputIdScheme, dimUid);
    if (category != null && category.isDataDimension()) {
      dimObject = category;
      dimensionType = DimensionType.CATEGORY;
      itemClass = org.hisp.dhis.category.CategoryOption.class;
    } else {
      CategoryOptionGroupSet cogs =
          idObjectManager.getObject(CategoryOptionGroupSet.class, inputIdScheme, dimUid);
      if (cogs != null && cogs.isDataDimension()) {
        dimObject = cogs;
        dimensionType = DimensionType.CATEGORY_OPTION_GROUP_SET;
        itemClass = org.hisp.dhis.category.CategoryOptionGroup.class;
      }
    }

    if (dimObject == null) {
      return Optional.empty();
    }

    // Load dimension items
    boolean allItems = items.isEmpty() || items.contains("ALL_ITEMS");
    List<DimensionalItemObject> dimItems;
    if (!allItems) {
      dimItems = new ArrayList<>(idObjectManager.getOrdered(itemClass, inputIdScheme, items));
    } else {
      dimItems = new ArrayList<>(dimObject.getItems());
    }

    // Create the BaseDimensionalObject with program stage
    // Use default constructor to avoid with(dimension) method which incorrectly
    // parses stageUid.categoryUid as programUid.categoryUid
    BaseDimensionalObject result = new BaseDimensionalObject();
    result.setUid(dimension); // Full qualified name for metadata keys
    result.setDimensionType(dimensionType);
    result.setDimensionName(dimUid); // Actual column name for SQL
    result.setName(dimObject.getDisplayProperty(displayProperty));
    result.setItems(dimItems);
    result.setAllItems(allItems);
    result.setProgramStage(programStage);

    return Optional.of(result);
  }

  /**
   * Returns a list of category option combinations based on the given item identifiers.
   *
   * @param items the item identifiers.
   * @param inputIdScheme the {@link IdScheme}.
   * @return a list of {@link DimensionalItemObject}.
   */
  private List<DimensionalItemObject> getCategoryOptionComboList(
      List<String> items, IdScheme inputIdScheme) {
    return items.stream()
        .map(item -> idObjectManager.getObject(CategoryOptionCombo.class, inputIdScheme, item))
        .filter(Objects::nonNull)
        .collect(Collectors.toList());
  }
}
