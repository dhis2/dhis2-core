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
package org.hisp.dhis.user;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.hisp.dhis.attribute.AttributeService;
import org.hisp.dhis.cache.CacheProvider;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ErrorReport;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.i18n.I18nManager;
import org.hisp.dhis.message.MessageSender;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.security.PasswordManager;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.setting.SystemSettings;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.web.client.RestTemplate;

/**
 * Tests that the user and user role authorization checks of {@link DefaultUserService} load what
 * they need once [DHIS2-21665]: groups only when the group authority is held, and in one call; a
 * stored role only once; the organisation units of a user in one call.
 *
 * @author Morten Svanaes
 */
@ExtendWith(MockitoExtension.class)
class UserAuthorizationLookupTest {

  private DefaultUserService userService;

  @Mock private UserSettingsService userSettingsService;
  @Mock private RestTemplate restTemplate;
  @Mock private MessageSender emailMessageSender;
  @Mock private I18nManager i18nManager;
  @Mock private ObjectMapper jsonMapper;
  @Mock private UserStore userStore;
  @Mock private UserGroupService userGroupService;
  @Mock private UserRoleStore userRoleStore;
  @Mock private SystemSettingsProvider settingsProvider;
  @Mock private CacheProvider cacheProvider;
  @Mock private PasswordManager passwordManager;
  @Mock private AclService aclService;
  @Mock private OrganisationUnitService organisationUnitService;
  @Mock private AttributeService attributeService;
  @Mock private UserDetails currentUser;
  @Mock private SystemSettings settings;

  @BeforeEach
  void setUp() {
    userService =
        new DefaultUserService(
            userSettingsService,
            restTemplate,
            emailMessageSender,
            i18nManager,
            jsonMapper,
            userStore,
            userGroupService,
            userRoleStore,
            settingsProvider,
            cacheProvider,
            passwordManager,
            aclService,
            organisationUnitService,
            new SessionRegistryImpl(),
            attributeService);
  }

  @Test
  void callerWithoutGroupAuthorityIsRejectedWithoutLoadingGroups() {
    assertFalse(userService.canAddOrUpdateUser(List.of("groupA", "groupB"), currentUser));

    verifyNoInteractions(userGroupService);
  }

  /** A value that is not a UID is skipped, as it names no group. */
  @Test
  void groupManagerHasTheGroupsLoadedInOneCall() {
    UserGroup other = new UserGroup("other");
    UserGroup managed = new UserGroup("managed");
    when(currentUser.isAuthorized(anyString()))
        .thenAnswer(call -> UserGroup.AUTH_USER_ADD_IN_GROUP.equals(call.getArgument(0)));
    when(userGroupService.getUserGroupsByUid(List.of(UID.of("groupOther1"), UID.of("groupManag1"))))
        .thenReturn(List.of(other, managed));
    when(currentUser.canManage(any(UserGroup.class)))
        .thenAnswer(call -> call.getArgument(0) == managed);

    assertTrue(
        userService.canAddOrUpdateUser(
            List.of("groupOther1", "not a uid", "groupManag1"), currentUser));

    verify(userGroupService, never()).getUserGroup(anyString());
  }

  /**
   * The organisation units of the three user collections are loaded in one call; an unknown one and
   * one outside the hierarchy of the current user are reported.
   */
  @Test
  void orgUnitsOfTheUserAreLoadedInOneCall() {
    OrganisationUnit inside = orgUnit("OrgUnitIns1", "/OrgUnitRoot/OrgUnitIns1");
    OrganisationUnit outside = orgUnit("OrgUnitOut1", "/OrgUnitOthr/OrgUnitOut1");
    User user = new User();
    user.setOrganisationUnits(Set.of(orgUnit("OrgUnitIns1", null)));
    user.setDataViewOrganisationUnits(Set.of(orgUnit("OrgUnitOut1", null)));
    user.setTeiSearchOrganisationUnits(
        Set.of(orgUnit("OrgUnitIns1", null), orgUnit("OrgUnitUnk1", null)));
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    when(currentUser.getUserOrgUnitIds()).thenReturn(Set.of("OrgUnitRoot"));
    when(currentUser.getUserDataOrgUnitIds()).thenReturn(Set.of("OrgUnitRoot"));
    when(currentUser.getUserEffectiveSearchOrgUnitIds()).thenReturn(Set.of("OrgUnitRoot"));
    when(organisationUnitService.getOrganisationUnitsByUid(
            Set.of("OrgUnitIns1", "OrgUnitOut1", "OrgUnitUnk1")))
        .thenReturn(List.of(inside, outside));

    List<ErrorReport> errors = userService.validateUserCreateAccess(user, currentUser);

    List<String> orgUnitErrors =
        errors.stream()
            .filter(error -> error.getErrorCode() == ErrorCode.E7617)
            .map(ErrorReport::getMessage)
            .toList();
    assertEquals(2, orgUnitErrors.size(), orgUnitErrors::toString);
    assertTrue(orgUnitErrors.get(0).contains("OrgUnitOut1"), orgUnitErrors::toString);
    assertTrue(orgUnitErrors.get(1).contains("OrgUnitUnk1"), orgUnitErrors::toString);
    verify(organisationUnitService).getOrganisationUnitsByUid(any());
    verifyNoMoreInteractions(organisationUnitService);
  }

