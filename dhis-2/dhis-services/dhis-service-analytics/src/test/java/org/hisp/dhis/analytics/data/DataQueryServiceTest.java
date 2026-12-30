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
package org.hisp.dhis.analytics.data;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hisp.dhis.common.UserOrgUnitType.DATA_OUTPUT;
import static org.hisp.dhis.test.TestBase.createOrganisationUnit;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.hisp.dhis.analytics.AnalyticsSecurityManager;
import org.hisp.dhis.analytics.DataQueryParams;
import org.hisp.dhis.category.Category;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.category.CategoryOptionGroupSet;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DataQueryRequest;
import org.hisp.dhis.common.DimensionType;
import org.hisp.dhis.common.DimensionalObject;
import org.hisp.dhis.common.DisplayProperty;
import org.hisp.dhis.common.IdScheme;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.common.IllegalQueryException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.user.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class DataQueryServiceTest {

  private static final String CATEGORY_UID = "LFsZ8v5v7rq";

  @Mock private DimensionalObjectProvider dimensionalObjectProducer;

  @Mock private IdentifiableObjectManager idObjectManager;

  @Mock private AnalyticsSecurityManager analyticsSecurityManager;

  @InjectMocks private DefaultDataQueryService dataQueryService;

  @Test
  void testGetUserOrgUnitsWithExplicitlyDefinedAnalyticsOrganisationUnits() {
    OrganisationUnit ouB = createOrganisationUnit('B');
    OrganisationUnit ouC = createOrganisationUnit('C');
    OrganisationUnit ouD = createOrganisationUnit('D');
    DataQueryParams dataQueryParams =
        DataQueryParams.newBuilder().withUserOrgUnitType(DATA_OUTPUT).build();
    User currentUser = mock(User.class);
    when(currentUser.getDataViewOrganisationUnits()).thenReturn(Set.of(ouB, ouC, ouD));
    when(analyticsSecurityManager.getCurrentUser(dataQueryParams)).thenReturn(currentUser);

    List<OrganisationUnit> userOrgUnits = dataQueryService.getUserOrgUnits(dataQueryParams, null);

    assertEquals(3, userOrgUnits.size());
    assertThat(
        userOrgUnits.stream().map(IdentifiableObject::getName).toList(),
        containsInAnyOrder("OrganisationUnitB", "OrganisationUnitC", "OrganisationUnitD"));
  }

  @Test
  void testGetUserOrgUnitsWithNoAnalyticsOrganisationUnitsDefined() {
    DataQueryParams dataQueryParams =
        DataQueryParams.newBuilder().withUserOrgUnitType(DATA_OUTPUT).build();
    User currentUser = mock(User.class);
    when(currentUser.getDataViewOrganisationUnits()).thenReturn(Set.of());
    when(analyticsSecurityManager.getCurrentUser(dataQueryParams)).thenReturn(currentUser);

    List<OrganisationUnit> userOrgUnits = dataQueryService.getUserOrgUnits(dataQueryParams, null);

    assertEquals(0, userOrgUnits.size());
  }

  @Test
  void testGetUserOrgUnitsWithNoneOrganisationUnitDefined() {
    DataQueryParams dataQueryParams =
        DataQueryParams.newBuilder().withUserOrgUnitType(DATA_OUTPUT).build();

    List<OrganisationUnit> userOrgUnits = dataQueryService.getUserOrgUnits(dataQueryParams, null);

    assertEquals(0, userOrgUnits.size());
  }

  @Test
  void testStageSpecificCategoryOptionGroupSetDimensionHasDisplayName() {
    String stageUid = "kO3z4Dhc038";
    String cogsUid = "C31vHZqu0qU";
    String dimension = stageUid + "." + cogsUid;

    Program program = new Program();
    program.setUid("bMcwwoVnbSR");

    ProgramStage programStage = new ProgramStage();
    programStage.setUid(stageUid);
    programStage.setProgram(program);

    CategoryOptionGroupSet cogs = new CategoryOptionGroupSet();
    cogs.setUid(cogsUid);
    cogs.setName("Funding Partner");
    cogs.setDataDimension(true);

    when(idObjectManager.getObject(ProgramStage.class, IdScheme.UID, stageUid))
        .thenReturn(programStage);
    when(idObjectManager.getObject(Category.class, IdScheme.UID, cogsUid)).thenReturn(null);
    when(idObjectManager.getObject(CategoryOptionGroupSet.class, IdScheme.UID, cogsUid))
        .thenReturn(cogs);

    DimensionalObject result =
        dataQueryService.getDimension(
            dimension, List.of(), new Date(), List.of(), false, DisplayProperty.NAME, IdScheme.UID);

    assertNotNull(result);
    assertEquals(dimension, result.getDimension());
    assertEquals(cogsUid, result.getDimensionName());
    assertEquals(DimensionType.CATEGORY_OPTION_GROUP_SET, result.getDimensionType());
    assertEquals("Funding Partner", result.getDisplayProperty(DisplayProperty.NAME));
  }

  @Test
  void testDimensionWithoutValidItemsIsRejected() {
    mockDynamicDimension(List.of("invalidUID"), List.of());

    DataQueryRequest request =
        DataQueryRequest.newBuilder().dimension(Set.of(CATEGORY_UID + ":invalidUID")).build();

    assertNoValidItems(CATEGORY_UID, () -> dataQueryService.getFromRequest(request));
  }

  @Test
  void testFilterWithoutValidItemsIsRejected() {
    mockDynamicDimension(List.of("invalidUID"), List.of());

    DataQueryRequest request =
        DataQueryRequest.newBuilder().filter(Set.of(CATEGORY_UID + ":invalidUID")).build();

    assertNoValidItems(CATEGORY_UID, () -> dataQueryService.getFromRequest(request));
  }

  @Test
  void testDimensionWithoutReadableItemsIsRejected() {
    mockDynamicDimension(List.of(), List.of());

    DataQueryRequest request =
        DataQueryRequest.newBuilder().dimension(Set.of(CATEGORY_UID)).build();

    assertNoValidItems(CATEGORY_UID, () -> dataQueryService.getFromRequest(request));
  }

  @Test
  void testDimensionWithSomeValidItemsIsAccepted() {
    CategoryOption option = new CategoryOption("OptionA");
    mockDynamicDimension(List.of("optionAUid1", "invalidUID"), List.of(option));

    DataQueryRequest request =
        DataQueryRequest.newBuilder()
            .dimension(Set.of(CATEGORY_UID + ":optionAUid1;invalidUID"))
            .build();

    DataQueryParams params = dataQueryService.getFromRequest(request);

    assertEquals(List.of(option), params.getDimension(CATEGORY_UID).getItems());
  }

  @ParameterizedTest
  @ValueSource(strings = {"co", "ao"})
  void testOptionComboDimensionWithoutValidItemsIsRejected(String dimension) {
    assertNoValidItems(dimension, () -> getDimension(dimension, List.of("invalidUID")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"co", "ao"})
  void testOptionComboDimensionWithAllItemsIsAccepted(String dimension) {
    assertTrue(getDimension(dimension, List.of()).getItems().isEmpty());
    assertTrue(getDimension(dimension, List.of("ALL_ITEMS")).getItems().isEmpty());
  }

  @Test
  void testOptionComboDimensionWithSomeValidItemsIsAccepted() {
    CategoryOptionCombo optionCombo = new CategoryOptionCombo();
    when(idObjectManager.getObject(CategoryOptionCombo.class, IdScheme.UID, "invalidUID"))
        .thenReturn(null);
    when(idObjectManager.getObject(CategoryOptionCombo.class, IdScheme.UID, "optComboUid"))
        .thenReturn(optionCombo);

    DimensionalObject result = getDimension("co", List.of("invalidUID", "optComboUid"));

    assertEquals(List.of(optionCombo), result.getItems());
  }

  @Test
  void testOrgUnitGroupDimensionWithoutValidItemsIsRejected() {
    List<String> items = List.of("invalidUID");
    when(dimensionalObjectProducer.getOrgUnitGroupDimension(items, IdScheme.UID))
        .thenReturn(
            new BaseDimensionalObject("oug", DimensionType.ORGANISATION_UNIT_GROUP, List.of()));

    assertNoValidItems("oug", () -> getDimension("oug", items));
  }

  @Test
  void testStageSpecificDimensionWithoutValidItemsIsRejected() {
    String stageUid = "kO3z4Dhc038";
    String dimension = stageUid + "." + CATEGORY_UID;
    Category category = new Category();
    category.setUid(CATEGORY_UID);
    category.setDataDimension(true);

    when(idObjectManager.getObject(ProgramStage.class, IdScheme.UID, stageUid))
        .thenReturn(new ProgramStage());
    when(idObjectManager.getObject(Category.class, IdScheme.UID, CATEGORY_UID))
        .thenReturn(category);

    assertNoValidItems(dimension, () -> getDimension(dimension, List.of("invalidUID")));
  }

  @Test
  void testDimensionWithoutValidItemsIsReturnedWhenNullIsAllowed() {
    // Event and enrollment queries validate the dimension later, with more specific errors
    List<String> items = List.of("invalidUID");
    mockDynamicDimension(items, List.of());

    DimensionalObject result =
        dataQueryService.getDimension(
            CATEGORY_UID, items, (Date) null, List.of(), true, null, IdScheme.UID);

    assertEquals(CATEGORY_UID, result.getDimension());
    assertTrue(result.getItems().isEmpty());
  }

  private void mockDynamicDimension(List<String> items, List<CategoryOption> resolvedItems) {
    when(dimensionalObjectProducer.getDynamicDimension(CATEGORY_UID, items, null, IdScheme.UID))
        .thenReturn(
            Optional.of(
                new BaseDimensionalObject(CATEGORY_UID, DimensionType.CATEGORY, resolvedItems)));
  }

  private DimensionalObject getDimension(String dimension, List<String> items) {
    return dataQueryService.getDimension(
        dimension, items, new Date(), List.of(), false, DisplayProperty.NAME, IdScheme.UID);
  }

  private static void assertNoValidItems(String dimension, Executable executable) {
    IllegalQueryException ex = assertThrows(IllegalQueryException.class, executable);
    assertEquals(ErrorCode.E7124, ex.getErrorCode());
    assertTrue(ex.getMessage().contains(dimension));
  }
}
