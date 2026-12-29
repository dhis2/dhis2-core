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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

import java.util.List;
import org.hisp.dhis.analytics.AggregationType;
import org.hisp.dhis.analytics.DataQueryParams;
import org.hisp.dhis.analytics.OrgUnitField;
import org.hisp.dhis.analytics.QueryValidator;
import org.hisp.dhis.analytics.TimeField;
import org.hisp.dhis.analytics.common.ColumnHeader;
import org.hisp.dhis.analytics.event.EventQueryParams;
import org.hisp.dhis.analytics.table.EventAnalyticsColumnName;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryOptionGroupSet;
import org.hisp.dhis.common.BaseDimensionalItemObject;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DataDimensionType;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.common.QueryFilter;
import org.hisp.dhis.common.QueryItem;
import org.hisp.dhis.common.QueryOperator;
import org.hisp.dhis.common.RequestTypeAware;
import org.hisp.dhis.common.RequestTypeAware.EndpointItem;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataelement.DataElementDomain;
import org.hisp.dhis.eventvisualization.Value;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ErrorMessage;
import org.hisp.dhis.legend.LegendSet;
import org.hisp.dhis.option.OptionSet;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.setting.SystemSettings;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.test.TestBase;
import org.joda.time.DateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/**
 * Unit tests for {@link DefaultEventQueryValidator}.
 *
 * @author Lars Helge Overland
 */
@ExtendWith(MockitoExtension.class)
class EventQueryValidatorTest extends TestBase {
  private Program prA;

  private Program prB;

  private DataElement deA;

  private DataElement deB;

  private DataElement deC;

  private OrganisationUnit ouA;

  private OrganisationUnit ouB;

  private LegendSet lsA;

  private OptionSet osA;

  @Mock private SystemSettingsProvider settingsProvider;

  @Mock private SystemSettings settings;

  @Mock private QueryValidator queryValidator;

  @InjectMocks private DefaultEventQueryValidator eventQueryValidator;

  @BeforeEach
  void setUpTest() {
    prA = createProgram('A');
    prB = createProgram('B');

    deA = createDataElement('A', ValueType.INTEGER, AggregationType.SUM, DataElementDomain.TRACKER);
    deB =
        createDataElement(
            'E', ValueType.COORDINATE, AggregationType.NONE, DataElementDomain.TRACKER);
    deC =
        createDataElement('G', ValueType.DATETIME, AggregationType.NONE, DataElementDomain.TRACKER);

    ouA = createOrganisationUnit('A');
    ouB = createOrganisationUnit('B', ouA);

    lsA = createLegendSet('A');

    osA = new OptionSet("OptionSetA", ValueType.TEXT);
  }

  @Test
  void validateSuccessA() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .build();

