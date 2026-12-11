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

import static org.apache.commons.lang3.StringUtils.trimToEmpty;
import static org.hisp.dhis.analytics.QueryKey.NO_VALUE;
import static org.hisp.dhis.analytics.QueryKey.isNoValue;
import static org.hisp.dhis.analytics.util.EnrollmentCategoryUtils.getEnrollmentCategoryUids;
import static org.hisp.dhis.common.QueryOperator.IN;
import static org.hisp.dhis.feedback.ErrorCode.E7229;
import static org.hisp.dhis.feedback.ErrorCode.E7234;
import static org.hisp.dhis.feedback.ErrorCode.E7247;
import static org.hisp.dhis.system.util.ValidationUtils.valueIsComparable;
import static org.hisp.dhis.util.DateUtils.toMediumDate;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.Strings;
import org.hisp.dhis.analytics.common.ColumnHeader;
import org.hisp.dhis.analytics.event.EventQueryParams;
import org.hisp.dhis.analytics.event.EventQueryValidator;
import org.hisp.dhis.analytics.event.data.ou.TrackerOrgUnitDimension;
import org.hisp.dhis.analytics.table.EnrollmentAnalyticsColumnName;
import org.hisp.dhis.analytics.table.EventAnalyticsColumnName;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.DimensionalObject;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.common.QueryFilter;
import org.hisp.dhis.common.QueryItem;
import org.hisp.dhis.common.QueryOperator;
import org.hisp.dhis.common.RequestTypeAware;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.commons.collection.ListUtils;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ErrorMessage;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.system.util.ValidationUtils;
import org.springframework.stereotype.Service;

@Slf4j
@Service("org.hisp.dhis.analytics.event.EventQueryValidator")
@RequiredArgsConstructor
public class DefaultEventQueryValidator implements EventQueryValidator {

  private static final String REGISTRATION_OU_DIMENSION =
      TrackerOrgUnitDimension.REGISTRATION_OU.getDimensionName();

  private static final Set<String> REGISTRATION_OU_SORT_ITEMS =
      Set.of(ColumnHeader.REGISTRATION_OU.getItem(), ColumnHeader.REGISTRATION_OU_NAME.getItem());

  private final SystemSettingsProvider settingsProvider;

  // -------------------------------------------------------------------------
  // EventQueryValidator implementation
  // -------------------------------------------------------------------------

  @Override
  public void validate(EventQueryParams params) throws IllegalQueryException {
    ErrorMessage error = validateForErrorMessage(params);

    if (error != null) {
      log.warn(
          "Event analytics validation failed, code: '{}', message: '{}'",
          error.getErrorCode(),
          error.getMessage());

      throw new IllegalQueryException(error);
    }
  }