  // -------------------------------------------------------------------------
  // Organisation unit scopes and data capture unit [DHIS2-19071]
  // -------------------------------------------------------------------------

  private static final OrganisationUnit ROOT = orgUnit("OrgUnitRoot", "/OrgUnitRoot");

  private static final OrganisationUnit BO = orgUnit("OrgUnitBo01", "/OrgUnitRoot/OrgUnitBo01");

  private static final OrganisationUnit BADJIA =
      orgUnit("OrgUnitBadj", "/OrgUnitRoot/OrgUnitBo01/OrgUnitBadj");

  private static final OrganisationUnit KENEMA = orgUnit("OrgUnitKene", "/OrgUnitRoot/OrgUnitKene");

  private static final Map<String, OrganisationUnit> UNITS =
      Map.of("OrgUnitRoot", ROOT, "OrgUnitBo01", BO, "OrgUnitBadj", BADJIA, "OrgUnitKene", KENEMA);

  /** A scope of the user inside the same scope of the admin but outside its capture is fine. */
  @ParameterizedTest
  @EnumSource(names = {"DATA_VIEW_ORG_UNITS", "TEI_SEARCH_ORG_UNITS"})
  void scopeInsideSameAdminScopeButOutsideAdminCaptureIsAccepted(UserOrgUnitProperty scope) {
    givenAdmin(Set.of(BO), Set.of(ROOT), Set.of(ROOT));
    User user = user(Set.of(BADJIA), Set.of(), Set.of());
    scopeOf(user, scope).add(ROOT);

    assertEquals(List.of(), errors(validate(user), ErrorCode.E7617));
  }

  /** A data view inside the admin's capture but outside its explicit data view is not. */
  @Test
  void dataViewInsideAdminCaptureButOutsideExplicitAdminDataViewIsRejected() {
    givenAdmin(Set.of(ROOT), Set.of(BO), Set.of(ROOT));
    User user = user(Set.of(BADJIA), Set.of(KENEMA), Set.of());

    assertEquals(
        List.of("dataViewOrganisationUnits:OrgUnitKene"), errors(validate(user), ErrorCode.E7617));
  }

  /** The search scope of the admin is its capture plus its search units. */
  @Test
  void searchInsideAdminCaptureButOutsideExplicitAdminSearchIsAccepted() {
    givenAdmin(Set.of(ROOT), Set.of(ROOT), Set.of(BO));
    User user = user(Set.of(BADJIA), Set.of(), Set.of(KENEMA));

    assertEquals(List.of(), errors(validate(user), ErrorCode.E7617));
  }

  @Test
  void searchOutsideAdminCaptureAndSearchIsRejected() {
    givenAdmin(Set.of(BO), Set.of(), Set.of(BADJIA));
    User user = user(Set.of(BADJIA), Set.of(), Set.of(KENEMA));

    assertEquals(
        List.of("teiSearchOrganisationUnits:OrgUnitKene"), errors(validate(user), ErrorCode.E7617));
  }

  @Test
  void captureOutsideAdminCaptureIsRejected() {
    givenAdmin(Set.of(BO), Set.of(ROOT), Set.of(ROOT));
    User user = user(Set.of(KENEMA), Set.of(BADJIA), Set.of());

    assertEquals(List.of("organisationUnits:OrgUnitKene"), errors(validate(user), ErrorCode.E7617));
  }

  /** Without data view units the user views data for its capture units: checked against view. */
  @Test
  void emptyDataViewChecksCaptureAgainstAdminDataView() {
    givenAdmin(Set.of(ROOT), Set.of(BO), Set.of(ROOT));
    User user = user(Set.of(KENEMA), Set.of(), Set.of());

    assertEquals(
        List.of("dataViewOrganisationUnits:OrgUnitKene"), errors(validate(user), ErrorCode.E7617));
  }

  @Test
  void emptyDataViewIsAcceptedWhenCaptureIsInsideAdminDataView() {
    givenAdmin(Set.of(ROOT), Set.of(BO), Set.of(ROOT));
    User user = user(Set.of(BADJIA), Set.of(), Set.of());

    assertEquals(List.of(), errors(validate(user), ErrorCode.E7617));
  }

  /** An unknown capture unit is reported once, also when it stands in for the data view. */
  @Test
  void unknownCaptureUnitIsReportedOnce() {
    givenAdmin(Set.of(ROOT), Set.of(ROOT), Set.of(ROOT));
    User user = user(Set.of(orgUnit("OrgUnitUnk1", null)), Set.of(), Set.of());

    assertEquals(List.of("organisationUnits:OrgUnitUnk1"), errors(validate(user), ErrorCode.E7617));
  }

