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
package org.hisp.dhis.webapi.controller;

import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.hisp.dhis.jsontree.JsonSelector.AT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpClientAdapter.HttpResponse;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonNodeType;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonErrorReport;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserRole;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests that a user manager without ALL can only give a user organisation unit scopes within its
 * own same scope, and must leave the user with a data capture organisation unit [DHIS2-19071].
 *
 * <p>Hierarchy: country, with the districts bo (with chiefdom badjia) and kenema.
 *
 * @author Morten Svanæs
 */
@Transactional
class UserOrgUnitScopeControllerTest extends H2ControllerIntegrationTestBase {

  private static final String PASSWORD = "Vh7!qzLm3xTe";

  private static final String ENABLED = "enabled";

  private static final String DISABLED = "disabled";

  private static final String EXPIRED = "expired?date=2020-01-01";

  private static final String UNEXPIRED = "unexpired";

  private static final String RESET = "reset";

  private static final String TWO_FA_DISABLED = "twoFA/disabled";

  private OrganisationUnit country;

  private OrganisationUnit bo;

  private OrganisationUnit badjia;

  private OrganisationUnit kenema;

  /** A role without authorities, which any user manager may issue. */
  private UserRole plainRole;

  @BeforeEach
  void setUp() {
    country = createOrganisationUnit('A');
    manager.save(country);
    bo = createOrganisationUnit('B', country);
    manager.save(bo);
    badjia = createOrganisationUnit('C', bo);
    manager.save(badjia);
    kenema = createOrganisationUnit('D', country);
    manager.save(kenema);
    plainRole = createUserRole("ROLE_PLAIN");
    userService.addUserRole(plainRole);
  }

  // -------------------------------------------------------------------------
  // Organisation unit scopes
  // -------------------------------------------------------------------------

  /** The case of the ticket: data view and search inside the manager's, outside its capture. */
  @Test
  void createWithViewAndSearchInsideManagerScopesButOutsideItsCaptureIsAccepted() {
    switchToManager(Set.of(bo), Set.of(country), Set.of(country));

    assertStatus(
        HttpStatus.CREATED,
        POST("/users", userJson("yticket", List.of(badjia), List.of(country), List.of(country))));
  }

  @Test
  void updateWithViewAndSearchInsideManagerScopesButOutsideItsCaptureIsAccepted() {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(country));