    eventQueryValidator.validate(params);
  }

  @Test
  void validateValueDimensionAsItemFilterSuccess() {
    QueryItem filter = new QueryItem(deA, null, deA.getValueType(), deA.getAggregationType(), null);
    filter.addFilter(new QueryFilter(QueryOperator.LT, "2"));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .withValue(new Value(deA))
            .addItemFilter(filter)
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateValueDimensionAsItemSuccess() {
    QueryItem item = new QueryItem(deA, null, deA.getValueType(), deA.getAggregationType(), null);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .withValue(new Value(deA))
            .addItem(item)
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateValueDimensionAsLegendSetItemSuccess() {
    QueryItem item = new QueryItem(deA, lsA, deA.getValueType(), deA.getAggregationType(), null);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .withValue(new Value(deA))
            .addItem(item)
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateValueDimensionAsItemWithConditionSuccess() {
    QueryItem item = new QueryItem(deA, null, deA.getValueType(), deA.getAggregationType(), null);
    item.addFilter(new QueryFilter(QueryOperator.LT, "6"));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .withValue(new Value(deA))
            .addItem(item)
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateValueDimensionAsOptionSetItemSuccess() {
    QueryItem item = new QueryItem(deA, null, deA.getValueType(), deA.getAggregationType(), osA);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .withValue(new Value(deA))
            .addItem(item)
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateValidTimeField() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .withTimeField(TimeField.OCCURRED_DATE.name())
            .build();

    eventQueryValidator.validate(params);
  }

  @Test
  void validateSuccessWithEnrollmentOuOnly() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withEnrollmentOuFilter(List.of(ouA))
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateFailsWithoutOuAndWithoutEnrollmentOu() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7200, error.getErrorCode());
  }

  @Test
  void validateSucceedsWithRegistrationOuAsOnlyOrgUnitDimension() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withRegistrationOuDimension(List.of(ouA))
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateSucceedsWithRegistrationOuAsOnlyOrgUnitFilter() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withRegistrationOuFilter(List.of(ouA))
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  /**
   * A REGISTRATION_OU dimension named without items projects columns but restricts nothing, so it
   * must not satisfy the "at least one organisation unit" rule.
   */
  @Test
  void validateFailsWithBareRegistrationOuAsOnlyOrgUnitDimension() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withRegistrationOuDimension(List.of())
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7200, error.getErrorCode());
  }

  @Test
  void validateFailsSortingByRegistrationOuNameWithoutRegistrationOuDimension() {
    EventQueryParams params =
        registrationOuSortParamsBuilder()
            .withOrganisationUnits(List.of(ouA))
            .addDescSortItem(sortItem(ColumnHeader.REGISTRATION_OU_NAME.getItem()))
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7262, error.getErrorCode());
  }

  /**
   * The uid variant resolves to the physical registrationou column, so it produces no database
   * error, but it sorts by the org unit the entity was registered in rather than the requested
   * ancestor. Rejected for the same reason.
   */
  @Test
  void validateFailsSortingByRegistrationOuWithoutRegistrationOuDimension() {
    EventQueryParams params =
        registrationOuSortParamsBuilder()
            .withOrganisationUnits(List.of(ouA))
            .addAscSortItem(sortItem(ColumnHeader.REGISTRATION_OU.getItem()))
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7262, error.getErrorCode());
  }

  /** A filter joins the org unit structure table but projects no column to sort on. */
  @Test
  void validateFailsSortingByRegistrationOuNameWithFilterOnly() {
    EventQueryParams params =
        registrationOuSortParamsBuilder()
            .withRegistrationOuFilter(List.of(ouA))
            .addAscSortItem(sortItem(ColumnHeader.REGISTRATION_OU_NAME.getItem()))
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7262, error.getErrorCode());
  }

  @Test
  void validateSucceedsSortingByRegistrationOuNameWithRegistrationOuDimension() {
    EventQueryParams params =
        registrationOuSortParamsBuilder()
            .withRegistrationOuDimension(List.of(ouA))
            .addDescSortItem(sortItem(ColumnHeader.REGISTRATION_OU_NAME.getItem()))
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  /** A bare dimension projects both columns on the query endpoints, so its sort resolves. */
  @Test
  void validateSucceedsSortingByRegistrationOuNameWithBareRegistrationOuDimension() {
    EventQueryParams params =
        registrationOuSortParamsBuilder()
            .withOrganisationUnits(List.of(ouA))
            .withRegistrationOuDimension(List.of())
            .addDescSortItem(sortItem(ColumnHeader.REGISTRATION_OU_NAME.getItem()))
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  private EventQueryParams.Builder registrationOuSortParamsBuilder() {
    return new EventQueryParams.Builder()
        .withProgram(prA)
        .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
        .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate());
  }

  private QueryItem sortItem(String itemName) {
    return new QueryItem(new BaseDimensionalItemObject(itemName));
  }

  @Test
  void validateSingleDataElementMultipleProgramsQueryItemSuccess() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .addItem(new QueryItem(deA, prA, null, ValueType.TEXT, AggregationType.NONE, null))
            .addItem(new QueryItem(deA, prB, null, ValueType.TEXT, AggregationType.NONE, null))
            .build();

    eventQueryValidator.validate(params);
  }

  @Test
  void validateValidFilterForValueType() {
    QueryFilter filter = new QueryFilter(QueryOperator.EQ, "68");
    QueryItem item =
        new QueryItem(
            deA,
            deA.getLegendSet(),
            deA.getValueType(),
            deA.getAggregationType(),
            deA.getOptionSet());
    item.addFilter(filter);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouB))
            .addItem(item)
            .build();

    eventQueryValidator.validate(params);
  }

  @Test
  void validateDuplicateQueryItems() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .addItem(new QueryItem(deA, prA, null, ValueType.TEXT, AggregationType.NONE, null))
            .addItem(new QueryItem(deA, prA, null, ValueType.TEXT, AggregationType.NONE, null))
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7202, error.getErrorCode());
  }

  @Test
  void validateFailureNoStartEndDatePeriods() {
    EventQueryParams params =
        new EventQueryParams.Builder().withProgram(prA).withOrganisationUnits(List.of(ouB)).build();

    assertValidationError(ErrorCode.E7205, params);
  }

  @Test
  void validateErrorNoStartEndDatePeriods() {
    EventQueryParams params =
        new EventQueryParams.Builder().withProgram(prA).withOrganisationUnits(List.of(ouB)).build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7205, error.getErrorCode());
  }

  @Test
  void validateInvalidQueryItemBothLegendSetAndOptionSet() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouB))
            .addItem(new QueryItem(deA, lsA, ValueType.TEXT, AggregationType.NONE, osA))
            .build();

    assertValidationError(ErrorCode.E7215, params);
  }

  @Test
  void validateInvalidFilterForIntegerValueType() {
    QueryFilter filter = new QueryFilter(QueryOperator.EQ, "male");
    QueryItem item =
        new QueryItem(
            deA,
            deA.getLegendSet(),
            deA.getValueType(),
            deA.getAggregationType(),
            deA.getOptionSet());
    item.addFilter(filter);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouB))
            .addItem(item)
            .build();

    assertValidationError(ErrorCode.E7234, params);
  }

  @Test
  void validateInvalidInFilterForIntegerValueType() {
    QueryFilter filter = new QueryFilter(QueryOperator.IN, "male;1");
    QueryItem item =
        new QueryItem(
            deA,
            deA.getLegendSet(),
            deA.getValueType(),
            deA.getAggregationType(),
            deA.getOptionSet());
    item.addFilter(filter);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouB))
            .addItem(item)
            .build();

    assertValidationError(ErrorCode.E7234, params);
  }

  @Test
  void validateValidInFilterForIntegerValueType() {
    QueryFilter filter = new QueryFilter(QueryOperator.IN, "2;1");
    QueryItem item =
        new QueryItem(
            deA,
            deA.getLegendSet(),
            deA.getValueType(),
            deA.getAggregationType(),
            deA.getOptionSet());
    item.addFilter(filter);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouB))
            .addItem(item)
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertNull(error);
  }

  @Test
  void validateInvalidFilterForDateTimeValueType() {
    QueryFilter filter = new QueryFilter(QueryOperator.EQ, "2023-12-01");
    QueryItem item =
        new QueryItem(
            deC,
            deC.getLegendSet(),
            deC.getValueType(),
            deC.getAggregationType(),
            deC.getOptionSet());
    item.addFilter(filter);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouB))
            .addItem(item)
            .build();

    assertValidationError(ErrorCode.E7234, params);
  }

  @Test
  void validateInvalidTimeField() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .withTimeField("notAUidOrTimeField")
            .build();

    assertValidationError(ErrorCode.E7210, params);
  }

  @Test
  void validateInvalidOrgUnitField() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .withOrgUnitField(new OrgUnitField("notAUid"))
            .build();

    assertValidationError(ErrorCode.E7211, params);
  }

  @Test
  void validateErrorPage() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouB))
            .withPage(-2)
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7207, error.getErrorCode());
  }

  @Test
  void validateErrorPageSize() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouB))
            .withPageSize(-1)
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7208, error.getErrorCode());
  }

  @Test
  void validateErrorMaxLimit() {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    when(settings.getAnalyticsMaxLimit()).thenReturn(100);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouB))
            .withLimit(200)
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7209, error.getErrorCode());
  }

  @Test
  void validateErrorClusterSize() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouB))
            .withCoordinateFields(List.of(deB.getUid()))
            .withClusterSize(-3L)
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7212, error.getErrorCode());
  }

  @Test
  void validateSuccessWithStageDateItem_OccurredDate() {
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .addItem(qi)
            .build();

    // Should not throw - stage date item provides period context
    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);
    assertNull(error);
  }

  @Test
  void validateSuccessWithStageDateItem_ScheduledDate() {
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.SCHEDULED_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .addItem(qi)
            .build();

    // Should not throw - stage date item provides period context
    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);
    assertNull(error);
  }

  @Test
  void validateSuccessWithStageDateItemFilter_OccurredDate() {
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .addItemFilter(qi)
            .build();

    // Should not throw - stage date item filter provides period context
    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);
    assertNull(error);
  }

  @Test
  void validateSuccessWithStaticDateItem_EnrollmentDate() {
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.ENROLLMENT_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi.addFilter(new QueryFilter(QueryOperator.GE, "2025-01-01"));
    qi.addFilter(new QueryFilter(QueryOperator.LE, "2025-12-31"));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .addItem(qi)
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);
    assertNull(error);
  }

  @Test
  void validateFailsWhenStageParamWithStageSpecificDimension() {
    ProgramStage psA = createProgramStage('A', prA);
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi.setProgramStage(psA);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withProgramStage(psA) // Stage parameter set
            .withOrganisationUnits(List.of(ouA))
            .addItem(qi) // Stage-specific dimension
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7241, error.getErrorCode());
  }

  @Test
  void validateAllowsStageInValueWithStageSpecificDimension() {
    ProgramStage psA = createProgramStage('A', prA);
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi.setProgramStage(psA);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withProgramStage(psA)
            .withRequestValue(psA.getUid() + "." + deA.getUid())
            .withOrganisationUnits(List.of(ouA))
            .addItem(qi)
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertNull(error);
  }

  @Test
  void validateFailsWhenPeriodDimensionWithStageDateDimension() {
    ProgramStage psA = createProgramStage('A', prA);
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi.setProgramStage(psA);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .withPeriods(createPeriodDimensions("202001"), "monthly") // Period dimension
            .addItem(qi) // Stage-specific date dimension
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7242, error.getErrorCode());
  }

  @Test
  void validateAllowsCreatedPeriodDimensionWithStageDateDimension() {
    ProgramStage psA = createProgramStage('A', prA);
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi.setProgramStage(psA);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .withPeriods(
                createPeriodDimensions("202001").stream()
                    .map(period -> period.setDateField(TimeField.CREATED.name()))
                    .toList(),
                "monthly")
            .addItem(qi)
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateAllowsLastUpdatedPeriodDimensionWithStageDateDimension() {
    ProgramStage psA = createProgramStage('A', prA);
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi.setProgramStage(psA);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .withPeriods(
                createPeriodDimensions("202001").stream()
                    .map(period -> period.setDateField(TimeField.LAST_UPDATED.name()))
                    .toList(),
                "monthly")
            .addItem(qi)
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateAllowsEventDatePeriodDimensionWithStageDateDimension() {
    ProgramStage psA = createProgramStage('A', prA);
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi.setProgramStage(psA);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .withPeriods(
                createPeriodDimensions("202001").stream()
                    .map(period -> period.setDateField(TimeField.EVENT_DATE.name()))
                    .toList(),
                "monthly")
            .addItem(qi)
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateAllowsScheduledDatePeriodDimensionWithStageDateDimension() {
    ProgramStage psA = createProgramStage('A', prA);
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qi = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi.setProgramStage(psA);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .withPeriods(
                createPeriodDimensions("202001").stream()
                    .map(period -> period.setDateField(TimeField.SCHEDULED_DATE.name()))
                    .toList(),
                "monthly")
            .addItem(qi)
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateFailsWhenDuplicateStageDimensionIdentifier() {
    ProgramStage psA = createProgramStage('A', prA);
    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);

    QueryItem qi1 = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi1.setProgramStage(psA);
    qi1.addFilter(new QueryFilter(QueryOperator.GE, "2020-01-01"));

    QueryItem qi2 = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi2.setProgramStage(psA);
    qi2.addFilter(new QueryFilter(QueryOperator.GE, "2021-01-01"));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .addItem(qi1)
            .addItem(qi2) // Duplicate stage.identifier
            .withEndpointItem(RequestTypeAware.EndpointItem.EVENT)
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7243, error.getErrorCode());
  }

  @Test
  void validateSucceedsWithDifferentIdentifiersForSameStage() {
    ProgramStage psA = createProgramStage('A', prA);

    BaseDimensionalItemObject dateItem =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qiDate =
        new QueryItem(dateItem, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qiDate.setProgramStage(psA);

    BaseDimensionalItemObject statusItem =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.EVENT_STATUS_COLUMN_NAME);
    QueryItem qiStatus =
        new QueryItem(statusItem, prA, null, ValueType.TEXT, AggregationType.NONE, null);
    qiStatus.setProgramStage(psA);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .addItem(qiDate) // stageA.EVENT_DATE
            .addItem(qiStatus) // stageA.EVENT_STATUS - different identifier, same stage
            .build();

    // Should not throw - different identifiers are allowed for the same stage
    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);
    assertNull(error);
  }

  @Test
  void validateFailsWhenMultipleStagesUsed() {
    ProgramStage psA = createProgramStage('A', prA);
    ProgramStage psB = createProgramStage('B', prA);

    BaseDimensionalItemObject item =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);

    QueryItem qi1 = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi1.setProgramStage(psA);

    QueryItem qi2 = new QueryItem(item, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qi2.setProgramStage(psB);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withEndpointItem(RequestTypeAware.EndpointItem.EVENT)
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .addItem(qi1) // stageA.EVENT_DATE
            .addItem(qi2) // stageB.EVENT_DATE - different stage
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7244, error.getErrorCode());
  }

  @Test
  void validateFailsWhenMixedStagesForDataElements() {
    ProgramStage psA = createProgramStage('A', prA);
    ProgramStage psB = createProgramStage('B', prA);

    QueryItem qi1 = new QueryItem(deA, prA, null, ValueType.TEXT, AggregationType.NONE, null);
    qi1.setProgramStage(psA);

    QueryItem qi2 = new QueryItem(deB, prA, null, ValueType.TEXT, AggregationType.NONE, null);
    qi2.setProgramStage(psB);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withEndpointItem(RequestTypeAware.EndpointItem.EVENT)
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .addItem(qi1) // stageA.dataElementA
            .addItem(qi2) // stageB.dataElementB - different stage
            .build();

    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);

    assertEquals(ErrorCode.E7244, error.getErrorCode());
  }

  @Test
  void validateSucceedsWithSingleStageMultipleDimensions() {
    ProgramStage psA = createProgramStage('A', prA);

    BaseDimensionalItemObject dateItem =
        new BaseDimensionalItemObject(EventAnalyticsColumnName.OCCURRED_DATE_COLUMN_NAME);
    QueryItem qiDate =
        new QueryItem(dateItem, prA, null, ValueType.DATE, AggregationType.NONE, null);
    qiDate.setProgramStage(psA);
    qiDate.addFilter(new QueryFilter(QueryOperator.GE, "2020-01-01"));

    QueryItem qiDataElement =
        new QueryItem(deA, prA, null, ValueType.TEXT, AggregationType.NONE, null);
    qiDataElement.setProgramStage(psA);

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withOrganisationUnits(List.of(ouA))
            .addItem(qiDate) // stageA.EVENT_DATE
            .addItem(qiDataElement) // stageA.dataElement - same stage
            .build();

    // Should not throw - same stage is allowed
    ErrorMessage error = eventQueryValidator.validateForErrorMessage(params);
    assertNull(error);
  }

  /**
   * Asserts whether the given error code is thrown by the query validator for the given query.
   *
   * @param errorCode the {@link ErrorCode}.
   * @param params the {@link DataQueryParams}.
   */
  @Test
  void validateFailureEnrollmentOuSortWithoutEnrollmentOu() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .addAscSortItem(
                new QueryItem(
                    new BaseDimensionalItemObject(ColumnHeader.ENROLLMENT_OU_NAME.getItem())))
            .build();

    assertValidationError(ErrorCode.E7246, params);
  }

  @Test
  void validateSuccessEnrollmentOuSortWithEnrollmentOuDimension() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withProgram(prA)
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withEnrollmentOuDimension(List.of(ouA))
            .addAscSortItem(
                new QueryItem(
                    new BaseDimensionalItemObject(ColumnHeader.ENROLLMENT_OU_NAME.getItem())))
            .build();

    eventQueryValidator.validate(params);
  }

  @Test
  void validateFailsEventCategoryNotInProgramCategoryCombo() {
    Category category = createCategory('A');

    EventQueryParams params =
        categoryQuery(EndpointItem.EVENT).addDimension(categoryDimension(category)).build();

    assertValidationError(ErrorCode.E7268, params);
  }

  @Test
  void validateFailsEnrollmentCategoryFilterNotInProgramCategoryCombo() {
    Category category = createCategory('A');

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT).addFilter(categoryDimension(category)).build();

    assertValidationError(ErrorCode.E7268, params);
  }

  @Test
  void validateFailsStageCategoryNotInProgramCategoryCombo() {
    Category category = createCategory('A');
    ProgramStage psA = createProgramStage('A', prA);

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addDimension(stageDimension(psA, category.getUid(), DimensionType.CATEGORY))
            .build();

    assertValidationError(ErrorCode.E7272, params);
  }

  @Test
  void validateSuccessEventCategoryInProgramCategoryCombo() {
    Category category = createCategory('A');
    prA.setCategoryCombo(createCategoryCombo('A', category));

    EventQueryParams params =
        categoryQuery(EndpointItem.EVENT).addDimension(categoryDimension(category)).build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateSuccessEnrollmentCategoryInEnrollmentCategoryCombo() {
    Category category = createCategory('A');
    prA.setEnrollmentCategoryCombo(createCategoryCombo('A', category));

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT).addDimension(categoryDimension(category)).build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateSuccessEnrollmentCategoryOnlyInEventCategoryCombo() {
    // The enrollment analytics table keeps the columns of the (event) category combo
    Category eventCategory = createCategory('A');
    Category enrollmentCategory = createCategory('B');
    prA.setCategoryCombo(createCategoryCombo('A', eventCategory));
    prA.setEnrollmentCategoryCombo(createCategoryCombo('B', enrollmentCategory));

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addDimension(categoryDimension(eventCategory))
            .build();

    assertNotNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateFailsEnrollmentCategoryInNoCategoryComboOfProgram() {
    Category eventCategory = createCategory('A');
    Category enrollmentCategory = createCategory('B');
    Category otherCategory = createCategory('C');
    prA.setCategoryCombo(createCategoryCombo('A', eventCategory));
    prA.setEnrollmentCategoryCombo(createCategoryCombo('B', enrollmentCategory));

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addDimension(categoryDimension(otherCategory))
            .build();

    assertValidationError(ErrorCode.E7268, params);
  }

  @Test
  void validateSuccessEnrollmentStageCategoryInEventCategoryCombo() {
    Category eventCategory = createCategory('A');
    Category enrollmentCategory = createCategory('B');
    prA.setCategoryCombo(createCategoryCombo('A', eventCategory));
    prA.setEnrollmentCategoryCombo(createCategoryCombo('B', enrollmentCategory));
    ProgramStage psA = createProgramStage('A', prA);

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addDimension(stageDimension(psA, eventCategory.getUid(), DimensionType.CATEGORY))
            .build();

    assertNotNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateFailsEventCategoryOnlyInEnrollmentCategoryCombo() {
    Category category = createCategory('A');
    prA.setEnrollmentCategoryCombo(createCategoryCombo('A', category));

    EventQueryParams params =
        categoryQuery(EndpointItem.EVENT).addDimension(categoryDimension(category)).build();

    assertValidationError(ErrorCode.E7268, params);
  }

  @Test
  void validateFailsEnrollmentStageCategoryInEnrollmentCategoryCombo() {
    Category category = createCategory('A');
    prA.setEnrollmentCategoryCombo(createCategoryCombo('A', category));
    ProgramStage psA = createProgramStage('A', prA);

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addDimension(stageDimension(psA, category.getUid(), DimensionType.CATEGORY))
            .build();

    assertValidationError(ErrorCode.E7272, params);
  }

  @Test
  void validateSuccessEventStageCategoryInProgramCategoryCombo() {
    Category category = createCategory('A');
    prA.setCategoryCombo(createCategoryCombo('A', category));
    ProgramStage psA = createProgramStage('A', prA);

    EventQueryParams params =
        categoryQuery(EndpointItem.EVENT)
            .addDimension(stageDimension(psA, category.getUid(), DimensionType.CATEGORY))
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateSuccessEnrollmentAttributeCategoryFilterNotInProgramCategoryCombo() {
    Category category = createAttributeCategory();

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addFilter(
                new BaseDimensionalObject(
                    category.getUid(),
                    DimensionType.CATEGORY,
                    List.copyOf(category.getCategoryOptions())))
            .build();

    assertNotNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateFailsEnrollmentAttributeCategoryDimensionNotInProgramCategoryCombo() {
    Category category = createAttributeCategory();

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addDimension(
                new BaseDimensionalObject(
                    category.getUid(),
                    DimensionType.CATEGORY,
                    List.copyOf(category.getCategoryOptions())))
            .build();

    assertValidationError(ErrorCode.E7268, params);
  }

  @Test
  void validateFailsEventAttributeCategoryFilterNotInProgramCategoryCombo() {
    Category category = createAttributeCategory();

    EventQueryParams params =
        categoryQuery(EndpointItem.EVENT)
            .addFilter(
                new BaseDimensionalObject(
                    category.getUid(),
                    DimensionType.CATEGORY,
                    List.copyOf(category.getCategoryOptions())))
            .build();

    assertValidationError(ErrorCode.E7268, params);
  }

  @Test
  void validateSuccessCategoryWithoutProgram() {
    Category category = createCategory('A');

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
            .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
            .withOrganisationUnits(List.of(ouA))
            .addDimension(categoryDimension(category))
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateFailsEnrollmentCategoryOptionGroupSet() {
    CategoryOptionGroupSet cogs = createCategoryOptionGroupSet('A');

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addDimension(
                new BaseDimensionalObject(
                    cogs.getUid(), DimensionType.CATEGORY_OPTION_GROUP_SET, List.of()))
            .build();

    assertValidationError(ErrorCode.E7269, params);
  }

  @Test
  void validateFailsEnrollmentStageCategoryOptionGroupSet() {
    CategoryOptionGroupSet cogs = createCategoryOptionGroupSet('A');
    ProgramStage psA = createProgramStage('A', prA);

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addDimension(
                stageDimension(psA, cogs.getUid(), DimensionType.CATEGORY_OPTION_GROUP_SET))
            .build();

    assertValidationError(ErrorCode.E7269, params);
  }

  @Test
  void validateSuccessEventCategoryOptionGroupSet() {
    CategoryOptionGroupSet cogs = createCategoryOptionGroupSet('A');

    EventQueryParams params =
        categoryQuery(EndpointItem.EVENT)
            .addDimension(
                new BaseDimensionalObject(
                    cogs.getUid(),
                    DimensionType.CATEGORY_OPTION_GROUP_SET,
                    List.of(createCategoryOptionGroup('A'))))
            .build();

    assertNull(eventQueryValidator.validateForErrorMessage(params));
  }

  @Test
  void validateFailsEnrollmentCategoryWithoutItems() {
    Category category = createCategory('A');
    prA.setEnrollmentCategoryCombo(createCategoryCombo('A', category));

    EventQueryParams params =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addDimension(dimensionWithoutItems(category.getUid(), DimensionType.CATEGORY))
            .build();

    assertValidationError(ErrorCode.E7124, params);
  }

  @Test
  void validateFailsEventCategoryFilterWithoutItems() {
    Category category = createCategory('A');
    prA.setCategoryCombo(createCategoryCombo('A', category));

    EventQueryParams params =
        categoryQuery(EndpointItem.EVENT)
            .addFilter(dimensionWithoutItems(category.getUid(), DimensionType.CATEGORY))
            .build();

    assertValidationError(ErrorCode.E7124, params);
  }

  @ParameterizedTest
  @EnumSource(
      value = DimensionType.class,
      names = {"CATEGORY_OPTION_GROUP_SET", "ORGANISATION_UNIT_GROUP_SET"})
  void validateFailsEventGroupSetWithoutItems(DimensionType type) {
    EventQueryParams params =
        categoryQuery(EndpointItem.EVENT)
            .addDimension(dimensionWithoutItems("C31vHZqu0qU", type))
            .build();

    assertValidationError(ErrorCode.E7124, params);
  }

  @Test
  void validateReportsUnsupportedDimensionBeforeMissingItems() {
    EventQueryParams cogsParams =
        categoryQuery(EndpointItem.ENROLLMENT)
            .addFilter(
                dimensionWithoutItems("C31vHZqu0qU", DimensionType.CATEGORY_OPTION_GROUP_SET))
            .build();
    EventQueryParams categoryParams =
        categoryQuery(EndpointItem.EVENT)
            .addFilter(dimensionWithoutItems("LFsZ8v5v7rq", DimensionType.CATEGORY))
            .build();

    assertValidationError(ErrorCode.E7269, cogsParams);
    assertValidationError(ErrorCode.E7268, categoryParams);
  }

  private static BaseDimensionalObject dimensionWithoutItems(String uid, DimensionType type) {
    return new BaseDimensionalObject(uid, type, List.of());
  }

  private EventQueryParams.Builder categoryQuery(EndpointItem endpoint) {
    return new EventQueryParams.Builder()
        .withEndpointItem(endpoint)
        .withProgram(prA)
        .withStartDate(new DateTime(2010, 6, 1, 0, 0).toDate())
        .withEndDate(new DateTime(2012, 3, 20, 0, 0).toDate())
        .withOrganisationUnits(List.of(ouA));
  }

  private BaseDimensionalObject categoryDimension(Category category) {
    return new BaseDimensionalObject(
        category.getUid(), DimensionType.CATEGORY, List.of(createCategoryOption('A')));
  }

  /** Creates an attribute category, the kind used for user category dimension constraints. */
  private Category createAttributeCategory() {
    Category category = createCategory('A', createCategoryOption('A'));
    category.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    return category;
  }

  /** Builds a stage-prefixed dimension the way {@code DefaultDataQueryService} does. */
  private BaseDimensionalObject stageDimension(
      ProgramStage stage, String dimensionUid, DimensionType type) {
    BaseDimensionalObject dimension = new BaseDimensionalObject();
    dimension.setUid(stage.getUid() + "." + dimensionUid);
    dimension.setDimensionType(type);
    dimension.setDimensionName(dimensionUid);
    dimension.setItems(List.of(createCategoryOption('A')));
    dimension.setProgramStage(stage);
    return dimension;
  }

  private void assertValidationError(ErrorCode errorCode, EventQueryParams params) {
    IllegalQueryException ex =
        assertThrows(IllegalQueryException.class, () -> eventQueryValidator.validate(params));
    assertEquals(errorCode, ex.getErrorCode());
  }
}