  @Test
  void userWithoutCaptureUnitIsRejected() {
    givenAdmin(Set.of(ROOT), Set.of(ROOT), Set.of(ROOT));
    User user = user(Set.of(), Set.of(BO), Set.of(BO));

    assertEquals(
        List.of("organisationUnits:organisationUnits"), errors(validate(user), ErrorCode.E4000));
  }

  @Test
  void superuserMayLeaveUserWithoutCaptureUnit() {
    when(currentUser.isSuper()).thenReturn(true);

    assertEquals(List.of(), validate(user(Set.of(), Set.of(), Set.of())));
    verifyNoInteractions(organisationUnitService);
  }

  /** An update checks per scope only the units the stored user does not have yet. */
  @Test
  void updateChecksOnlyTheUnitsItAddsPerScope() {
    givenAdmin(Set.of(BO), Set.of(), Set.of());
    User stored = user(Set.of(BADJIA), Set.of(BADJIA), Set.of(BO));
    User updated = user(Set.of(BADJIA), Set.of(BADJIA), Set.of(BO, ROOT));

    assertEquals(
        List.of("teiSearchOrganisationUnits:OrgUnitRoot"),
        errors(validateUpdate(updated, stored), ErrorCode.E7617));
  }

  /** Removals are not checked: an update may remove units outside the admin's scopes. */
  @Test
  void updateRemovingUnitsOutsideAdminScopesIsAccepted() {
    givenAdmin(Set.of(BO), Set.of(), Set.of());
    User stored = user(Set.of(BADJIA), Set.of(BADJIA, ROOT), Set.of(ROOT));
    User updated = user(Set.of(BADJIA), Set.of(BADJIA), Set.of());

    assertEquals(List.of(), errors(validateUpdate(updated, stored), ErrorCode.E7617));
  }

  /**
   * A stored unit the update keeps must lie within the admin's same scope, also when the update
   * adds nothing; one the update removes is not checked.
   */
  @ParameterizedTest
  @CsvSource({
    "OrgUnitKene, OrgUnitKene, true",
    "OrgUnitKene, OrgUnitBo01, false",
    "OrgUnitKene, none, false"
  })
  void updateOfUserWithStoredCaptureOutsideAdminCaptureIsRejectedWhileItKeepsIt(
      String storedCapture, String updatedCapture, boolean rejected) {
    givenAdmin(Set.of(BO), Set.of(), Set.of());
    Map<String, OrganisationUnit> units = Map.of("OrgUnitKene", KENEMA, "OrgUnitBo01", BO);
    User stored = user(Set.of(BADJIA, units.get(storedCapture)), Set.of(), Set.of());
    User updated =
        user(
            "none".equals(updatedCapture)
                ? Set.of(BADJIA)
                : Set.of(BADJIA, units.get(updatedCapture)),
            Set.of(),
            Set.of());

    assertEquals(
        rejected ? List.of("organisationUnits:OrgUnitKene") : List.of(),
        errors(validateUpdate(updated, stored), ErrorCode.E7617));
  }

  /**
   * A stored user without capture units must pass both the admin's capture and the admin's same
   * scope: a data view unit inside the admin's capture but outside its data view is rejected.
   */
  @Test
  void userWithoutCaptureIsCheckedAgainstAdminCaptureAndSameScope() {
    givenAdmin(Set.of(ROOT), Set.of(BO), Set.of());
    User stored = user(Set.of(), Set.of(KENEMA), Set.of());
    User updated = user(Set.of(), Set.of(KENEMA), Set.of());

    assertEquals(
        List.of("dataViewOrganisationUnits:OrgUnitKene"),
        errors(validateUpdate(updated, stored), ErrorCode.E7617));
    ForbiddenException ex =
        assertThrows(
            ForbiddenException.class,
            () -> userService.checkUserInOrgUnitScopes(stored, currentUser));
    assertEquals(ErrorCode.E7617, ex.getCode());
  }

  @Test
  void storedUserCaptureOutsideAdminCaptureIsReportedForAccountChanges() {
    when(currentUser.getUserOrgUnitIds()).thenReturn(Set.of("OrgUnitBo01"));
    when(organisationUnitService.getOrganisationUnitsByUid(any()))
        .thenReturn(List.of(ROOT, BO, BADJIA, KENEMA));

    ForbiddenException ex =
        assertThrows(
            ForbiddenException.class,
            () ->
                userService.checkUserInOrgUnitScopes(
                    user(Set.of(BADJIA, KENEMA), Set.of(), Set.of()), currentUser));

    assertEquals(ErrorCode.E7617, ex.getCode());
    assertDoesNotThrow(
        () ->
            userService.checkUserInOrgUnitScopes(
                user(Set.of(BADJIA), Set.of(), Set.of()), currentUser));
    assertDoesNotThrow(
        () ->
            userService.checkUserInOrgUnitScopes(user(Set.of(), Set.of(), Set.of()), currentUser));
  }

