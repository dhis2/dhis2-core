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
package org.hisp.dhis.analytics.security;

import static org.hisp.dhis.common.DimensionConstants.ORGUNIT_DIM_ID;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import org.hisp.dhis.analytics.event.EventQueryParams;
import org.hisp.dhis.analytics.event.data.DefaultEventQueryValidator;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DataDimensionType;
import org.hisp.dhis.common.DimensionService;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.common.RequestTypeAware.EndpointItem;
import org.hisp.dhis.dataapproval.DataApprovalLevelService;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.test.TestBase;
import org.hisp.dhis.user.CurrentUserUtil;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.hisp.dhis.user.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DefaultAnalyticsSecurityManagerTest extends TestBase {

  @Mock private DataApprovalLevelService approvalLevelService;
  @Mock private SystemSettingsProvider settingsProvider;
  @Mock private DimensionService dimensionService;
  @Mock private AclService aclService;
  @Mock private UserService userService;
  @Mock private User currentUser;

  @InjectMocks private DefaultAnalyticsSecurityManager securityManager;

  private OrganisationUnit ouA;
  private OrganisationUnit ouB;

  @BeforeEach
  void setUp() {
    ouA = createOrganisationUnit('A');
    ouB = createOrganisationUnit('B');

    lenient().when(userService.getUserByUsername(nullable(String.class))).thenReturn(currentUser);
    lenient().when(currentUser.isSuper()).thenReturn(true);
    lenient().when(currentUser.getDimensionConstraints()).thenReturn(Set.of());
    lenient().when(currentUser.hasDataViewOrganisationUnit()).thenReturn(true);
    lenient().when(currentUser.getDataViewOrganisationUnits()).thenReturn(Set.of(ouB));
    lenient().when(currentUser.getUsername()).thenReturn("tester");

    UserDetails currentUserDetails =
        UserDetails.empty().username("tester").userDataOrgUnitIds(Set.of(ouB.getUid())).build();
    CurrentUserUtil.injectUserInSecurityContext(currentUserDetails);
  }

  @AfterEach
  void tearDown() {
    CurrentUserUtil.clearSecurityContext();
  }

  @Test
  void shouldNotAssignDefaultOuConstraintWhenEnrollmentOuIsUsedWithoutExplicitOu() {
    EventQueryParams params =
        new EventQueryParams.Builder().withEnrollmentOuFilter(List.of(ouA)).build();

    EventQueryParams constrained = securityManager.withUserConstraints(params);

    assertTrue(constrained.getDimensionOrFilterItems(ORGUNIT_DIM_ID).isEmpty());
    assertTrue(constrained.hasEnrollmentOu());
  }

  @Test
  void shouldKeepExplicitOuWhenEnrollmentOuIsAlsoUsed() {
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withOrganisationUnits(List.of(ouA))
            .withEnrollmentOuFilter(List.of(ouB))
            .build();

    EventQueryParams constrained = securityManager.withUserConstraints(params);
    List<DimensionalItemObject> constrainedOus =
        constrained.getDimensionOrFilterItems(ORGUNIT_DIM_ID);

    assertEquals(1, constrainedOus.size());
    assertEquals(ouA.getUid(), constrainedOus.get(0).getUid());
  }

  /**
   * REGISTRATION_OU deliberately does not suppress the data view constraint the way ENROLLMENT_OU
   * does, so an OU-less request is still clipped to the caller's scope.
   */
  @Test
  void shouldAssignDefaultOuConstraintWhenRegistrationOuIsUsedWithoutExplicitOu() {
    EventQueryParams params =
        new EventQueryParams.Builder().withRegistrationOuFilter(List.of(ouB)).build();

    EventQueryParams constrained = securityManager.withUserConstraints(params);
    List<DimensionalItemObject> constrainedOus =
        constrained.getDimensionOrFilterItems(ORGUNIT_DIM_ID);

    assertEquals(1, constrainedOus.size());
    assertEquals(ouB.getUid(), constrainedOus.get(0).getUid());
  }

  @Test
  void shouldRejectRegistrationOuDimensionOutsideDataViewScope() {
    EventQueryParams params =
        new EventQueryParams.Builder().withRegistrationOuDimension(List.of(ouA)).build();

    IllegalQueryException exception =
        assertThrows(IllegalQueryException.class, () -> securityManager.decideAccess(params));

    assertEquals(ErrorCode.E7120, exception.getErrorCode());
  }

  @Test
  void shouldRejectRegistrationOuFilterOutsideDataViewScope() {
    EventQueryParams params =
        new EventQueryParams.Builder().withRegistrationOuFilter(List.of(ouA)).build();

    IllegalQueryException exception =
        assertThrows(IllegalQueryException.class, () -> securityManager.decideAccess(params));

    assertEquals(ErrorCode.E7120, exception.getErrorCode());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void shouldRejectOuFiltersWhenAnyIsOutsideDataViewScope(boolean outsideFilterFirst) {
    List<OrganisationUnit> filterOrder = outsideFilterFirst ? List.of(ouA, ouB) : List.of(ouB, ouA);
    EventQueryParams.Builder params = new EventQueryParams.Builder();
    for (OrganisationUnit orgUnit : filterOrder) {
      params.addFilter(
          new BaseDimensionalObject(
              ORGUNIT_DIM_ID, DimensionType.ORGANISATION_UNIT, List.of(orgUnit)));
    }

    IllegalQueryException exception =
        assertThrows(
            IllegalQueryException.class, () -> securityManager.decideAccess(params.build()));

    assertEquals(ErrorCode.E7120, exception.getErrorCode());
  }

  @Test
  void shouldAcceptRegistrationOuWithinDataViewScope() {
    EventQueryParams params =
        new EventQueryParams.Builder().withRegistrationOuDimension(List.of(ouB)).build();

    assertDoesNotThrow(() -> securityManager.decideAccess(params));
  }

  @Test
  void shouldAssignDefaultOuConstraintWhenNoOuAndNoEnrollmentOuAreProvided() {
    EventQueryParams params = new EventQueryParams.Builder().build();

    EventQueryParams constrained = securityManager.withUserConstraints(params);
    List<DimensionalItemObject> constrainedOus =
        constrained.getDimensionOrFilterItems(ORGUNIT_DIM_ID);

    assertEquals(1, constrainedOus.size());
    assertEquals(ouB.getUid(), constrainedOus.get(0).getUid());
  }

  @Test
  void shouldApplyEventCategoryConstraintsInEventQuery() {
    CategoryOption eventOption = createCategoryOption('A');
    Category eventCategory = createCategory('A', eventOption);
    Category enrollmentCategory = createCategory('E', createCategoryOption('E'));
    Program program = programWithCategoryCombos(eventCategory, enrollmentCategory);

    when(currentUser.isSuper()).thenReturn(false);
    when(dimensionService.getCanReadDimensionItems(eventCategory.getUid()))
        .thenReturn(List.of(eventOption));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withEndpointItem(EndpointItem.EVENT)
            .withProgram(program)
            .withOrganisationUnits(List.of(ouB))
            .build();

    EventQueryParams constrained = securityManager.withUserConstraints(params);

    assertEquals(
        List.of(eventOption), constrained.getDimensionOrFilterItems(eventCategory.getUid()));
    assertTrue(constrained.isCategoryConstraintDimension(eventCategory.getUid()));
    assertFalse(constrained.hasDimensionOrFilter(enrollmentCategory.getUid()));
  }

  @Test
  void shouldApplyOnlyEnrollmentCategoryConstraintsInEnrollmentQuery() {
    Category eventCategory = createCategory('A', createCategoryOption('A'));
    CategoryOption enrollmentOption = createCategoryOption('E');
    Category enrollmentCategory = createCategory('E', enrollmentOption);
    Program program = programWithCategoryCombos(eventCategory, enrollmentCategory);

    when(currentUser.isSuper()).thenReturn(false);
    when(dimensionService.getCanReadDimensionItems(enrollmentCategory.getUid()))
        .thenReturn(List.of(enrollmentOption));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withEndpointItem(EndpointItem.ENROLLMENT)
            .withProgram(program)
            .withOrganisationUnits(List.of(ouB))
            .build();

    EventQueryParams constrained = securityManager.withUserConstraints(params);

    // The constraint on the enrollment category combo is added and marked, so that enrollments
    // with the default attribute option combo still pass it. The (event) category combo is not a
    // dimension of enrollment queries, so it gets no constraint.
    assertEquals(
        List.of(enrollmentOption),
        constrained.getDimensionOrFilterItems(enrollmentCategory.getUid()));
    assertTrue(constrained.isCategoryConstraintDimension(enrollmentCategory.getUid()));
    assertFalse(constrained.hasDimensionOrFilter(eventCategory.getUid()));
  }

  @Test
  void shouldPassValidationAfterApplyingUserConstraintsInEnrollmentQuery() {
    // Program with a non-default event category combo (category A) and a non-default
    // enrollment category combo (category E)
    CategoryOption eventOption = createCategoryOption('A');
    Category eventCategory = createCategory('A', eventOption);
    CategoryOption enrollmentOption = createCategoryOption('E');
    Category enrollmentCategory = createCategory('E', enrollmentOption);
    Program program = programWithCategoryCombos(eventCategory, enrollmentCategory);

    // A non-superuser who can read one option of each category
    when(currentUser.isSuper()).thenReturn(false);
    when(dimensionService.getCanReadDimensionItems(enrollmentCategory.getUid()))
        .thenReturn(List.of(enrollmentOption));

    // A plain enrollment query: no category in the request
    EventQueryParams params =
        new EventQueryParams.Builder()
            .withEndpointItem(EndpointItem.ENROLLMENT)
            .withProgram(program)
            .withOrganisationUnits(List.of(ouB))
            .withStartDate(getDate(2024, 1, 1))
            .withEndDate(getDate(2024, 12, 31))
            .build();

    EventQueryParams constrained = securityManager.withUserConstraints(params);
    assertTrue(constrained.hasDimensionOrFilter(enrollmentCategory.getUid()));

    DefaultEventQueryValidator validator = new DefaultEventQueryValidator(null);
    assertDoesNotThrow(() -> validator.validate(constrained));
  }

  @Test
  void shouldApplyUserCategoryConstraintInEnrollmentCategoryComboInEnrollmentQuery() {
    CategoryOption eventOption = createCategoryOption('A');
    Category eventCategory = createCategory('A', eventOption);
    CategoryOption enrollmentOption = createCategoryOption('E');
    Category enrollmentCategory = createCategory('E', enrollmentOption);
    Category otherCategory = createCategory('R', createCategoryOption('R'));
    Program program = programWithCategoryCombos(eventCategory, enrollmentCategory);

    when(currentUser.isSuper()).thenReturn(false);
    when(currentUser.getDimensionConstraints()).thenReturn(Set.of(enrollmentCategory));
    when(dimensionService.getCanReadDimensionItems(enrollmentCategory.getUid()))
        .thenReturn(List.of(enrollmentOption));

    EventQueryParams params =
        new EventQueryParams.Builder()
            .withEndpointItem(EndpointItem.ENROLLMENT)
            .withProgram(program)
            .withOrganisationUnits(List.of(ouB))
            .withStartDate(getDate(2024, 1, 1))
            .withEndDate(getDate(2024, 12, 31))
            .build();

    EventQueryParams constrained = securityManager.withUserConstraints(params);

    assertEquals(
        List.of(enrollmentOption),
        constrained.getDimensionOrFilterItems(enrollmentCategory.getUid()));
    assertTrue(constrained.isCategoryConstraintDimension(enrollmentCategory.getUid()));
    assertFalse(constrained.hasDimensionOrFilter(eventCategory.getUid()));
    assertFalse(constrained.hasDimensionOrFilter(otherCategory.getUid()));

    DefaultEventQueryValidator validator = new DefaultEventQueryValidator(null);
    assertDoesNotThrow(() -> validator.validate(constrained));
  }

  @Test
  void shouldRejectConstrainedCategoryRequestedWithoutValidItems() {
    Category category = createCategory('E', createCategoryOption('E'));
    EventQueryParams params = enrollmentQueryWithEmptyCategory(category, false);

    IllegalQueryException ex =
        assertThrows(
            IllegalQueryException.class, () -> securityManager.withUserConstraints(params));

    assertEquals(ErrorCode.E7124, ex.getErrorCode());
  }

  @Test
  void shouldConstrainCategoryRequestedWithAllItems() {
    CategoryOption option = createCategoryOption('E');
    Category category = createCategory('E', option);
    EventQueryParams params = enrollmentQueryWithEmptyCategory(category, true);
    when(dimensionService.getCanReadDimensionItems(category.getUid())).thenReturn(List.of(option));

    EventQueryParams constrained = securityManager.withUserConstraints(params);

    assertEquals(List.of(option), constrained.getDimensionOrFilterItems(category.getUid()));
  }

  private EventQueryParams enrollmentQueryWithEmptyCategory(Category category, boolean allItems) {
    when(currentUser.isSuper()).thenReturn(false);
    Program program =
        programWithCategoryCombos(createCategory('A', createCategoryOption('A')), category);

    return new EventQueryParams.Builder()
        .withEndpointItem(EndpointItem.ENROLLMENT)
        .withProgram(program)
        .withOrganisationUnits(List.of(ouB))
        .addDimension(
            new BaseDimensionalObject(
                category.getUid(), DimensionType.CATEGORY, null, "Category", List.of(), allItems))
        .build();
  }

  private Program programWithCategoryCombos(Category eventCategory, Category enrollmentCategory) {
    eventCategory.setDataDimensionType(DataDimensionType.ATTRIBUTE);
    enrollmentCategory.setDataDimensionType(DataDimensionType.ATTRIBUTE);

    Program program = createProgram('A');
    program.setCategoryCombo(createCategoryCombo('A', eventCategory));
    program.setEnrollmentCategoryCombo(createCategoryCombo('E', enrollmentCategory));
    return program;
  }
}