  @Override
  public ErrorMessage validateForErrorMessage(EventQueryParams params) {

    if (params == null) {
      throw new IllegalQueryException(ErrorCode.E7100);
    }
    if (!params.hasOrganisationUnits()
        && !params.hasEnrollmentOu()
        && !params.hasRegistrationOuRestriction()) {
      return new ErrorMessage(ErrorCode.E7200);
    }
    Optional<String> enrollmentOuSortColumn = params.getEnrollmentOuSortColumn();
    if (enrollmentOuSortColumn.isPresent() && !params.hasEnrollmentOu()) {
      return new ErrorMessage(ErrorCode.E7246, enrollmentOuSortColumn.get());
    }
    if (!params.getDuplicateDimensions().isEmpty()) {
      return new ErrorMessage(ErrorCode.E7201, params.getDuplicateDimensions());
    }
    ErrorMessage registrationOuSortError = validateRegistrationOuSorting(params);
    if (registrationOuSortError != null) {
      return registrationOuSortError;
    }

    // Check for duplicate stage dimension identifiers (must be before E7202 check)
    // This applies to both EVENT and ENROLLMENT queries
    Set<String> duplicateStageDimensions = params.getDuplicateStageDimensionIdentifiers();
    if (!duplicateStageDimensions.isEmpty()) {
      return new ErrorMessage(ErrorCode.E7243, duplicateStageDimensions.iterator().next());
    }

    if (!params.getDuplicateQueryItems().isEmpty()) {
      return new ErrorMessage(ErrorCode.E7202, params.getDuplicateQueryItems());
    }
    if (params.hasAggregationType() && !(params.hasValueDimension() || params.isAggregateData())) {
      return new ErrorMessage(ErrorCode.E7204);
    }
    if (!params.hasPeriods()
        && (params.getStartDate() == null || params.getEndDate() == null)
        && !hasDateQueryItem(params)) {
      return new ErrorMessage(ErrorCode.E7205);
    }
    if (params.getStartDate() != null
        && params.getEndDate() != null
        && params.getStartDate().after(params.getEndDate())) {
      return new ErrorMessage(
          ErrorCode.E7206, toMediumDate(params.getStartDate()), toMediumDate(params.getEndDate()));
    }
    if (params.getPage() != null && params.getPage() <= 0) {
      return new ErrorMessage(ErrorCode.E7207, params.getPage());
    }
    if (params.getPageSize() != null && params.getPageSize() < 0) {
      return new ErrorMessage(ErrorCode.E7208, params.getPageSize());
    }
    if (params.hasLimit() && getMaxLimit() > 0 && params.getLimit() > getMaxLimit()) {
      return new ErrorMessage(ErrorCode.E7209, params.getLimit(), getMaxLimit());
    }
    if (params.hasTimeField() && !params.timeFieldIsValid()) {
      return new ErrorMessage(ErrorCode.E7210, params.getTimeField());
    }
    if (!params.orgUnitFieldIsValid()) {
      return new ErrorMessage(ErrorCode.E7211, params.getOrgUnitField());
    }
    if (params.hasClusterSize() && params.getClusterSize() <= 0) {
      return new ErrorMessage(ErrorCode.E7212, params.getClusterSize());
    }
    if (params.hasBbox() && !ValidationUtils.bboxIsValid(params.getBbox())) {
      return new ErrorMessage(ErrorCode.E7213, params.getBbox());
    }
    if ((params.hasBbox() || params.hasClusterSize()) && params.getCoordinateFields() == null) {
      return new ErrorMessage(ErrorCode.E7214);
    }

    // Only an explicit stage= parameter conflicts with stage-specific dimensions.
    // A stage inferred from value=stageUid.dataElementUid remains valid.
    if (params.hasProgramStage() && !params.hasStageInValue() && params.hasStageSpecificItem()) {
      return new ErrorMessage(ErrorCode.E7241);
    }

    if (params.getEndpointItem() != null
        && params.getEndpointItem().equals(RequestTypeAware.EndpointItem.EVENT)) {
      // Stage-prefixed dimensions must all use the same stage for EVENT queries
      Set<ProgramStage> distinctStages = params.getDistinctStages();
      if (distinctStages.size() > 1) {
        String stages =
            distinctStages.stream()
                .map(ProgramStage::getUid)
                .sorted()
                .collect(Collectors.joining(", "));
        return new ErrorMessage(ErrorCode.E7244, stages);
      }
    }

    // Only event-level period dimensions conflict with stage-specific date dimensions.
    if (params.hasStageDateItem() && hasExplicitPeriodDimension(params)) {
      return new ErrorMessage(ErrorCode.E7242);
    }

    // Validate categories and COGS
    ErrorMessage categoryDimError = validateCategoryDimensions(params);
    if (categoryDimError != null) {
      return categoryDimError;
    }

    for (QueryItem item : params.getItemsAndItemFilters()) {
      if (item.hasLegendSet() && item.hasOptionSet()) {
        return new ErrorMessage(ErrorCode.E7215, item.getItemId());
      } else if (params.isAggregateData() && !item.getAggregationType().isAggregatable()) {
        return new ErrorMessage(ErrorCode.E7216, item.getItemId());
      } else {
        for (QueryFilter filter : item.getFilters()) {
          ErrorMessage error =
              validateQueryFilter(filter, item.getValueType(), item.hasOptionSet());
          if (error != null) {
            return error;
          }
        }
      }
    }

    // TODO validate coordinate field
    return null;
  }

  /**
   * Rejects sorting by a registration organisation unit column when REGISTRATION_OU is not a
   * dimension. Both columns are projected only for the dimension, so {@code registrationouname}
   * would order by an alias that is not in the select list, and {@code registrationou} would fall
   * back to the raw analytics column and order by the organisation unit the tracked entity was
   * registered in rather than the requested ancestor. A dimension named without organisation units
   * still projects both columns, so it is enough.
   */
  private ErrorMessage validateRegistrationOuSorting(EventQueryParams params) {
    if (!params.isSorting() || params.hasRegistrationOuDimension()) {
      return null;
    }

    return ListUtils.union(params.getAsc(), params.getDesc()).stream()
        .map(QueryItem::getItemId)
        .filter(REGISTRATION_OU_SORT_ITEMS::contains)
        .findFirst()
        .map(item -> new ErrorMessage(ErrorCode.E7262, item, REGISTRATION_OU_DIMENSION))
        .orElse(null);
  }