  /**
   * A stored user without data capture units is bounded by its data view and search units instead:
   * as on delete, they must lie within the admin's capture, also when the update adds nothing. The
   * admin's data view and search are the root, so only the capture bound applies.
   */
  @Test
  void updateOfUserWithoutCaptureChecksStoredViewAndSearchAgainstAdminCapture() {
    givenAdmin(Set.of(BO), Set.of(ROOT), Set.of(ROOT));
    User stored = user(Set.of(), Set.of(KENEMA), Set.of(KENEMA));
    User updated = user(Set.of(), Set.of(KENEMA), Set.of(KENEMA));

    assertEquals(
        List.of("dataViewOrganisationUnits:OrgUnitKene", "teiSearchOrganisationUnits:OrgUnitKene"),
        errors(validateUpdate(updated, stored), ErrorCode.E7617));
  }

  @Test
  void updateOfUserWithoutCaptureWithViewAndSearchInsideAdminCaptureIsAccepted() {
    givenAdmin(Set.of(BO), Set.of(), Set.of());
    User stored = user(Set.of(), Set.of(BADJIA), Set.of(BO));
    User updated = user(Set.of(), Set.of(BADJIA), Set.of(BO));

    assertEquals(List.of(), errors(validateUpdate(updated, stored), ErrorCode.E7617));
  }

  /** A user with capture units inside keeps stored view and search units outside the capture. */
  @Test
  void updateOfUserWithCaptureInsideKeepsStoredViewAndSearchOutsideAdminCapture() {
    givenAdmin(Set.of(BO), Set.of(ROOT), Set.of(ROOT));
    User stored = user(Set.of(BADJIA), Set.of(KENEMA), Set.of(KENEMA));
    User updated = user(Set.of(BADJIA), Set.of(KENEMA), Set.of(KENEMA));

    assertEquals(List.of(), errors(validateUpdate(updated, stored), ErrorCode.E7617));
  }

  /** As on delete, a stored user without any organisation unit has nothing to check. */
  @Test
  void updateOfUserWithoutAnyOrgUnitIsAccepted() {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    User stored = user(Set.of(), Set.of(), Set.of());
    User updated = user(Set.of(), Set.of(), Set.of());

    List<ErrorReport> errors = validateUpdate(updated, stored);

    assertEquals(List.of(), errors(errors, ErrorCode.E7617));
    assertEquals(List.of(), errors(errors, ErrorCode.E4000));
    verifyNoInteractions(organisationUnitService);
  }