    assertStatus(
        HttpStatus.OK,
        PUT(
            "/users/" + target.getUid(),
            userJson("target", List.of(badjia), List.of(country), List.of(country))));
  }

  @Test
  void patchAddingViewInsideManagerViewButOutsideItsCaptureIsAccepted() {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(country));

    assertStatus(
        HttpStatus.OK,
        PATCH(
            "/users/" + target.getUid(),
            "[{'op':'add','path':'/dataViewOrganisationUnits','value':[{'id':'%s'}]}]"
                .formatted(country.getUid())));
  }

  /** Inside the manager's capture is not enough when the manager has an explicit data view. */
  @Test
  void viewOutsideExplicitManagerViewIsRejected() {
    switchToManager(Set.of(country), Set.of(bo), Set.of(bo));

    HttpResponse response =
        POST("/users", userJson("ywide", List.of(kenema), List.of(kenema), List.of(kenema)));

    assertEquals(
        List.of("dataViewOrganisationUnits:" + kenema.getUid()),
        errors(response, HttpStatus.CONFLICT, ErrorCode.E7617));
  }

  /** The search scope of the manager is its data capture plus its search units. */
  @Test
  void searchInsideManagerCaptureButOutsideItsExplicitSearchIsAccepted() {
    switchToManager(Set.of(country), Set.of(), Set.of(bo));

    assertStatus(
        HttpStatus.CREATED,
        POST("/users", userJson("ysearch", List.of(bo), List.of(), List.of(kenema))));
  }

  @Test
  void searchOutsideManagerCaptureAndSearchIsRejected() {
    switchToManager(Set.of(bo), Set.of(), Set.of(kenema));

    assertEquals(
        List.of("teiSearchOrganisationUnits:" + country.getUid()),
        errors(
            POST("/users", userJson("ysearch", List.of(badjia), List.of(), List.of(country))),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  @Test
  void userWithoutSearchUnitsUnderManagerWithNarrowerSearchIsAccepted() {
    switchToManager(Set.of(country), Set.of(), Set.of(bo));

    assertStatus(
        HttpStatus.CREATED,
        POST("/users", userJson("ynosearch", List.of(kenema), List.of(), List.of())));
  }

  /** A manager without data view or search units is bounded by its capture in those scopes. */
  @ParameterizedTest
  @ValueSource(strings = {"dataViewOrganisationUnits", "teiSearchOrganisationUnits"})
  void managerWithoutScopeFallsBackToItsCapture(String scope) {
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertStatus(HttpStatus.CREATED, POST("/users", scopeJson("yinside", scope, badjia)));
    assertEquals(
        List.of(scope + ":" + kenema.getUid()),
        errors(
            POST("/users", scopeJson("youtside", scope, kenema)),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  /** Without data view units the user views data for its capture: checked against the view. */
  @Test
  void captureOfUserWithoutViewMustBeInsideManagerView() {
    switchToManager(Set.of(country), Set.of(bo), Set.of());

    assertStatus(
        HttpStatus.CREATED,
        POST("/users", userJson("yinside", List.of(badjia), List.of(), List.of())));
    assertEquals(
        List.of("dataViewOrganisationUnits:" + kenema.getUid()),
        errors(
            POST("/users", userJson("youtside", List.of(kenema), List.of(), List.of())),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  // -------------------------------------------------------------------------
  // Update: only the organisation units the save adds are checked
  // -------------------------------------------------------------------------

  @ParameterizedTest
  @ValueSource(
      strings = {"organisationUnits", "dataViewOrganisationUnits", "teiSearchOrganisationUnits"})
  void updateAddingUnitOutsideManagerScopeIsRejected(String scope) {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of());

    // A capture unit added to a user without data view units also widens what it views.
    List<String> expected =
        "organisationUnits".equals(scope)
            ? List.of(
                "organisationUnits:" + kenema.getUid(),
                "dataViewOrganisationUnits:" + kenema.getUid())
            : List.of(scope + ":" + kenema.getUid());
    assertEquals(
        expected,
        errors(
            PUT("/users/" + target.getUid(), userJsonWithUnitsInScope(scope, kenema)),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  // -------------------------------------------------------------------------
  // Update: the stored units the update keeps must lie within the manager's same scopes
  // -------------------------------------------------------------------------

  /**
   * A manager may only change a user whose units all lie within the manager's same scope, also when
   * the update adds nothing: a stored data view or search unit outside the manager's bound for its
   * scope refuses the update, also when the data capture units of the user lie inside.
   */
  @ParameterizedTest
  @CsvSource({
    "put-unchanged, dataViewOrganisationUnits",
    "put-password, dataViewOrganisationUnits",
    "patch-password, dataViewOrganisationUnits",
    "patch-rename, dataViewOrganisationUnits",
    "put-unchanged, teiSearchOrganisationUnits",
    "put-password, teiSearchOrganisationUnits",
    "patch-password, teiSearchOrganisationUnits",
    "patch-rename, teiSearchOrganisationUnits"
  })
  void updateOfUserWithViewOrSearchOutsideManagerScopeIsRefused(String edit, String scope) {
    User target = existingUserWithUnitInScope(scope, kenema);
    String password = target.getPassword();
    String firstName = target.getFirstName();
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertEquals(
        List.of(scope + ":" + kenema.getUid()),
        errors(
            update(edit, target, userJsonWithUnitsInScope(scope, kenema)),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
    switchToAdminUser();
    User stored = userService.getUser(target.getUid());
    assertEquals(password, stored.getPassword());
    assertEquals(firstName, stored.getFirstName());
  }

  /** A stored data view unit inside the manager's capture but outside its data view refuses. */
  @Test
  void updateOfUserWithViewInsideManagerCaptureButOutsideItsViewIsRefused() {
    User target = existingUser("target", Set.of(kenema), Set.of(kenema), Set.of());
    switchToManager(Set.of(country), Set.of(bo), Set.of());

    assertEquals(
        List.of("dataViewOrganisationUnits:" + kenema.getUid()),
        errors(
            update(
                "put-unchanged",
                target,
                userJson("target", List.of(kenema), List.of(kenema), List.of())),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  /**
   * Stored data view and search units are compared with the same scope of the manager, not with its
   * capture: inside the manager's data view and search, outside its capture, the user can be
   * changed.
   */
  @ParameterizedTest
  @ValueSource(strings = {"put-unchanged", "put-password", "patch-password", "patch-rename"})
  void updateOfUserWithViewAndSearchInsideManagerScopesButOutsideItsCaptureIsAccepted(String edit) {
    User target = existingUser("target", Set.of(badjia), Set.of(kenema), Set.of(kenema));
    switchToManager(Set.of(bo), Set.of(country), Set.of(country));

    assertStatus(
        HttpStatus.OK,
        update(
            edit, target, userJson("target", List.of(badjia), List.of(kenema), List.of(kenema))));
  }

  /**
   * Removals are not checked: a manager may remove data view and search units outside its scopes
   * from a user whose other units lie inside.
   */
  @Test
  void updateRemovingUnitsOutsideManagerScopeIsAccepted() {
    User target = existingUser("target", Set.of(badjia), Set.of(badjia, country), Set.of(country));
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertStatus(
        HttpStatus.OK,
        PUT(
            "/users/" + target.getUid(),
            userJson("target", List.of(badjia), List.of(badjia), List.of())));
    switchToAdminUser();
    User updated = userService.getUser(target.getUid());
    assertEquals(Set.of(badjia), updated.getOrganisationUnits());
    assertEquals(Set.of(badjia), updated.getDataViewOrganisationUnits());
    assertTrue(updated.getTeiSearchOrganisationUnits().isEmpty());
  }

  /** An update that removes one outside unit but keeps another outside unit is refused. */
  @Test
  void updateRemovingOneOutsideUnitButKeepingAnotherIsRefused() {
    User target = existingUser("target", Set.of(badjia), Set.of(kenema, country), Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertEquals(
        List.of("dataViewOrganisationUnits:" + country.getUid()),
        errors(
            PUT(
                "/users/" + target.getUid(),
                userJson("target", List.of(badjia), List.of(country), List.of())),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  /**
   * An update that removes the outside units may also set a password; afterwards the user lies
   * within the manager's scopes, so the account endpoints accept it.
   */
  @Test
  void updateRemovingOutsideUnitsAndSettingPasswordIsAccepted() {
    User target =
        accountTarget(
            existingUser("target", Set.of(badjia), Set.of(badjia, kenema), Set.of(kenema)));
    String password = target.getPassword();
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertEquals(HttpStatus.FORBIDDEN, POST("/users/" + target.getUid() + "/" + RESET).status());
    assertStatus(
        HttpStatus.OK,
        update(
            "put-password",
            target,
            userJson("target", List.of(badjia), List.of(badjia), List.of())
                .replace("'firstName'", "'email':'target@example.org','firstName'")));
    assertEquals(
        HttpStatus.Series.SUCCESSFUL, POST("/users/" + target.getUid() + "/" + RESET).series());
    switchToAdminUser();
    assertNotEquals(password, userService.getUser(target.getUid()).getPassword());
  }

  /**
   * As before the per-scope rules, a manager may only change a user whose data capture units lie
   * within the manager's data capture scope, also when the update adds nothing.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "put-unchanged",
        "put-password",
        "patch-password",
        "patch-rename",
        "patch-disable"
      })
  void updateOfUserWithCaptureOutsideManagerCaptureIsRefused(String edit) {
    User target = existingUser("target", Set.of(kenema), Set.of(), Set.of());
    String password = target.getPassword();
    String firstName = target.getFirstName();
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertEquals(
        List.of("organisationUnits:" + kenema.getUid()),
        errors(update(edit, target, kenema), HttpStatus.CONFLICT, ErrorCode.E7617));
    switchToAdminUser();
    User stored = userService.getUser(target.getUid());
    assertEquals(password, stored.getPassword());
    assertEquals(firstName, stored.getFirstName());
    assertFalse(stored.isDisabled());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "put-unchanged",
        "put-password",
        "patch-password",
        "patch-rename",
        "patch-disable"
      })
  void updateOfUserWithCaptureInsideManagerCaptureIsAccepted(String edit) {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertStatus(HttpStatus.OK, update(edit, target, badjia));
  }

  /** Removals are not checked, so an update that removes the outside unit is accepted. */
  @Test
  void updateRemovingCaptureOutsideManagerCaptureIsAccepted() {
    User target = existingUser("target", Set.of(badjia, kenema), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertStatus(
        HttpStatus.OK,
        PUT(
            "/users/" + target.getUid(),
            userJson("target", List.of(badjia), List.of(), List.of())));
  }

  /**
   * As on master, an update that replaces the capture units outside the manager's capture by units
   * inside it is accepted: the removal is not checked, the added units are.
   */
  @Test
  void updateMovingUserFromOutsideManagerCaptureIntoItIsAccepted() {
    User target = existingUser("target", Set.of(kenema), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertStatus(
        HttpStatus.OK,
        PUT("/users/" + target.getUid(), userJson("target", List.of(bo), List.of(), List.of())));
  }

  @Test
  void superuserMayUpdateUserWithCaptureOutsideOtherScopes() {
    User target = existingUser("target", Set.of(kenema), Set.of(), Set.of());

    assertStatus(HttpStatus.OK, update("patch-password", target, kenema));
  }

  /** The account endpoints that bypass the user import check the stored capture units too. */
  @ParameterizedTest
  @ValueSource(strings = {ENABLED, DISABLED, EXPIRED, UNEXPIRED, RESET, TWO_FA_DISABLED})
  void accountEndpointOnUserWithCaptureOutsideManagerCaptureIsRefused(String endpoint) {
    User target = accountTarget(Set.of(kenema));
    switchToManager(Set.of(bo), Set.of(), Set.of());

    HttpResponse response = POST("/users/" + target.getUid() + "/" + endpoint);

    assertEquals(
        HttpStatus.FORBIDDEN, response.status(), () -> response.contentUnchecked().toString());
    assertEquals(ErrorCode.E7617, response.error(HttpStatus.FORBIDDEN).getErrorCode());
    switchToAdminUser();
    User stored = userService.getUser(target.getUid());
    assertFalse(stored.isDisabled());
    assertNull(stored.getAccountExpiry());
    assertNotNull(stored.getSecret());
  }

  @ParameterizedTest
  @CsvSource({
    ENABLED + ", inside",
    DISABLED + ", inside",
    EXPIRED + ", inside",
    UNEXPIRED + ", inside",
    RESET + ", inside",
    TWO_FA_DISABLED + ", inside",
    ENABLED + ", none",
    DISABLED + ", none",
    EXPIRED + ", none",
    UNEXPIRED + ", none",
    RESET + ", none",
    TWO_FA_DISABLED + ", none"
  })
  void accountEndpointOnUserInsideManagerCaptureOrWithoutCaptureIsAccepted(
      String endpoint, String capture) {
    User target = accountTarget("inside".equals(capture) ? Set.of(badjia) : Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of());

    HttpResponse response = POST("/users/" + target.getUid() + "/" + endpoint);

    assertEquals(
        HttpStatus.Series.SUCCESSFUL,
        response.series(),
        () -> response.contentUnchecked().toString());
  }

  /**
   * The account endpoints check the stored data view and search units against the same scope of the
   * manager too, also when the data capture units of the user lie inside.
   */
  @ParameterizedTest
  @MethodSource("accountEndpointsOnViewOrSearchOutside")
  void accountEndpointOnUserWithViewOrSearchOutsideManagerScopeIsRefused(
      String endpoint, String target) {
    User user =
        switch (target) {
          case "view-outside" -> existingUser("target", Set.of(badjia), Set.of(kenema), Set.of());
          case "search-outside" -> existingUser("target", Set.of(badjia), Set.of(), Set.of(kenema));
          default -> existingUser("target", Set.of(kenema), Set.of(kenema), Set.of());
        };
    accountTarget(user);
    if ("view-inside-capture-outside-view".equals(target)) {
      switchToManager(Set.of(country), Set.of(bo), Set.of());
    } else {
      switchToManager(Set.of(bo), Set.of(), Set.of());
    }

    HttpResponse response = POST("/users/" + user.getUid() + "/" + endpoint);

    assertEquals(
        HttpStatus.FORBIDDEN, response.status(), () -> response.contentUnchecked().toString());
    assertEquals(ErrorCode.E7617, response.error(HttpStatus.FORBIDDEN).getErrorCode());
    switchToAdminUser();
    User stored = userService.getUser(user.getUid());
    assertFalse(stored.isDisabled());
    assertNull(stored.getAccountExpiry());
    assertNotNull(stored.getSecret());
  }

  static Stream<Arguments> accountEndpointsOnViewOrSearchOutside() {
    return Stream.of(ENABLED, DISABLED, EXPIRED, UNEXPIRED, RESET, TWO_FA_DISABLED)
        .flatMap(
            endpoint ->
                Stream.of("view-outside", "search-outside", "view-inside-capture-outside-view")
                    .map(target -> Arguments.of(endpoint, target)));
  }

  @ParameterizedTest
  @ValueSource(strings = {ENABLED, DISABLED, EXPIRED, UNEXPIRED, RESET, TWO_FA_DISABLED})
  void accountEndpointOnUserWithViewAndSearchInsideManagerScopesButOutsideItsCaptureIsAccepted(
      String endpoint) {
    User target = accountTarget(Set.of(badjia), Set.of(kenema), Set.of(kenema));
    switchToManager(Set.of(bo), Set.of(country), Set.of(country));

    HttpResponse response = POST("/users/" + target.getUid() + "/" + endpoint);

    assertEquals(
        HttpStatus.Series.SUCCESSFUL,
        response.series(),
        () -> response.contentUnchecked().toString());
  }

  /**
   * A user without data capture units is bounded by its data view and search units instead: as on
   * delete, they must lie within the manager's data capture scope, also when the update adds
   * nothing. They must also lie within the manager's same scope (see below).
   */
  @ParameterizedTest
  @ValueSource(strings = {"put-unchanged", "put-password", "patch-password", "patch-rename"})
  void updateOfUserWithoutCaptureWithViewAndSearchOutsideManagerCaptureIsRefused(String edit) {
    User target = existingUser("target", Set.of(), Set.of(kenema), Set.of(kenema));
    String password = target.getPassword();
    String firstName = target.getFirstName();
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertEquals(
        List.of(
            "dataViewOrganisationUnits:" + kenema.getUid(),
            "teiSearchOrganisationUnits:" + kenema.getUid()),
        errors(
            update(edit, target, userJson("target", List.of(), List.of(kenema), List.of(kenema))),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
    switchToAdminUser();
    User stored = userService.getUser(target.getUid());
    assertEquals(password, stored.getPassword());
    assertEquals(firstName, stored.getFirstName());
  }

  /**
   * A user without capture units is never easier to change than one with capture units: its data
   * view units must also lie within the manager's data view, not only within its capture.
   */
  @ParameterizedTest
  @ValueSource(strings = {"put-unchanged", "put-password", "patch-password", "patch-rename"})
  void updateOfUserWithoutCaptureWithViewInsideManagerCaptureButOutsideItsViewIsRefused(
      String edit) {
    User target = existingUser("target", Set.of(), Set.of(kenema), Set.of());
    switchToManager(Set.of(country), Set.of(bo), Set.of());

    assertEquals(
        List.of("dataViewOrganisationUnits:" + kenema.getUid()),
        errors(
            update(edit, target, userJson("target", List.of(), List.of(kenema), List.of())),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  /**
   * The data capture bound alone refuses a user without capture units: its data view and search
   * unit kenema lies inside the manager's data view and search country, but outside its capture bo.
   */
  @ParameterizedTest
  @ValueSource(strings = {"put-unchanged", "put-password", "patch-password", "patch-rename"})
  void updateOfUserWithoutCaptureInsideManagerViewAndSearchButOutsideItsCaptureIsRefused(
      String edit) {
    User target = existingUser("target", Set.of(), Set.of(kenema), Set.of(kenema));
    switchToManager(Set.of(bo), Set.of(country), Set.of(country));

    assertEquals(
        List.of(
            "dataViewOrganisationUnits:" + kenema.getUid(),
            "teiSearchOrganisationUnits:" + kenema.getUid()),
        errors(
            update(edit, target, userJson("target", List.of(), List.of(kenema), List.of(kenema))),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  @ParameterizedTest
  @ValueSource(strings = {ENABLED, DISABLED, EXPIRED, UNEXPIRED, RESET, TWO_FA_DISABLED})
  void accountEndpointOnUserWithoutCaptureInsideManagerViewAndSearchButOutsideItsCaptureIsRefused(
      String endpoint) {
    User target = accountTarget(Set.of(), Set.of(kenema), Set.of(kenema));
    switchToManager(Set.of(bo), Set.of(country), Set.of(country));

    HttpResponse response = POST("/users/" + target.getUid() + "/" + endpoint);

    assertEquals(
        HttpStatus.FORBIDDEN, response.status(), () -> response.contentUnchecked().toString());
    assertEquals(ErrorCode.E7617, response.error(HttpStatus.FORBIDDEN).getErrorCode());
  }

  @ParameterizedTest
  @ValueSource(strings = {ENABLED, DISABLED, EXPIRED, UNEXPIRED, RESET, TWO_FA_DISABLED})
  void accountEndpointOnUserWithoutCaptureWithViewInsideManagerCaptureButOutsideItsViewIsRefused(
      String endpoint) {
    User target = accountTarget(Set.of(), Set.of(kenema), Set.of());
    switchToManager(Set.of(country), Set.of(bo), Set.of());

    HttpResponse response = POST("/users/" + target.getUid() + "/" + endpoint);

    assertEquals(
        HttpStatus.FORBIDDEN, response.status(), () -> response.contentUnchecked().toString());
    assertEquals(ErrorCode.E7617, response.error(HttpStatus.FORBIDDEN).getErrorCode());
  }

  /**
   * A user without capture units inside the manager's capture and a user without any organisation
   * unit can be updated.
   */
  @ParameterizedTest
  @CsvSource({
    "put-unchanged, view-inside",
    "patch-rename, view-inside",
    "put-unchanged, none",
    "patch-rename, none"
  })
  void updateOfUserWithoutCaptureInsideManagerCaptureIsAccepted(String edit, String target) {
    User user = viewTarget(target);
    String json =
        userJson(
            "target",
            List.copyOf(user.getOrganisationUnits()),
            List.copyOf(user.getDataViewOrganisationUnits()),
            List.copyOf(user.getTeiSearchOrganisationUnits()));
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertStatus(HttpStatus.OK, update(edit, user, json));
  }

  @ParameterizedTest
  @ValueSource(strings = {ENABLED, DISABLED, EXPIRED, UNEXPIRED, RESET, TWO_FA_DISABLED})
  void accountEndpointOnUserWithoutCaptureWithViewAndSearchOutsideManagerCaptureIsRefused(
      String endpoint) {
    User target = accountTarget(Set.of(), Set.of(kenema), Set.of(kenema));
    switchToManager(Set.of(bo), Set.of(), Set.of());

    HttpResponse response = POST("/users/" + target.getUid() + "/" + endpoint);

    assertEquals(
        HttpStatus.FORBIDDEN, response.status(), () -> response.contentUnchecked().toString());
    assertEquals(ErrorCode.E7617, response.error(HttpStatus.FORBIDDEN).getErrorCode());
    switchToAdminUser();
    User stored = userService.getUser(target.getUid());
    assertFalse(stored.isDisabled());
    assertNull(stored.getAccountExpiry());
    assertNotNull(stored.getSecret());
  }

  @ParameterizedTest
  @CsvSource({
    ENABLED + ", view-inside",
    DISABLED + ", view-inside",
    EXPIRED + ", view-inside",
    UNEXPIRED + ", view-inside",
    RESET + ", view-inside",
    TWO_FA_DISABLED + ", view-inside"
  })
  void accountEndpointOnUserWithoutCaptureInsideManagerCaptureIsAccepted(
      String endpoint, String target) {
    User user = viewTarget(target);
    accountTarget(user);
    switchToManager(Set.of(bo), Set.of(), Set.of());

    HttpResponse response = POST("/users/" + user.getUid() + "/" + endpoint);

    assertEquals(
        HttpStatus.Series.SUCCESSFUL,
        response.series(),
        () -> response.contentUnchecked().toString());
  }

  /** Without data view units, the capture units a save adds are checked against the view. */
  @Test
  void captureAddedToUserWithoutViewMustBeInsideManagerView() {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(country), Set.of(bo), Set.of());

    assertEquals(
        List.of("dataViewOrganisationUnits:" + kenema.getUid()),
        errors(
            PUT(
                "/users/" + target.getUid(),
                userJson("target", List.of(badjia, kenema), List.of(), List.of())),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  /** Without data view units, a stored capture unit outside the manager's view is kept. */
  @Test
  void storedCaptureOutsideManagerViewOfUserWithoutViewIsAccepted() {
    User target = existingUser("target", Set.of(kenema), Set.of(), Set.of());
    switchToManager(Set.of(country), Set.of(bo), Set.of());

    assertStatus(
        HttpStatus.OK,
        PATCH(
            "/users/" + target.getUid(),
            "[{'op':'replace','path':'/firstName','value':'Renamed'}]"));
  }

  /**
   * A save that empties the data view lets the user view data for all its capture units, so the
   * whole capture set is checked against the manager's view, also the stored units.
   */
  @Test
  void emptyingViewChecksWholeCaptureAgainstManagerView() {
    User target = existingUser("target", Set.of(kenema), Set.of(badjia), Set.of());
    switchToManager(Set.of(country), Set.of(bo), Set.of());

    assertEquals(
        List.of("dataViewOrganisationUnits:" + kenema.getUid()),
        errors(
            PUT(
                "/users/" + target.getUid(),
                userJson("target", List.of(kenema), List.of(), List.of())),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  @Test
  void emptyingViewIsAcceptedWhenWholeCaptureIsInsideManagerView() {
    User target = existingUser("target", Set.of(badjia), Set.of(bo), Set.of());
    switchToManager(Set.of(country), Set.of(bo), Set.of());

    assertStatus(
        HttpStatus.OK,
        PUT(
            "/users/" + target.getUid(),
            userJson("target", List.of(badjia), List.of(), List.of())));
  }

  // -------------------------------------------------------------------------
  // Data capture organisation unit is required
  // -------------------------------------------------------------------------

  @Test
  void createWithoutCaptureUnitIsRejected() {
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertEquals(
        List.of("organisationUnits:organisationUnits"),
        errors(
            POST("/users", userJson("ynone", List.of(), List.of(), List.of())),
            HttpStatus.CONFLICT,
            ErrorCode.E4000));
  }

  @Test
  void metadataImportOfUserWithoutCaptureUnitIsRejected() {
    switchToManager(Set.of(bo), Set.of(), Set.of());

    HttpResponse response =
        POST("/metadata", "{'users':[" + userJson("ynone", List.of(), List.of(), List.of()) + "]}");

    assertEquals(
        List.of("organisationUnits:organisationUnits"),
        errors(response, HttpStatus.CONFLICT, ErrorCode.E4000));
  }

  /** An existing user without capture unit can be edited: E4000 needs a removal or a create. */
  @ParameterizedTest
  @ValueSource(strings = {"rename", "password", "role"})
  void editOfExistingUserWithoutCaptureUnitIsAccepted(String edit) {
    User target = existingUser("target", Set.of(), Set.of(), Set.of());
    switchToManager(Set.of(country), Set.of(), Set.of());

    String patch =
        switch (edit) {
          case "rename" -> "[{'op':'replace','path':'/firstName','value':'Renamed'}]";
          case "password" -> "[{'op':'add','path':'/password','value':'" + PASSWORD + "x'}]";
          default ->
              "[{'op':'add','path':'/userRoles','value':[{'id':'%s'}]}]"
                  .formatted(plainRole.getUid());
        };

    assertStatus(HttpStatus.OK, PATCH("/users/" + target.getUid(), patch));
  }

  @Test
  void editOfExistingUserWithoutCaptureUnitIsAcceptedWhenOneIsAdded() {
    User target = existingUser("target", Set.of(), Set.of(), Set.of());
    switchToManager(Set.of(country), Set.of(), Set.of());

    assertStatus(
        HttpStatus.OK,
        PUT("/users/" + target.getUid(), userJson("target", List.of(bo), List.of(), List.of())));
  }

  @Test
  void removingLastCaptureUnitIsRejected() {
    User target = existingUser("target", Set.of(bo), Set.of(), Set.of());
    switchToManager(Set.of(country), Set.of(), Set.of());

    assertEquals(
        List.of("organisationUnits:organisationUnits"),
        errors(
            PATCH(
                "/users/" + target.getUid(),
                "[{'op':'replace','path':'/organisationUnits','value':[]}]"),
            HttpStatus.CONFLICT,
            ErrorCode.E4000));
  }

  /**
   * A user without data capture units views data only for its data view units, so the last one
   * cannot be removed: without either the user would have no organisation unit limit.
   */
  @Test
  void removingLastViewUnitOfUserWithoutCaptureUnitIsRejected() {
    User target = existingUser("target", Set.of(), Set.of(badjia), Set.of());
    switchToManager(Set.of(country), Set.of(), Set.of());

    assertEquals(
        List.of("organisationUnits:organisationUnits"),
        errors(
            PATCH(
                "/users/" + target.getUid(),
                "[{'op':'replace','path':'/dataViewOrganisationUnits','value':[]}]"),
            HttpStatus.CONFLICT,
            ErrorCode.E4000));
  }

  @Test
  void removingLastViewUnitOfUserWithoutCaptureUnitIsAcceptedWhenOneIsAdded() {
    User target = existingUser("target", Set.of(), Set.of(badjia), Set.of());
    switchToManager(Set.of(country), Set.of(), Set.of());

    assertStatus(
        HttpStatus.OK,
        PUT("/users/" + target.getUid(), userJson("target", List.of(bo), List.of(), List.of())));
  }

  /** Saves that do not go through the user import are not affected. */
  @Test
  void userWithoutCaptureUnitCanStillEditOwnProfile() {
    User target = existingUser("target", Set.of(), Set.of(), Set.of());
    switchContextToUser(target);

    assertStatus(HttpStatus.OK, PUT("/me", "{'firstName':'Renamed'}"));
  }

  @Test
  void superuserMayCreateUserWithoutCaptureUnit() {
    assertStatus(
        HttpStatus.CREATED, POST("/users", userJson("ynone", List.of(), List.of(), List.of())));
  }

  // -------------------------------------------------------------------------
  // Data view max organisation unit level
  // -------------------------------------------------------------------------

  /**
   * The manager has capture bo (level 2), data view country (level 1) and max level 2. A user it
   * creates needs a level of at most 2: without one it could run analytics on the facilities below
   * its data view units, which the manager cannot.
   */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {"none, CONFLICT", "5, CONFLICT", "3, CONFLICT", "2, CREATED", "1, CREATED"})
  void createNeedsALevelNotDeeperThanManagers(Integer userLevel, HttpStatus expected) {
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);

    HttpResponse response =
        POST(
            "/users",
            withLevel(userJson("ylevel", List.of(badjia), List.of(country), List.of()), userLevel));

    assertEquals(expected, response.status(), () -> response.contentUnchecked().toString());
    if (expected == HttpStatus.CONFLICT) {
      assertEquals(
          List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
          errors(response, HttpStatus.CONFLICT, ErrorCode.E4008));
      switchToAdminUser();
      assertNull(userService.getUserByUsername("ylevel"));
    }
  }

  /** The error states the range the manager may give. */
  @Test
  void levelErrorStatesTheAllowedRange() {
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);

    HttpResponse response =
        POST("/users", userJson("ylevel", List.of(badjia), List.of(country), List.of()));

    String message = errorReport(response, ErrorCode.E4008).getMessage();
    assertTrue(message.endsWith("[1 to 2], but number given was null"), message);
  }

  /** The level is compared independently of the organisation units of the user. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "no-view, none, CONFLICT",
        "no-view, 3, CONFLICT",
        "no-view, 2, CREATED",
        "view-inside-capture, none, CONFLICT",
        "view-inside-capture, 5, CONFLICT",
        "view-inside-capture, 1, CREATED"
      })
  void createInsideManagerCaptureNeedsALevelNotDeeperThanManagers(
      String view, Integer userLevel, HttpStatus expected) {
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);
    List<OrganisationUnit> dataView = "no-view".equals(view) ? List.of() : List.of(badjia);

    HttpResponse response =
        POST(
            "/users",
            withLevel(userJson("yinside", List.of(badjia), dataView, List.of()), userLevel));

    assertEquals(expected, response.status(), () -> response.contentUnchecked().toString());
  }

  /** A manager without a max level does not limit the level of the user. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {"none", "7"})
  void managerWithoutMaxLevelDoesNotLimitTheLevel(Integer userLevel) {
    switchToManager(Set.of(bo), Set.of(country), Set.of());

    assertStatus(
        HttpStatus.CREATED,
        POST(
            "/users",
            withLevel(userJson("ywide", List.of(badjia), List.of(country), List.of()), userLevel)));
  }

  /**
   * An update that changes the level must leave it set and not deeper than the manager's; clearing
   * a stored level removes the limit, so it is rejected too.
   */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "none, 3, CONFLICT",
        "none, 2, OK",
        "2, none, CONFLICT",
        "2, 5, CONFLICT",
        "5, 4, CONFLICT",
        "5, 2, OK",
        "3, 1, OK"
      })
  void updateChangingLevelNeedsALevelNotDeeperThanManagers(
      Integer storedLevel, Integer newLevel, HttpStatus expected) {
    User target = existingUser("target", Set.of(badjia), Set.of(badjia), Set.of(), storedLevel);
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);

    HttpResponse response =
        PUT(
            "/users/" + target.getUid(),
            withLevel(userJson("target", List.of(badjia), List.of(badjia), List.of()), newLevel));

    assertEquals(expected, response.status(), () -> response.contentUnchecked().toString());
    if (expected == HttpStatus.CONFLICT) {
      assertEquals(
          List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
          errors(response, HttpStatus.CONFLICT, ErrorCode.E4008));
    }
  }

  /**
   * An update that does not touch the level of a user whose data view units lie inside the
   * manager's capture passes, also with a deeper or no stored level: existing users are not
   * migrated.
   */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {"none", "5"})
  void updateNotTouchingLevelIsAcceptedWhenKeptViewIsInsideManagerCapture(Integer storedLevel) {
    User target = existingUser("target", Set.of(badjia), Set.of(badjia), Set.of(), storedLevel);
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);

    assertStatus(
        HttpStatus.OK,
        PATCH(
            "/users/" + target.getUid(),
            "[{'op':'replace','path':'/firstName','value':'Renamed'}]"));
  }

  /**
   * A manager with capture bo, data view country and a max level changes a stored user with capture
   * badjia only when the user's level bounds what the user views outside the manager's capture:
   * data view country needs a level that is set and not deeper than the manager's, also when the
   * update does not touch the level, and on the account endpoints. Data view badjia, or a manager
   * without a max level, does not check the level.
   */
  @ParameterizedTest(name = "{0} view={1} storedLevel={2} managerLevel={3}")
  @MethodSource("storedLevelCases")
  void storedLevelIsCheckedWhenKeptViewReachesOutsideManagerCapture(
      String action, String view, Integer storedLevel, Integer managerLevel) {
    OrganisationUnit viewUnit = "country".equals(view) ? country : badjia;
    User target =
        accountTarget(
            existingUser("target", Set.of(badjia), Set.of(viewUnit), Set.of(), storedLevel));
    switchToManager(Set.of(bo), Set.of(country), Set.of(), managerLevel);
    boolean refused =
        managerLevel != null
            && viewUnit == country
            && (storedLevel == null || storedLevel > managerLevel);
    boolean update = action.startsWith("put-") || action.startsWith("patch-");

    HttpResponse response =
        update
            ? update(
                action,
                target,
                withLevel(
                    userJson("target", List.of(badjia), List.of(viewUnit), List.of()), storedLevel))
            : POST("/users/" + target.getUid() + "/" + action);

    if (!refused) {
      assertEquals(
          HttpStatus.Series.SUCCESSFUL,
          response.series(),
          () -> response.contentUnchecked().toString());
    } else if (update) {
      assertEquals(
          List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
          errors(response, HttpStatus.CONFLICT, ErrorCode.E4008));
    } else {
      assertEquals(
          HttpStatus.FORBIDDEN, response.status(), () -> response.contentUnchecked().toString());
      assertEquals(ErrorCode.E4008, response.error(HttpStatus.FORBIDDEN).getErrorCode());
      switchToAdminUser();
      User stored = userService.getUser(target.getUid());
      assertFalse(stored.isDisabled());
      assertNull(stored.getAccountExpiry());
      assertNotNull(stored.getSecret());
    }
  }

  static Stream<Arguments> storedLevelCases() {
    List<Arguments> cases = new ArrayList<>();
    for (String action :
        List.of(
            "put-unchanged",
            "put-password",
            "patch-rename",
            ENABLED,
            DISABLED,
            EXPIRED,
            UNEXPIRED,
            RESET,
            TWO_FA_DISABLED)) {
      for (String view : List.of("country", "badjia")) {
        for (Integer storedLevel : Arrays.asList(null, 5, 2, 1)) {
          for (Integer managerLevel : Arrays.asList(2, null)) {
            cases.add(Arguments.of(action, view, storedLevel, managerLevel));
          }
        }
      }
    }
    return cases.stream();
  }

  /**
   * An update that gives a user viewing outside the manager's capture a level within the manager's,
   * or that removes the data view units outside the manager's capture, makes the user one the
   * manager may change, so it passes.
   */
  @ParameterizedTest
  @CsvSource({"sets-level-2, OK", "sets-level-3, CONFLICT", "removes-country, OK"})
  void updateGivingLevelOrRemovingViewOutsideManagerCapture(String change, HttpStatus expected) {
    User target = existingUser("target", Set.of(badjia), Set.of(badjia, country), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);
    String json =
        switch (change) {
          case "sets-level-2" ->
              withLevel(
                  userJson("target", List.of(badjia), List.of(badjia, country), List.of()), 2);
          case "sets-level-3" ->
              withLevel(
                  userJson("target", List.of(badjia), List.of(badjia, country), List.of()), 3);
          default -> userJson("target", List.of(badjia), List.of(badjia), List.of());
        };

    HttpResponse response = PUT("/users/" + target.getUid(), json);

    assertEquals(expected, response.status(), () -> response.contentUnchecked().toString());
  }

  /**
   * Widening the data view of a user without a level needs a level, also when the update does not
   * change it, by PUT and PATCH.
   */
  @ParameterizedTest
  @ValueSource(strings = {"put", "patch"})
  void updateWideningViewWithoutLevelIsRejected(String method) {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);
    String url = "/users/" + target.getUid();

    HttpResponse response =
        "put".equals(method)
            ? PUT(url, userJson("target", List.of(badjia), List.of(country), List.of()))
            : PATCH(
                url,
                "[{'op':'add','path':'/dataViewOrganisationUnits','value':[{'id':'%s'}]}]"
                    .formatted(country.getUid()));

    assertEquals(
        List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
        errors(response, HttpStatus.CONFLICT, ErrorCode.E4008));
  }

  /** An update that adds data view units checks the stored level, which it does not change. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {"none, CONFLICT", "5, CONFLICT", "2, OK"})
  void updateAddingViewChecksTheUnchangedLevel(Integer storedLevel, HttpStatus expected) {
    User target = existingUser("target", Set.of(badjia), Set.of(badjia), Set.of(), storedLevel);
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);

    HttpResponse response =
        PATCH(
            "/users/" + target.getUid(),
            "[{'op':'add','path':'/dataViewOrganisationUnits','value':[{'id':'%s'},{'id':'%s'}]}]"
                .formatted(badjia.getUid(), country.getUid()));

    assertEquals(expected, response.status(), () -> response.contentUnchecked().toString());
    if (expected == HttpStatus.CONFLICT) {
      assertEquals(
          List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
          errors(response, HttpStatus.CONFLICT, ErrorCode.E4008));
    }
  }

  /**
   * A user without data view units views data for its capture units. An update that adds capture
   * units to such a user, or empties its data view, so changes what it views and checks the level
   * it does not change.
   */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "adds-capture, none, CONFLICT",
        "adds-capture, 5, CONFLICT",
        "adds-capture, 2, OK",
        "gets-capture, none, CONFLICT",
        "gets-capture, 2, OK",
        "empties-view, none, CONFLICT",
        "empties-view, 5, CONFLICT",
        "empties-view, 2, OK"
      })
  void updateChangingViewThroughCaptureChecksTheUnchangedLevel(
      String change, Integer storedLevel, HttpStatus expected) {
    User target = levelTarget(change, storedLevel);
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);

    HttpResponse response = changeViewThroughCapture(change, target);

    assertEquals(expected, response.status(), () -> response.contentUnchecked().toString());
    if (expected == HttpStatus.CONFLICT) {
      assertEquals(
          List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
          errors(response, HttpStatus.CONFLICT, ErrorCode.E4008));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"adds-capture", "gets-capture", "empties-view"})
  void updateChangingViewThroughCaptureUnderManagerWithoutLevelIsAccepted(String change) {
    User target = levelTarget(change, null);
    switchToManager(Set.of(bo), Set.of(country), Set.of());

    assertStatus(HttpStatus.OK, changeViewThroughCapture(change, target));
  }

  /** Capture units added to a user with data view units do not change what it views. */
  @Test
  void updateAddingCaptureToUserWithViewDoesNotCheckTheLevel() {
    User target = existingUser("target", Set.of(badjia), Set.of(badjia), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);

    assertStatus(HttpStatus.OK, changeViewThroughCapture("adds-capture", target));
  }

  /**
   * An update that touches neither level, view nor capture of a user without data view units or
   * level passes: existing users are not migrated.
   */
  @ParameterizedTest
  @ValueSource(strings = {"put-unchanged", "patch-rename"})
  void updateNotChangingViewOfUserWithoutViewOrLevelIsAccepted(String edit) {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);

    assertStatus(HttpStatus.OK, update(edit, target, badjia));
  }

  @Test
  void updateWideningViewOutsideManagerCaptureWithLevelIsAccepted() {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);

    assertStatus(
        HttpStatus.OK,
        PUT(
            "/users/" + target.getUid(),
            withLevel(userJson("target", List.of(badjia), List.of(country), List.of()), 2)));
  }

  @Test
  void metadataImportOfUserWithViewOutsideManagerCaptureWithoutLevelIsRejected() {
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);

    HttpResponse response =
        POST(
            "/metadata",
            "{'users':[" + userJson("ylevel", List.of(badjia), List.of(country), List.of()) + "]}");

    assertEquals(
        List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
        errors(response, HttpStatus.CONFLICT, ErrorCode.E4008));
  }

  /** The replica copies the data view units of the source and no level, so it is checked. */
  @Test
  void replicaOfSourceWithViewOutsideManagerCaptureWithoutLevelIsRejected() {
    User source = existingUser("source", Set.of(badjia), Set.of(country), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(), 2, "F_REPLICATE_USER");

    HttpResponse response = POST("/users/" + source.getUid() + "/replica", replica());

    assertEquals(HttpStatus.FORBIDDEN, response.status());
    assertEquals(ErrorCode.E4008, response.error(HttpStatus.FORBIDDEN).getErrorCode());
  }

  // -------------------------------------------------------------------------
  // Delete
  // -------------------------------------------------------------------------

  /** The data capture unit rule does not apply when a user is deleted. */
  @Test
  void deleteOfUserWithoutCaptureUnitIsAccepted() {
    User user = existingUser("target", Set.of(), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of(), "F_USER_DELETE");

    assertStatus(HttpStatus.OK, DELETE("/users/" + user.getUid()));
    switchToAdminUser();
    assertNull(userService.getUser(user.getUid()));
  }

  /** The payload of the delete has only the id, so no data capture unit. */
  @Test
  void metadataImportDeleteOfUserByIdIsAccepted() {
    User user = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of(), "F_USER_DELETE");

    assertStatus(
        HttpStatus.OK,
        POST(
            "/metadata?importStrategy=DELETE", "{'users':[{'id':'%s'}]}".formatted(user.getUid())));
    switchToAdminUser();
    assertNull(userService.getUser(user.getUid()));
  }

  /**
   * As before the per-scope rules, a delete checks all organisation units of the user against the
   * manager's data capture scope.
   */
  @ParameterizedTest
  @CsvSource({
    "capture-outside, organisationUnits",
    "view-outside-capture, dataViewOrganisationUnits",
    "search-outside-capture, teiSearchOrganisationUnits"
  })
  void deleteOfUserWithUnitOutsideManagerCaptureIsRefused(String target, String scope) {
    User user =
        switch (target) {
          case "capture-outside" -> existingUser("target", Set.of(kenema), Set.of(), Set.of());
          case "view-outside-capture" ->
              existingUser("target", Set.of(badjia), Set.of(country), Set.of());
          default -> existingUser("target", Set.of(badjia), Set.of(), Set.of(country));
        };
    OrganisationUnit outside = "capture-outside".equals(target) ? kenema : country;
    switchToManager(Set.of(bo), Set.of(), Set.of(), "F_USER_DELETE");

    assertEquals(
        List.of(scope + ":" + outside.getUid()),
        errors(DELETE("/users/" + user.getUid()), HttpStatus.CONFLICT, ErrorCode.E7617));
    switchToAdminUser();
    assertNotNull(userService.getUser(user.getUid()));
  }

  /**
   * The save rules do not apply on delete: a user within the manager's data capture scope is
   * deleted, also when its data view comes from capture units outside the manager's data view and
   * it has no data view max level.
   */
  @Test
  void deleteOfUserBreakingOnlyTheSaveRulesIsAccepted() {
    User user = existingUser("target", Set.of(kenema), Set.of(), Set.of());
    switchToManager(Set.of(country), Set.of(bo), Set.of(), 2, "F_USER_DELETE");

    assertStatus(HttpStatus.OK, DELETE("/users/" + user.getUid()));
    switchToAdminUser();
    assertNull(userService.getUser(user.getUid()));
  }

  /** The role check still applies on delete: the manager may not give its own role. */
  @Test
  void deleteOfUserWithRoleManagerCannotGiveIsRefused() {
    User manager = switchToManager(Set.of(bo), Set.of(), Set.of(), "F_USER_DELETE");
    switchToAdminUser();
    User user = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    user.getUserRoles().addAll(manager.getUserRoles());
    userService.updateUser(user);
    switchContextToUser(manager);

    HttpResponse response = DELETE("/users/" + user.getUid());

    assertEquals(
        HttpStatus.CONFLICT, response.status(), () -> response.contentUnchecked().toString());
    assertNotNull(errorReport(response, ErrorCode.E3003));
    switchToAdminUser();
    assertNotNull(userService.getUser(user.getUid()));
  }

  @Test
  void deleteOfUserWithAllAuthorityIsRefused() {
    User user = createUserWithAuth("target", "ALL");
    user.getOrganisationUnits().add(badjia);
    userService.updateUser(user);
    switchToManager(Set.of(bo), Set.of(), Set.of(), "F_USER_DELETE");

    HttpResponse response = DELETE("/users/" + user.getUid());

    assertEquals(
        HttpStatus.CONFLICT, response.status(), () -> response.contentUnchecked().toString());
    switchToAdminUser();
    assertNotNull(userService.getUser(user.getUid()));
  }

  // -------------------------------------------------------------------------
  // Invite
  // -------------------------------------------------------------------------

  @Test
  void inviteFollowingTheRulesIsAccepted() {
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertStatus(
        HttpStatus.CREATED, POST("/users/invite", inviteJson("yinvited", List.of(badjia))));
  }

  @Test
  void inviteWithCaptureOutsideManagerCaptureIsRejected() {
    switchToManager(Set.of(bo), Set.of(), Set.of());

    HttpResponse response = POST("/users/invite", inviteJson("yinvited", List.of(kenema)));

    assertEquals(
        List.of(
            "organisationUnits:" + kenema.getUid(), "dataViewOrganisationUnits:" + kenema.getUid()),
        errors(response, HttpStatus.CONFLICT, ErrorCode.E7617));
    switchToAdminUser();
    assertNull(userService.getUserByUsername("yinvited"));
  }

  @Test
  void inviteWithoutCaptureUnitIsRejected() {
    switchToManager(Set.of(bo), Set.of(), Set.of());

    HttpResponse response = POST("/users/invite", inviteJson("yinvited", List.of()));

    assertEquals(
        List.of("organisationUnits:organisationUnits"),
        errors(response, HttpStatus.CONFLICT, ErrorCode.E4000));
    switchToAdminUser();
    assertNull(userService.getUserByUsername("yinvited"));
  }

  /** The bulk invite answers 204 and creates only the invites that follow the rules. */
  @Test
  void bulkInviteCreatesOnlyTheInvitesFollowingTheRules() {
    switchToManager(Set.of(bo), Set.of(), Set.of());

    assertStatus(
        HttpStatus.NO_CONTENT,
        POST(
            "/users/invites",
            "{'users':[%s,%s,%s]}"
                .formatted(
                    inviteJson("yinside", List.of(badjia)),
                    inviteJson("youtside", List.of(kenema)),
                    inviteJson("ynone", List.of()))));

    switchToAdminUser();
    assertNotNull(userService.getUserByUsername("yinside"));
    assertNull(userService.getUserByUsername("youtside"));
    assertNull(userService.getUserByUsername("ynone"));
  }

  // -------------------------------------------------------------------------
  // Replica
  // -------------------------------------------------------------------------

  @Test
  void replicaOfSourceWithViewInsideManagerViewButOutsideItsCaptureIsAccepted() {
    User source = existingUser("source", Set.of(badjia), Set.of(country), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(), "F_REPLICATE_USER");

    assertStatus(HttpStatus.CREATED, POST("/users/" + source.getUid() + "/replica", replica()));
  }

  @ParameterizedTest
  @CsvSource({"view-outside, E7617", "capture-outside-view, E7617", "no-capture, E4000"})
  void replicaOfSourceBreakingTheRulesIsRejected(String source, ErrorCode expected) {
    User src =
        switch (source) {
          case "view-outside" -> existingUser("source", Set.of(bo), Set.of(kenema), Set.of());
          case "capture-outside-view" -> existingUser("source", Set.of(kenema), Set.of(), Set.of());
          default -> existingUser("source", Set.of(), Set.of(), Set.of());
        };
    switchToManager(Set.of(country), Set.of(bo), Set.of(), "F_REPLICATE_USER");

    HttpResponse response = POST("/users/" + src.getUid() + "/replica", replica());

    assertEquals(HttpStatus.FORBIDDEN, response.status());
    assertEquals(expected, response.error(HttpStatus.FORBIDDEN).getErrorCode());
    switchToAdminUser();
    assertNull(userService.getUserByUsername("clone"), "no replica must be created");
  }

  // -------------------------------------------------------------------------
  // Collection endpoints: the rules of the update that gives the same user
  // -------------------------------------------------------------------------

  /**
   * A change of an organisation unit scope through the collection endpoints of a user ({@code
   * /users/{uid}/{scope}} and {@code /users/{uid}/{scope}/{ou}}), or of the data capture users of
   * an organisation unit ({@code /organisationUnits/{ou}/users}), gives the result of the PUT that
   * gives the same user. Each change runs both ways and expects the same result: OK, or the same
   * error code (403 on the collection endpoints, 409 on the PUT).
   */
  @ParameterizedTest(name = "{0} via {1}: {2}")
  @MethodSource("collectionChanges")
  void collectionChangeGivesTheResultOfTheEquivalentUpdate(
      String change, String via, String expected) {
    CollectionChange c = collectionChange(change);
    String url = "/users/" + c.target().getUid();

    boolean viaCollection = "collection".equals(via);
    HttpResponse response =
        viaCollection
            ? c.call().apply(url)
            : PUT(
                url,
                withLevel(
                        userJson("target", c.capture(), c.dataView(), c.search()),
                        c.target().getDataViewMaxOrganisationUnitLevel())
                    .replace("'password':'" + PASSWORD + "',", ""));

    if ("OK".equals(expected)) {
      assertStatus(HttpStatus.OK, response);
    } else if (viaCollection) {
      assertEquals(
          ErrorCode.valueOf(expected), response.error(HttpStatus.FORBIDDEN).getErrorCode());
    } else {
      assertEquals(
          Set.of(ErrorCode.valueOf(expected)),
          errorCodes(response, HttpStatus.CONFLICT),
          () -> response.contentUnchecked().toString());
    }
  }

  static Stream<Arguments> collectionChanges() {
    return Stream.of(
            "add-capture-outside, E7617",
            "add-view-inside-manager-view-outside-its-capture, OK",
            "add-search-inside-manager-search-outside-its-capture, OK",
            "add-capture-to-user-outside, E7617",
            "add-capture-to-user-outside-by-payload, E7617",
            "replace-capture-keeping-unit-outside, E7617",
            "add-capture-to-user-with-view-outside, E7617",
            "superuser-adds-capture-to-user-outside, OK",
            "remove-capture-outside, OK",
            "remove-view-outside, OK",
            "remove-last-capture, E4000",
            "remove-last-capture-by-payload, E4000",
            "replace-capture-with-none, E4000",
            "remove-last-view-of-user-without-capture, E4000",
            "add-capture-to-user-with-view-outside-manager-capture-without-level, E4008",
            "add-capture-to-user-with-view-outside-manager-capture-deeper-level, E4008",
            "add-capture-to-user-with-view-outside-manager-capture-level-within, OK",
            "add-view-outside-manager-capture-without-level, E4008",
            "add-view-outside-manager-capture-level-within, OK",
            "org-unit-adds-user-inside, OK",
            "org-unit-adds-user-outside, E7617",
            "org-unit-adds-user-outside-by-payload, E7617",
            "org-unit-adds-user-with-view-outside, E7617",
            "superuser-org-unit-adds-user-outside, OK",
            "org-unit-removes-user-outside-unit, OK",
            "org-unit-removes-last-capture-of-user, E4000",
            "org-unit-removes-last-capture-of-user-by-payload, E4000",
            "org-unit-replaces-users-removing-last-capture, E4000",
            "org-unit-adds-user-with-view-outside-manager-capture-without-level, E4008")
        .map(line -> line.split(", "))
        .flatMap(c -> Stream.of("collection", "put").map(via -> Arguments.of(c[0], via, c[1])));
  }

  /**
   * The stored user "target", the collection call on its URL, and the organisation units of the
   * user that call gives.
   */
  private record CollectionChange(
      User target,
      Function<String, HttpResponse> call,
      List<OrganisationUnit> capture,
      List<OrganisationUnit> dataView,
      List<OrganisationUnit> search) {}

  /**
   * Creates the stored user and switches to the manager of the given change. The manager has
   * capture bo, unless the change says otherwise.
   */
  private CollectionChange collectionChange(String change) {
    return switch (change) {
      case "add-capture-outside" -> {
        User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of());
        yield new CollectionChange(
            target,
            url -> POST(url + "/organisationUnits/" + kenema.getUid()),
            List.of(badjia, kenema),
            List.of(),
            List.of());
      }
      case "add-view-inside-manager-view-outside-its-capture" -> {
        User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
        switchToManager(Set.of(bo), Set.of(kenema), Set.of());
        yield new CollectionChange(
            target,
            url -> POST(url + "/dataViewOrganisationUnits/" + kenema.getUid()),
            List.of(badjia),
            List.of(kenema),
            List.of());
      }
      case "add-search-inside-manager-search-outside-its-capture" -> {
        User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of(kenema));
        yield new CollectionChange(
            target,
            url -> POST(url + "/teiSearchOrganisationUnits/" + kenema.getUid()),
            List.of(badjia),
            List.of(),
            List.of(kenema));
      }
      case "add-capture-to-user-outside", "superuser-adds-capture-to-user-outside" -> {
        User target = existingUser("target", Set.of(kenema), Set.of(), Set.of());
        if (change.startsWith("superuser")) {
          switchToNewUser("superuser", "ALL");
        } else {
          switchToManager(Set.of(bo), Set.of(), Set.of());
        }
        yield new CollectionChange(
            target,
            url -> POST(url + "/organisationUnits/" + badjia.getUid()),
            List.of(kenema, badjia),
            List.of(),
            List.of());
      }
      case "add-capture-to-user-outside-by-payload" -> {
        User target = existingUser("target", Set.of(kenema), Set.of(), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of());
        yield new CollectionChange(
            target,
            url ->
                POST(
                    url + "/organisationUnits", "{'additions':[{'id':'" + badjia.getUid() + "'}]}"),
            List.of(kenema, badjia),
            List.of(),
            List.of());
      }
      case "replace-capture-keeping-unit-outside" -> {
        User target = existingUser("target", Set.of(kenema), Set.of(), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of());
        yield new CollectionChange(
            target,
            url ->
                PUT(
                    url + "/organisationUnits",
                    "{'identifiableObjects':[{'id':'%s'},{'id':'%s'}]}"
                        .formatted(kenema.getUid(), badjia.getUid())),
            List.of(kenema, badjia),
            List.of(),
            List.of());
      }
      case "add-capture-to-user-with-view-outside" -> {
        User target = existingUser("target", Set.of(badjia), Set.of(kenema), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of());
        yield new CollectionChange(
            target,
            url -> POST(url + "/organisationUnits/" + bo.getUid()),
            List.of(badjia, bo),
            List.of(kenema),
            List.of());
      }
      case "remove-capture-outside" -> {
        User target = existingUser("target", Set.of(badjia, kenema), Set.of(), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of());
        yield new CollectionChange(
            target,
            url -> DELETE(url + "/organisationUnits/" + kenema.getUid()),
            List.of(badjia),
            List.of(),
            List.of());
      }
      case "remove-view-outside" -> {
        User target = existingUser("target", Set.of(badjia), Set.of(kenema), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of());
        yield new CollectionChange(
            target,
            url -> DELETE(url + "/dataViewOrganisationUnits/" + kenema.getUid()),
            List.of(badjia),
            List.of(),
            List.of());
      }
      case "remove-last-capture", "remove-last-capture-by-payload", "replace-capture-with-none" -> {
        User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of());
        Function<String, HttpResponse> call =
            switch (change) {
              case "remove-last-capture" ->
                  url -> DELETE(url + "/organisationUnits/" + badjia.getUid());
              case "remove-last-capture-by-payload" ->
                  url ->
                      DELETE(
                          url + "/organisationUnits",
                          "{'identifiableObjects':[{'id':'" + badjia.getUid() + "'}]}");
              default -> url -> PUT(url + "/organisationUnits", "{'identifiableObjects':[]}");
            };
        yield new CollectionChange(target, call, List.of(), List.of(), List.of());
      }
      case "remove-last-view-of-user-without-capture" -> {
        User target = existingUser("target", Set.of(), Set.of(badjia), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of());
        yield new CollectionChange(
            target,
            url -> DELETE(url + "/dataViewOrganisationUnits/" + badjia.getUid()),
            List.of(),
            List.of(),
            List.of());
      }
      case "add-capture-to-user-with-view-outside-manager-capture-without-level",
          "add-capture-to-user-with-view-outside-manager-capture-deeper-level",
          "add-capture-to-user-with-view-outside-manager-capture-level-within" -> {
        Integer level =
            change.endsWith("without-level") ? null : change.endsWith("deeper-level") ? 5 : 2;
        User target = existingUser("target", Set.of(badjia), Set.of(country), Set.of(), level);
        switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);
        yield new CollectionChange(
            target,
            url -> POST(url + "/organisationUnits/" + bo.getUid()),
            List.of(badjia, bo),
            List.of(country),
            List.of());
      }
      case "add-view-outside-manager-capture-without-level",
          "add-view-outside-manager-capture-level-within" -> {
        Integer level = change.endsWith("without-level") ? null : 2;
        User target = existingUser("target", Set.of(badjia), Set.of(), Set.of(), level);
        switchToManager(Set.of(bo), Set.of(country), Set.of(), 2);
        yield new CollectionChange(
            target,
            url -> POST(url + "/dataViewOrganisationUnits/" + kenema.getUid()),
            List.of(badjia),
            List.of(kenema),
            List.of());
      }
      case "org-unit-adds-user-inside",
          "org-unit-adds-user-outside",
          "org-unit-adds-user-outside-by-payload",
          "superuser-org-unit-adds-user-outside" -> {
        OrganisationUnit stored = change.endsWith("-inside") ? badjia : kenema;
        User target = existingUser("target", Set.of(stored), Set.of(), Set.of());
        if (change.startsWith("superuser")) {
          switchToNewUser("superuser", "ALL");
        } else {
          switchToManager(Set.of(bo), Set.of(), Set.of(), "F_ORGANISATIONUNIT_ADD");
        }
        Function<String, HttpResponse> call =
            change.endsWith("by-payload")
                ? url ->
                    POST(
                        "/organisationUnits/" + bo.getUid() + "/users",
                        "{'additions':[{'id':'" + target.getUid() + "'}]}")
                : url -> POST("/organisationUnits/" + bo.getUid() + "/users/" + target.getUid());
        yield new CollectionChange(target, call, List.of(stored, bo), List.of(), List.of());
      }
      case "org-unit-adds-user-with-view-outside" -> {
        User target = existingUser("target", Set.of(badjia), Set.of(kenema), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of(), "F_ORGANISATIONUNIT_ADD");
        yield new CollectionChange(
            target,
            url -> POST("/organisationUnits/" + bo.getUid() + "/users/" + target.getUid()),
            List.of(badjia, bo),
            List.of(kenema),
            List.of());
      }
      case "org-unit-removes-user-outside-unit" -> {
        User target = existingUser("target", Set.of(badjia, kenema), Set.of(), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of(), "F_ORGANISATIONUNIT_ADD");
        yield new CollectionChange(
            target,
            url -> DELETE("/organisationUnits/" + kenema.getUid() + "/users/" + target.getUid()),
            List.of(badjia),
            List.of(),
            List.of());
      }
      case "org-unit-removes-last-capture-of-user",
          "org-unit-removes-last-capture-of-user-by-payload",
          "org-unit-replaces-users-removing-last-capture" -> {
        User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
        switchToManager(Set.of(bo), Set.of(), Set.of(), "F_ORGANISATIONUNIT_ADD");
        String users = "/organisationUnits/" + badjia.getUid() + "/users";
        Function<String, HttpResponse> call =
            switch (change) {
              case "org-unit-removes-last-capture-of-user" ->
                  url -> DELETE(users + "/" + target.getUid());
              case "org-unit-removes-last-capture-of-user-by-payload" ->
                  url ->
                      DELETE(users, "{'identifiableObjects':[{'id':'" + target.getUid() + "'}]}");
              default -> url -> PUT(users, "{'identifiableObjects':[]}");
            };
        yield new CollectionChange(target, call, List.of(), List.of(), List.of());
      }
      case "org-unit-adds-user-with-view-outside-manager-capture-without-level" -> {
        User target = existingUser("target", Set.of(badjia), Set.of(country), Set.of());
        switchToManager(Set.of(bo), Set.of(country), Set.of(), 2, "F_ORGANISATIONUNIT_ADD");
        yield new CollectionChange(
            target,
            url -> POST("/organisationUnits/" + bo.getUid() + "/users/" + target.getUid()),
            List.of(badjia, bo),
            List.of(country),
            List.of());
      }
      default -> throw new IllegalArgumentException(change);
    };
  }

  /**
   * A change of the users of an organisation unit is refused as a whole when the update of one of
   * the users it changes would be refused: no user is changed.
   */
  @Test
  void orgUnitUsersChangeRefusedForOneUserChangesNoUser() {
    User inside = existingUser("inside", Set.of(badjia), Set.of(), Set.of());
    User outside = existingUser("outside", Set.of(kenema), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of(), "F_ORGANISATIONUNIT_ADD");

    HttpResponse response =
        POST(
            "/organisationUnits/" + bo.getUid() + "/users",
            "{'additions':[{'id':'%s'},{'id':'%s'}]}".formatted(inside.getUid(), outside.getUid()));

    assertEquals(ErrorCode.E7617, response.error(HttpStatus.FORBIDDEN).getErrorCode());
    switchToAdminUser();
    assertFalse(userService.getUser(inside.getUid()).getOrganisationUnits().contains(bo));
    assertFalse(userService.getUser(outside.getUid()).getOrganisationUnits().contains(bo));
  }

  // -------------------------------------------------------------------------
  // Helpers
  // -------------------------------------------------------------------------

  /** Creates a user as the superuser, so the rules under test do not apply. */
  private User existingUser(
      String username,
      Set<OrganisationUnit> capture,
      Set<OrganisationUnit> dataView,
      Set<OrganisationUnit> search) {
    return existingUser(username, capture, dataView, search, null);
  }

  private User existingUser(
      String username,
      Set<OrganisationUnit> capture,
      Set<OrganisationUnit> dataView,
      Set<OrganisationUnit> search,
      Integer maxLevel) {
    User user = createUserWithAuth(username);
    user.getOrganisationUnits().addAll(capture);
    user.getDataViewOrganisationUnits().addAll(dataView);
    user.getTeiSearchOrganisationUnits().addAll(search);
    user.setDataViewMaxOrganisationUnitLevel(maxLevel);
    userService.updateUser(user);
    return user;
  }

  /**
   * Applies the given edit as the current user to the user "target" with the given capture unit.
   */
  private HttpResponse update(String edit, User target, OrganisationUnit capture) {
    return update(edit, target, userJson("target", List.of(capture), List.of(), List.of()));
  }

  /** Applies the given edit as the current user to the user "target"; PUTs send the given JSON. */
  private HttpResponse update(String edit, User target, String json) {
    String url = "/users/" + target.getUid();
    return switch (edit) {
      case "put-unchanged" -> PUT(url, json.replace("'password':'" + PASSWORD + "',", ""));
      case "put-password" -> PUT(url, json.replace(PASSWORD, PASSWORD + "x"));
      case "patch-password" ->
          PATCH(url, "[{'op':'add','path':'/password','value':'" + PASSWORD + "x'}]");
      case "patch-rename" -> PATCH(url, "[{'op':'replace','path':'/firstName','value':'Renamed'}]");
      case "patch-disable" -> PATCH(url, "[{'op':'replace','path':'/disabled','value':true}]");
      default -> throw new IllegalArgumentException(edit);
    };
  }

  /** A stored user with an email and a 2FA secret, so every account endpoint can act on it. */
  private User accountTarget(Set<OrganisationUnit> capture) {
    return accountTarget(capture, Set.of(), Set.of());
  }

  private User accountTarget(
      Set<OrganisationUnit> capture, Set<OrganisationUnit> dataView, Set<OrganisationUnit> search) {
    return accountTarget(existingUser("target", capture, dataView, search));
  }

  private User accountTarget(User user) {
    user.setEmail("target@example.org");
    user.setSecret("JBSWY3DPEHPK3PXP");
    userService.updateUser(user);
    return user;
  }

  /**
   * A stored user for the manager with capture bo: without capture units and view and search
   * inside, or without any organisation unit.
   */
  private User viewTarget(String target) {
    return switch (target) {
      case "view-inside" -> existingUser("target", Set.of(), Set.of(badjia), Set.of(bo));
      case "none" -> existingUser("target", Set.of(), Set.of(), Set.of());
      default -> throw new IllegalArgumentException(target);
    };
  }

  /** The stored user with the given level for the given change of the view through capture. */
  private User levelTarget(String change, Integer level) {
    return switch (change) {
      case "adds-capture" -> existingUser("target", Set.of(badjia), Set.of(), Set.of(), level);
      case "gets-capture" -> existingUser("target", Set.of(), Set.of(), Set.of(), level);
      case "empties-view" ->
          existingUser("target", Set.of(badjia), Set.of(badjia), Set.of(), level);
      default -> throw new IllegalArgumentException(change);
    };
  }

  /**
   * Changes the view of the user through its capture units: gives it the capture units badjia and
   * bo, or empties its data view.
   */
  private HttpResponse changeViewThroughCapture(String change, User target) {
    String url = "/users/" + target.getUid();
    return "empties-view".equals(change)
        ? PATCH(url, "[{'op':'replace','path':'/dataViewOrganisationUnits','value':[]}]")
        : PATCH(
            url,
            "[{'op':'add','path':'/organisationUnits','value':[{'id':'%s'},{'id':'%s'}]}]"
                .formatted(badjia.getUid(), bo.getUid()));
  }

  /** A stored user with capture badjia and the given unit in the given scope. */
  private User existingUserWithUnitInScope(String scope, OrganisationUnit unit) {
    return switch (scope) {
      case "organisationUnits" -> existingUser("target", Set.of(badjia, unit), Set.of(), Set.of());
      case "dataViewOrganisationUnits" ->
          existingUser("target", Set.of(badjia), Set.of(unit), Set.of());
      default -> existingUser("target", Set.of(badjia), Set.of(), Set.of(unit));
    };
  }

  /** The update payload of user "target" with capture badjia and the given units in the scope. */
  private String userJsonWithUnitsInScope(String scope, OrganisationUnit... units) {
    List<OrganisationUnit> unitList = List.of(units);
    return switch (scope) {
      case "organisationUnits" ->
          userJson(
              "target",
              Stream.concat(Stream.of(badjia), unitList.stream()).toList(),
              List.of(),
              List.of());
      case "dataViewOrganisationUnits" -> userJson("target", List.of(badjia), unitList, List.of());
      default -> userJson("target", List.of(badjia), List.of(), unitList);
    };
  }

  private User switchToManager(
      Set<OrganisationUnit> capture,
      Set<OrganisationUnit> dataView,
      Set<OrganisationUnit> search,
      String... extraAuthorities) {
    return switchToManager(capture, dataView, search, null, extraAuthorities);
  }

  private User switchToManager(
      Set<OrganisationUnit> capture,
      Set<OrganisationUnit> dataView,
      Set<OrganisationUnit> search,
      Integer maxLevel,
      String... extraAuthorities) {
    String[] authorities = new String[extraAuthorities.length + 1];
    authorities[0] = "F_USER_ADD";
    System.arraycopy(extraAuthorities, 0, authorities, 1, extraAuthorities.length);
    User manager = createUserWithAuth("usermanager", authorities);
    manager.getOrganisationUnits().addAll(capture);
    manager.getDataViewOrganisationUnits().addAll(dataView);
    manager.getTeiSearchOrganisationUnits().addAll(search);
    manager.setDataViewMaxOrganisationUnitLevel(maxLevel);
    userService.updateUser(manager);
    // A delete reloads the current user with SQL, which only sees flushed organisation units.
    dbmsManager.flushSession();
    switchContextToUser(manager);
    return manager;
  }

  private static String withLevel(String userJson, Integer level) {
    return level == null
        ? userJson
        : userJson.replace(
            "'userRoles'", "'dataViewMaxOrganisationUnitLevel':" + level + ",'userRoles'");
  }

  private String userJson(
      String username,
      List<OrganisationUnit> capture,
      List<OrganisationUnit> dataView,
      List<OrganisationUnit> search) {
    return ("{'username':'%s','password':'%s','firstName':'F','surname':'S',"
            + "'organisationUnits':[%s],'dataViewOrganisationUnits':[%s],"
            + "'teiSearchOrganisationUnits':[%s],'userRoles':[{'id':'%s'}]}")
        .formatted(
            username, PASSWORD, refs(capture), refs(dataView), refs(search), plainRole.getUid());
  }

  /** A user with capture badjia and the given unit in the given scope. */
  private String scopeJson(String username, String scope, OrganisationUnit unit) {
    List<OrganisationUnit> unitList = List.of(unit);
    return "dataViewOrganisationUnits".equals(scope)
        ? userJson(username, List.of(badjia), unitList, List.of())
        : userJson(username, List.of(badjia), List.of(), unitList);
  }

  private String inviteJson(String username, List<OrganisationUnit> capture) {
    return ("{'username':'%s','email':'%s@example.org','firstName':'F','surname':'S',"
            + "'organisationUnits':[%s],'userRoles':[{'id':'%s'}]}")
        .formatted(username, username, refs(capture), plainRole.getUid());
  }

  private static String refs(List<OrganisationUnit> units) {
    return String.join(",", units.stream().map(ou -> "{'id':'" + ou.getUid() + "'}").toList());
  }

  private static String replica() {
    return "{'username':'clone','password':'" + PASSWORD + "'}";
  }

  /**
   * Asserts the status and returns the error reports of the given code anywhere in the response, as
   * {@code errorProperty:firstArg}.
   */
  private static List<String> errors(HttpResponse response, HttpStatus status, ErrorCode code) {
    assertEquals(status, response.status(), () -> response.contentUnchecked().toString());
    return errorReports(response, code)
        .map(
            report ->
                report.getErrorProperty() + ":" + report.getArray("args").getString(0).string())
        .toList();
  }

  /** Asserts the status and returns the distinct error codes of the error reports. */
  private static Set<ErrorCode> errorCodes(HttpResponse response, HttpStatus status) {
    assertEquals(status, response.status(), () -> response.contentUnchecked().toString());
    return response
        .contentUnchecked()
        .query(AT.find(JsonNodeType.OBJECT, obj -> obj.has("args") && obj.has("errorCode")))
        .map(obj -> obj.as(JsonErrorReport.class).getErrorCode())
        .collect(Collectors.toSet());
  }

  private static JsonErrorReport errorReport(HttpResponse response, ErrorCode code) {
    return errorReports(response, code).findFirst().orElseThrow();
  }

  private static Stream<JsonErrorReport> errorReports(HttpResponse response, ErrorCode code) {
    return response
        .contentUnchecked()
        .query(
            AT.find(
                JsonNodeType.OBJECT,
                obj -> obj.has("args") && obj.as(JsonErrorReport.class).getErrorCode() == code))
        .map(obj -> obj.as(JsonErrorReport.class));
  }
}