  private boolean hasDateQueryItem(EventQueryParams params) {
    return params.getItemsAndItemFilters().stream()
        .anyMatch(
            item ->
                EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME.equals(item.getItemId())
                    || EventAnalyticsColumnName.ENROLLMENT_DATE_COLUMN_NAME.equals(item.getItemId())
                    || EventAnalyticsColumnName.ENROLLMENT_OCCURRED_DATE_COLUMN_NAME.equals(
                        item.getItemId())
                    || EventAnalyticsColumnName.SCHEDULED_DATE_COLUMN_NAME.equals(item.getItemId())
                    || EventAnalyticsColumnName.LAST_UPDATED_COLUMN_NAME.equals(item.getItemId())
                    || EventAnalyticsColumnName.CREATED_DATE_COLUMN_NAME.equals(item.getItemId())
                    || EventAnalyticsColumnName.COMPLETED_DATE_COLUMN_NAME.equals(item.getItemId())
                    || EnrollmentAnalyticsColumnName.ENROLLMENT_DATE_COLUMN_NAME.equals(
                        item.getItemId())
                    || EnrollmentAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME.equals(
                        item.getItemId())
                    || EnrollmentAnalyticsColumnName.LAST_UPDATED_COLUMN_NAME.equals(
                        item.getItemId())
                    || EnrollmentAnalyticsColumnName.COMPLETED_DATE_COLUMN_NAME.equals(
                        item.getItemId()));
  }

  /**
   * Checks if the query contains a period dimension that conflicts with a stage-specific date
   * dimension.
   */
  private boolean hasExplicitPeriodDimension(EventQueryParams params) {
    return EventPeriodUtils.hasConflictingStageDatePeriodDimension(params);
  }

  /**
   * Validates category and COGS dimensions, with or without a stage prefix, against the columns of
   * the analytics table. Checks that the program stage belongs to the query's program, that a
   * category is part of the program's category combo (or, for enrollment queries, of the program's
   * category combo or enrollment category combo), that no category of the enrollment category combo
   * only has a stage prefix in an enrollment query, as a stage prefix refers to events, and that no
   * COGS is used in an enrollment query, as the enrollment analytics table has no COGS columns.
   *
   * @param params the {@link EventQueryParams}.
   * @return an {@link ErrorMessage} if validation fails, null otherwise.
   */
  private ErrorMessage validateCategoryDimensions(EventQueryParams params) {
    if (!params.hasProgram()) {
      return null;
    }

    Program program = params.getProgram();
    boolean enrollmentQuery = isEnrollmentQuery(params);
    Set<String> programCategories = getProgramCategoryUids(program);
    Set<String> enrollmentCategories =
        enrollmentQuery ? getEnrollmentCategoryUids(program) : Set.of();

    // Check dimensions and filters for categories/COGS
    List<DimensionalObject> dynamicDimensions =
        params.getDimensionsAndFilters(
            Set.of(DimensionType.CATEGORY, DimensionType.CATEGORY_OPTION_GROUP_SET));

    for (DimensionalObject dim : dynamicDimensions) {
      if (dim.getProgramStage() != null) {
        ProgramStage dimProgramStage = dim.getProgramStage();

        // Validate that the stage belongs to the program
        if (!dimProgramStage.getProgram().equals(program)) {
          return new ErrorMessage(ErrorCode.E7245, dimProgramStage.getUid(), program.getUid());
        }
      }

      String dimName = dim.getDimensionName();

      // TODO: Validate enrollmentQuery with PS and categories.

      if (dim.getDimensionType() == DimensionType.CATEGORY
          && !programCategories.contains(dimName)
          && !isIgnoredEnrollmentFilter(params, dim)) {
        return new ErrorMessage(ErrorCode.E7268, dimName, program.getUid());
      }

      if (dim.getDimensionType() == DimensionType.CATEGORY
          && dim.getProgramStage() != null
          && enrollmentQuery) {
        return new ErrorMessage(ErrorCode.E7272, dim.getDimensionName());
      }

      if (dim.getDimensionType() == DimensionType.CATEGORY_OPTION_GROUP_SET && enrollmentQuery) {
        return new ErrorMessage(ErrorCode.E7269, dimName);
      }
    }

    return null;
  }

  /**
   * Checks if a category filter is left out of the enrollment SQL. Enrollment queries skip
   * attribute category filters outside the enrollment category combo of the program, such as user
   * category dimension constraints. See {@link JdbcEnrollmentAnalyticsManager}.
   */
  private boolean isIgnoredEnrollmentFilter(EventQueryParams params, DimensionalObject dim) {
    return isEnrollmentQuery(params)
        && params.getFilters().contains(dim)
        && JdbcEnrollmentAnalyticsManager.isAttributeCategory(dim);
  }

  private boolean isEnrollmentQuery(EventQueryParams params) {
    return params.getEndpointItem() == RequestTypeAware.EndpointItem.ENROLLMENT;
  }