  /** The account changes check a user without capture units as an update does. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "OrgUnitKene, none, true",
        "none, OrgUnitKene, true",
        "OrgUnitBadj, OrgUnitKene, true",
        "OrgUnitBadj, OrgUnitBo01, false"
      })
  void storedUserWithoutCaptureIsCheckedByViewAndSearchForAccountChanges(
      String view, String search, boolean refused) {
    givenAdminScopes(Set.of(BO), Set.of(), Set.of(), null);

    assertAccountChange(user(Set.of(), unitsOf(view), unitsOf(search)), refused, ErrorCode.E7617);
  }

  /**
   * A user with capture units inside has its stored view and search units checked against the same
   * scope of the admin for account changes.
   */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "OrgUnitKene, none, true",
        "none, OrgUnitKene, true",
        "OrgUnitBadj, OrgUnitBo01, false"
      })
  void storedUserViewAndSearchAreCheckedPerScopeForAccountChanges(
      String view, String search, boolean refused) {
    givenAdminScopes(Set.of(BO), Set.of(), Set.of(), null);

    assertAccountChange(
        user(Set.of(BADJIA), unitsOf(view), unitsOf(search)), refused, ErrorCode.E7617);
  }

  /**
   * A user with capture units inside has its stored view and search units checked against the same
   * scope of the admin, also when the update adds nothing.
   */
  @Test
  void updateOfUserWithCaptureInsideChecksStoredViewAndSearchPerScope() {
    givenAdmin(Set.of(BO), Set.of(), Set.of());
    User stored = user(Set.of(BADJIA), Set.of(KENEMA), Set.of(KENEMA));
    User updated = user(Set.of(BADJIA), Set.of(KENEMA), Set.of(KENEMA));

    assertEquals(
        List.of("dataViewOrganisationUnits:OrgUnitKene", "teiSearchOrganisationUnits:OrgUnitKene"),
        errors(validateUpdate(updated, stored), ErrorCode.E7617));
  }

  /**
   * The last data capture unit cannot be removed; a user without one does not need one, unless the
   * update removes its last data view unit.
   */
  @ParameterizedTest
  @CsvSource({"true, false, true", "false, false, false", "false, true, true"})
  void updateLeavingNoCaptureUnitIsRejectedOnlyWhenItRemovesTheLast(
      boolean storedHasCapture, boolean storedHasDataView, boolean rejected) {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    User stored =
        user(
            storedHasCapture ? Set.of(BADJIA) : Set.of(),
            storedHasDataView ? Set.of(BADJIA) : Set.of(),
            Set.of());
    User updated = user(Set.of(), Set.of(), Set.of());

    assertEquals(
        rejected ? List.of("organisationUnits:organisationUnits") : List.of(),
        errors(validateUpdate(updated, stored), ErrorCode.E4000));
  }

  /** Without data view units, the capture units an update adds are checked against the view. */
  @Test
  void updateOfUserWithoutDataViewChecksAddedCaptureAgainstAdminDataView() {
    givenAdmin(Set.of(ROOT), Set.of(BO), Set.of(ROOT));
    User stored = user(Set.of(KENEMA), Set.of(), Set.of());
    User updated = user(Set.of(KENEMA, BADJIA, ROOT), Set.of(), Set.of());

    assertEquals(
        List.of("dataViewOrganisationUnits:OrgUnitRoot"),
        errors(validateUpdate(updated, stored), ErrorCode.E7617));
  }

  /** An update that empties the data view checks all capture units against the admin's view. */
  @Test
  void updateEmptyingDataViewChecksWholeCaptureAgainstAdminDataView() {
    givenAdmin(Set.of(ROOT), Set.of(BO), Set.of(ROOT));
    User stored = user(Set.of(KENEMA, BADJIA), Set.of(BADJIA), Set.of());
    User updated = user(Set.of(KENEMA, BADJIA), Set.of(), Set.of());

    assertEquals(
        List.of("dataViewOrganisationUnits:OrgUnitKene"),
        errors(validateUpdate(updated, stored), ErrorCode.E7617));
  }

  /**
   * An admin limited to a data view max level gives a user it creates a level that is set and not
   * deeper than the admin's. Admin capture bo, data view country, max level 2.
   */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {"none, true", "5, true", "3, true", "2, false", "1, false", "0, false"})
  void createNeedsALevelNotDeeperThanAdmins(Integer userLevel, boolean rejected) {
    givenAdmin(Set.of(BO), Set.of(ROOT), Set.of(), 2);
    User user = user(Set.of(BADJIA), Set.of(ROOT), Set.of());
    user.setDataViewMaxOrganisationUnitLevel(userLevel);

    List<String> levelErrors = errors(validate(user), ErrorCode.E4008);

    assertEquals(
        rejected
            ? List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel")
            : List.of(),
        levelErrors);
  }

  /** The level is compared also when the organisation units stay inside the admin capture. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {"none, true", "5, true", "2, false"})
  void createInsideAdminCaptureNeedsALevelNotDeeperThanAdmins(Integer userLevel, boolean rejected) {
    givenAdmin(Set.of(BO), Set.of(ROOT), Set.of(), 2);
    User withView = user(Set.of(BADJIA), Set.of(BADJIA), Set.of());
    withView.setDataViewMaxOrganisationUnitLevel(userLevel);
    User withoutView = user(Set.of(BADJIA), Set.of(), Set.of());
    withoutView.setDataViewMaxOrganisationUnitLevel(userLevel);
    List<String> expected =
        rejected
            ? List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel")
            : List.of();

    assertEquals(expected, errors(validate(withView), ErrorCode.E4008));
    assertEquals(expected, errors(validate(withoutView), ErrorCode.E4008));
  }

  /**
   * An update that changes the level, or adds data view units, must leave it set and not deeper
   * than the admin's.
   */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "none, 3, false, true",
        "none, 2, false, false",
        "2, none, false, true",
        "2, 5, false, true",
        "5, 4, false, true",
        "5, 2, false, false",
        "none, none, false, false",
        "5, 5, false, false",
        "none, none, true, true",
        "5, 5, true, true",
        "2, 2, true, false"
      })
  void updateIsCheckedWhenItChangesTheLevelOrAddsDataView(
      Integer storedLevel, Integer newLevel, boolean addsDataView, boolean rejected) {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    when(currentUser.getDataViewMaxOrganisationUnitLevel()).thenReturn(2);
    User stored = user(Set.of(BADJIA), Set.of(BADJIA), Set.of());
    stored.setDataViewMaxOrganisationUnitLevel(storedLevel);
    User updated =
        user(Set.of(BADJIA), addsDataView ? Set.of(BADJIA, ROOT) : Set.of(BADJIA), Set.of());
    updated.setDataViewMaxOrganisationUnitLevel(newLevel);

    assertEquals(
        rejected
            ? List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel")
            : List.of(),
        errors(validateUpdate(updated, stored), ErrorCode.E4008));
  }

  /**
   * A user without data view units views data for its capture units. An update that adds capture
   * units to such a user, or empties its data view, so changes what it views and is checked as one
   * that adds data view units.
   */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "adds-capture, none, true",
        "adds-capture, 5, true",
        "adds-capture, 2, false",
        "gets-capture, none, true",
        "gets-capture, 2, false",
        "empties-view, none, true",
        "empties-view, 5, true",
        "empties-view, 2, false"
      })
  void updateChangingTheViewThroughCaptureChecksTheLevel(
      String change, Integer level, boolean rejected) {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    when(currentUser.getDataViewMaxOrganisationUnitLevel()).thenReturn(2);
    User stored = levelTarget(change);
    stored.setDataViewMaxOrganisationUnitLevel(level);
    User updated = levelUpdate(change);
    updated.setDataViewMaxOrganisationUnitLevel(level);

    assertEquals(
        rejected
            ? List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel")
            : List.of(),
        errors(validateUpdate(updated, stored), ErrorCode.E4008));
  }

  @ParameterizedTest
  @CsvSource({"adds-capture", "gets-capture", "empties-view"})
  void updateChangingTheViewThroughCaptureUnderAdminWithoutLevelIsAccepted(String change) {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    when(currentUser.getDataViewMaxOrganisationUnitLevel()).thenReturn(null);

    assertEquals(
        List.of(),
        errors(validateUpdate(levelUpdate(change), levelTarget(change)), ErrorCode.E4008));
  }

  /**
   * Capture units added to a user with data view units do not change what it views, and an update
   * that touches neither level, view nor capture of a user without data view units passes: existing
   * users are not migrated.
   */
  @Test
  void updateNotChangingTheViewDoesNotCheckTheLevel() {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    when(currentUser.getDataViewMaxOrganisationUnitLevel()).thenReturn(2);
    User withView = user(Set.of(BADJIA), Set.of(BADJIA), Set.of());
    User withoutView = user(Set.of(BADJIA), Set.of(), Set.of());

    assertEquals(
        List.of(),
        errors(
            validateUpdate(user(Set.of(BADJIA, BO), Set.of(BADJIA), Set.of()), withView),
            ErrorCode.E4008));
    assertEquals(
        List.of(),
        errors(
            validateUpdate(user(Set.of(BADJIA), Set.of(), Set.of()), withoutView),
            ErrorCode.E4008));
  }

  /**
   * An update that touches neither level nor view checks the stored level when the data view units
   * it keeps reach outside the admin's capture: the level is all that bounds the user's analytics
   * there. Admin capture bo and data view root, with or without max level 2.
   */
  @ParameterizedTest
  @MethodSource("storedLevelCases")
  void updateNotTouchingTheLevelChecksItWhenKeptViewReachesOutsideAdminCapture(
      Integer adminLevel, String view, Integer level, boolean rejected) {
    givenAdmin(Set.of(BO), Set.of(ROOT), Set.of(), adminLevel);
    User stored = user(Set.of(BADJIA), unitsOf(view), Set.of());
    stored.setDataViewMaxOrganisationUnitLevel(level);
    User updated = user(Set.of(BADJIA), unitsOf(view), Set.of());
    updated.setDataViewMaxOrganisationUnitLevel(level);

    assertEquals(
        rejected
            ? List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel")
            : List.of(),
        errors(validateUpdate(updated, stored), ErrorCode.E4008));
  }

  /** The account changes check the stored level as an update that does not touch it does. */
  @ParameterizedTest
  @MethodSource("storedLevelCases")
  void accountChangesCheckTheStoredLevelWhenViewReachesOutsideAdminCapture(
      Integer adminLevel, String view, Integer level, boolean refused) {
    givenAdminScopes(Set.of(BO), Set.of(ROOT), Set.of(), adminLevel);
    User stored = user(Set.of(BADJIA), unitsOf(view), Set.of());
    stored.setDataViewMaxOrganisationUnitLevel(level);

    assertAccountChange(stored, refused, ErrorCode.E4008);
  }

  static Stream<Arguments> storedLevelCases() {
    return Stream.of(
        Arguments.of(2, "OrgUnitRoot", null, true),
        Arguments.of(2, "OrgUnitRoot", 5, true),
        Arguments.of(2, "OrgUnitRoot", 3, true),
        Arguments.of(2, "OrgUnitRoot", 2, false),
        Arguments.of(2, "OrgUnitRoot", 1, false),
        Arguments.of(2, "OrgUnitKene", null, true),
        Arguments.of(2, "OrgUnitBadj", null, false),
        Arguments.of(2, "OrgUnitBadj", 5, false),
        Arguments.of(2, null, null, false),
        Arguments.of(null, "OrgUnitRoot", null, false),
        Arguments.of(null, "OrgUnitRoot", 5, false));
  }

  /** The stored user of the given change of the view through the capture units. */
  private static User levelTarget(String change) {
    return switch (change) {
      case "adds-capture" -> user(Set.of(BADJIA), Set.of(), Set.of());
      case "gets-capture" -> user(Set.of(), Set.of(), Set.of());
      case "empties-view" -> user(Set.of(BADJIA), Set.of(BADJIA), Set.of());
      default -> throw new IllegalArgumentException(change);
    };
  }

  /** The updated user of the given change of the view through the capture units. */
  private static User levelUpdate(String change) {
    return switch (change) {
      case "adds-capture" -> user(Set.of(BADJIA, BO), Set.of(), Set.of());
      case "gets-capture", "empties-view" -> user(Set.of(BADJIA), Set.of(), Set.of());
      default -> throw new IllegalArgumentException(change);
    };
  }

  /** An admin without a max level does not limit the level of the user. */
  @Test
  void adminWithoutMaxLevelDoesNotLimitTheLevel() {
    givenAdmin(Set.of(BO), Set.of(ROOT), Set.of(), null);
    User user = user(Set.of(BADJIA), Set.of(ROOT), Set.of());

    assertEquals(List.of(), errors(validate(user), ErrorCode.E4008));
  }

  /** The level error states the allowed range, so a missing level reads as "given was null". */
  @Test
  void levelErrorStatesTheAllowedRange() {
    givenAdmin(Set.of(BO), Set.of(ROOT), Set.of(), 2);
    User user = user(Set.of(BADJIA), Set.of(ROOT), Set.of());

    ErrorReport report =
        validate(user).stream()
            .filter(e -> e.getErrorCode() == ErrorCode.E4008)
            .findFirst()
            .orElseThrow();

    assertTrue(
        report.getMessage().endsWith("[1 to 2], but number given was null"), report.getMessage());
  }

  /**
   * As before the per-scope rules, a delete checks all organisation units of the user against the
   * admin's capture, without the save rules.
   */
  @Test
  void deleteChecksAllOrgUnitsAgainstAdminCapture() {
    givenAdminCapture(Set.of(BO));
    User outside = user(Set.of(KENEMA), Set.of(ROOT), Set.of(BADJIA, ROOT));

    List<ErrorReport> errors = userService.validateUserDeleteAccess(outside, currentUser);

    assertEquals(
        List.of(
            "organisationUnits:OrgUnitKene",
            "dataViewOrganisationUnits:OrgUnitRoot",
            "teiSearchOrganisationUnits:OrgUnitRoot"),
        errors(errors, ErrorCode.E7617));
  }

  /** A delete does not apply the save rules: no data capture unit and no level are needed. */
  @Test
  void deleteDoesNotApplyTheSaveRules() {
    givenAdminCapture(Set.of(ROOT));
    // Data view and level of the admin must not matter for a delete.
    lenient().when(currentUser.getUserDataOrgUnitIds()).thenReturn(Set.of("OrgUnitBo01"));
    lenient().when(currentUser.getDataViewMaxOrganisationUnitLevel()).thenReturn(2);
    User withoutCapture = user(Set.of(), Set.of(), Set.of());
    User viewFromCaptureOutsideAdminView = user(Set.of(KENEMA), Set.of(), Set.of());

    for (User user : List.of(withoutCapture, viewFromCaptureOutsideAdminView)) {
      List<ErrorReport> errors = userService.validateUserDeleteAccess(user, currentUser);
      assertEquals(List.of(), errors(errors, ErrorCode.E7617));
      assertEquals(List.of(), errors(errors, ErrorCode.E4000));
      assertEquals(List.of(), errors(errors, ErrorCode.E4008));
    }
  }

  private void givenAdminCapture(Set<OrganisationUnit> capture) {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    when(currentUser.getUserOrgUnitIds()).thenReturn(uids(capture));
    when(organisationUnitService.getOrganisationUnitsByUid(any()))
        .thenReturn(List.of(ROOT, BO, BADJIA, KENEMA));
  }

  /** A delete still checks the ALL authority of the user, its roles and its groups. */
  @Test
  void deleteStillChecksAllAuthorityRolesAndGroups() {
    UserRole superRole = new UserRole();
    superRole.setAuthorities(Set.of("ALL"));
    User storedSuperuser = new User();
    storedSuperuser.setUserRoles(Set.of(superRole));
    UserRole role = new UserRole();
    role.setUid("RoleOther01");
    User user = user(Set.of(), Set.of(), Set.of());
    user.setId(7L);
    user.setUserRoles(Set.of(role));
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    when(userStore.get(7L)).thenReturn(storedSuperuser);
    when(userRoleStore.getByUidNoAcl(List.of("RoleOther01"))).thenReturn(List.of(role));

    List<ErrorCode> codes =
        userService.validateUserDeleteAccess(user, currentUser).stream()
            .map(ErrorReport::getErrorCode)
            .toList();

    assertEquals(List.of(ErrorCode.E3041, ErrorCode.E3003, ErrorCode.E3004), codes);
    verifyNoInteractions(organisationUnitService);
  }

  private void givenAdmin(
      Set<OrganisationUnit> capture, Set<OrganisationUnit> dataView, Set<OrganisationUnit> search) {
    givenAdmin(capture, dataView, search, null);
  }

  private void givenAdmin(
      Set<OrganisationUnit> capture,
      Set<OrganisationUnit> dataView,
      Set<OrganisationUnit> search,
      Integer maxLevel) {
    when(settingsProvider.getCurrentSettings()).thenReturn(settings);
    givenAdminScopes(capture, dataView, search, maxLevel);
  }

  /** The scopes and level of the admin, without the settings a save reads. */
  private void givenAdminScopes(
      Set<OrganisationUnit> capture,
      Set<OrganisationUnit> dataView,
      Set<OrganisationUnit> search,
      Integer maxLevel) {
    Set<String> searchWithFallback = uids(search.isEmpty() ? capture : search);
    Set<String> effectiveSearch = new HashSet<>(uids(capture));
    effectiveSearch.addAll(searchWithFallback);
    when(currentUser.getUserOrgUnitIds()).thenReturn(uids(capture));
    when(currentUser.getUserDataOrgUnitIds())
        .thenReturn(uids(dataView.isEmpty() ? capture : dataView));
    when(currentUser.getUserEffectiveSearchOrgUnitIds()).thenReturn(effectiveSearch);
    when(currentUser.getDataViewMaxOrganisationUnitLevel()).thenReturn(maxLevel);
    when(organisationUnitService.getOrganisationUnitsByUid(any()))
        .thenAnswer(
            call -> {
              Collection<String> requested = call.getArgument(0);
              return UNITS.values().stream().filter(u -> requested.contains(u.getUid())).toList();
            });
  }

  /** Asserts that an account change of the stored user is refused with the code, or passes. */
  private void assertAccountChange(User stored, boolean refused, ErrorCode code) {
    if (refused) {
      ForbiddenException ex =
          assertThrows(
              ForbiddenException.class,
              () -> userService.checkUserInOrgUnitScopes(stored, currentUser));
      assertEquals(code, ex.getCode());
    } else {
      assertDoesNotThrow(() -> userService.checkUserInOrgUnitScopes(stored, currentUser));
    }
  }

  /** The organisation unit of the given UID, none for null. */
  private static Set<OrganisationUnit> unitsOf(String uid) {
    return uid == null ? Set.of() : Set.of(UNITS.get(uid));
  }

  private List<ErrorReport> validate(User user) {
    return userService.validateUserCreateAccess(user, currentUser);
  }

  private List<ErrorReport> validateUpdate(User user, User storedUser) {
    return userService.validateUserUpdateAccess(user, storedUser, currentUser);
  }

  /** The errors of the given code as {@code errorProperty:firstArg}. */
  private static List<String> errors(List<ErrorReport> reports, ErrorCode code) {
    return reports.stream()
        .filter(e -> e.getErrorCode() == code)
        .map(e -> e.getErrorProperty() + ":" + e.getArgs().get(0))
        .toList();
  }

  private static User user(
      Set<OrganisationUnit> capture, Set<OrganisationUnit> dataView, Set<OrganisationUnit> search) {
    User user = new User();
    user.setOrganisationUnits(new HashSet<>(capture));
    user.setDataViewOrganisationUnits(new HashSet<>(dataView));
    user.setTeiSearchOrganisationUnits(new HashSet<>(search));
    return user;
  }

  private static Set<OrganisationUnit> scopeOf(User user, UserOrgUnitProperty scope) {
    return switch (scope) {
      case ORG_UNITS -> user.getOrganisationUnits();
      case DATA_VIEW_ORG_UNITS -> user.getDataViewOrganisationUnits();
      case TEI_SEARCH_ORG_UNITS -> user.getTeiSearchOrganisationUnits();
    };
  }

  private static Set<String> uids(Collection<OrganisationUnit> units) {
    return new HashSet<>(units.stream().map(OrganisationUnit::getUid).toList());
  }

  /** An update without authorities keeps the stored ones, which are checked; loaded once. */
  @Test
  void roleUpdateWithoutAuthoritiesChecksTheStoredRoleLoadedOnce() {
    UserRole stored = role("Stored", Set.of("F_PERFORM_MAINTENANCE"));
    UserRole update = role("Update", null);
    when(userRoleStore.get(7L)).thenReturn(stored);

    List<ErrorReport> errors = userService.validateUserRoleCreateOrUpdate(update, currentUser);

    assertEquals(List.of(ErrorCode.E3003), errors.stream().map(ErrorReport::getErrorCode).toList());
    verify(currentUser).canIssueUserRole(stored, true);
    verify(userRoleStore).get(7L);
    verifyNoMoreInteractions(userRoleStore);
  }

  private static UserRole role(String name, Set<String> authorities) {
    UserRole role = new UserRole();
    role.setId(7L);
    role.setUid("roleUid0001");
    role.setName(name);
    role.setAuthorities(authorities);
    return role;
  }

  private static OrganisationUnit orgUnit(String uid, String path) {
    OrganisationUnit unit = new OrganisationUnit();
    unit.setUid(uid);
    unit.setPath(path);
    return unit;
  }
}