  /**
   * Returns the uids of the data dimension categories of the program's category combo, or none for
   * the default category combo. The event and enrollment analytics tables hold a column for each,
   * named by the category uid. See {@link org.hisp.dhis.analytics.util.EnrollmentCategoryUtils} for
   * the columns of the enrollment category combo in the enrollment analytics table.
   */
  private Set<String> getProgramCategoryUids(Program program) {
    if (!program.hasNonDefaultCategoryCombo()) {
      return Set.of();
    }

    return program.getCategoryCombo().getDataDimensionCategories().stream()
        .map(Category::getUid)
        .collect(Collectors.toSet());
  }

  /**
   * Validates the full {@link QueryFilter} based on the associated item's {@link ValueType}.
   *
   * @param filter the {@link QueryFilter}.
   * @param valueType the {@link ValueType}.
   * @return the validation {@link ErrorMessage}, or null if no error is found.
   */
  ErrorMessage validateQueryFilter(QueryFilter filter, ValueType valueType, boolean isOptionSet) {
    String filterValue = trimToEmpty(filter.getFilter());
    ErrorMessage errorMessage = null;

    if (filter.getOperator().isIn()) {
      // A filter value may contain multiple options, ie.: 1;0;D2__NOVALUE.
      Set<String> filterValues = Set.of(filterValue.split(";"));

      for (String f : filterValues) {
        errorMessage = validateFilterValue(IN, valueType, f, isOptionSet);
        if (errorMessage != null) {
          return errorMessage;
        }
      }
    } else {
      errorMessage = validateFilterValue(filter.getOperator(), valueType, filterValue, isOptionSet);
    }

    return errorMessage;
  }

  /**
   * Validates a single filter value based on its {@link ValueType} and {@link QueryOperator}.
   *
   * @param operator the {@link QueryOperator}.
   * @param valueType the {@link ValueType}.
   * @param filterValue the filter value.
   * @return the validation {@link ErrorMessage}, or null if no error is found.
   */
  private ErrorMessage validateFilterValue(
      QueryOperator operator, ValueType valueType, String filterValue, boolean isOptionSet) {
    // The reserved no-value keyword may only be used with option set dimensions.
    if (NO_VALUE.equals(filterValue) && !isOptionSet) {
      return new ErrorMessage(E7247, NO_VALUE);
    }

    boolean noValue = isNoValue(filterValue, isOptionSet);

    if (!operator.isNullAllowed() && noValue) {
      return new ErrorMessage(E7229, operator.getValue());
    } else if (!noValue
        && !valueIsComparable(convertFilterValue(valueType, filterValue), valueType)) {
      return new ErrorMessage(E7234, filterValue, valueType);
    }

    return null;
  }

  /**
   * Some filter values may require some conversion, so they can be correctly evaluated and properly
   * validated. This method will provide the conversion needed for each {@link ValueType} if
   * applicable.
   *
   * @param valueType the {@link ValueType}.
   * @param filterValue the value to be converted.
   * @return the converted value or else the filter value provided.
   */
  private String convertFilterValue(ValueType valueType, String filterValue) {
    switch (valueType) {
      case TIME:
      case DATETIME:
        return replaceDateTimeSeparators(filterValue);
      default:
        return filterValue;
    }
  }

  /**
   * Based on the given input, this method will replace the first two ".", by ":". ie:
   *
   * <p>"12.02" -> "12:02", "2023-12-25T12.02.00" -> "2023-12-25T12:02:00"
   *
   * <p>This is required because of the URL params uses "." as separator, so it does not clash with
   * the character ":", used by dimensions. But internally, the date/time masks requires the
   * separator ":".
   *
   * @param dateTime time, or date/time.
   * @return the value with the correct separators.
   */
  private String replaceDateTimeSeparators(String dateTime) {
    return Strings.CS.replace(dateTime, ".", ":", 2);
  }

  @Override
  public void validateTableLayout(
      EventQueryParams params, List<String> columns, List<String> rows) {
    ErrorMessage violation = null;

    if (columns != null) {
      for (String column : columns) {
        if (!params.hasDimension(column)) {
          violation = new ErrorMessage(ErrorCode.E7126, column);
        }
      }
    }

    if (rows != null) {
      for (String row : rows) {
        if (!params.hasDimension(row)) {
          violation = new ErrorMessage(ErrorCode.E7127, row);
        }
      }
    }

    if (violation != null) {
      log.warn("Validation failed: {}", violation);

      throw new IllegalQueryException(violation);
    }
  }

  @Override
  public int getMaxLimit() {
    return settingsProvider.getCurrentSettings().getAnalyticsMaxLimit();
  }
}
