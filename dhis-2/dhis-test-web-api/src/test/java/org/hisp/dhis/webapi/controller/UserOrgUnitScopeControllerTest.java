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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests that a user manager without ALL can only give a user organisation unit scopes within its
 * own same scope, must leave the user with a data capture organisation unit, and cannot give a
 * looser data view max organisation unit level than its own [DHIS2-19071].
 *
 * <p>Hierarchy: country, with the districts bo (with chiefdom badjia) and kenema.
 *
 * @author Morten Svanæs
 */
@Transactional
class UserOrgUnitScopeControllerTest extends H2ControllerIntegrationTestBase {

  private static final String PASSWORD = "Vh7!qzLm3xTe";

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
    switchToManager(Set.of(bo), Set.of(country), Set.of(country), null);

    assertStatus(
        HttpStatus.CREATED,
        POST("/users", userJson("yticket", List.of(badjia), List.of(country), List.of(country))));
  }

  @Test
  void updateWithViewAndSearchInsideManagerScopesButOutsideItsCaptureIsAccepted() {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(country), null);

    assertStatus(
        HttpStatus.OK,
        PUT(
            "/users/" + target.getUid(),
            userJson("target", List.of(badjia), List.of(country), List.of(country))));
  }

  @Test
  void patchAddingViewInsideManagerViewButOutsideItsCaptureIsAccepted() {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(country), Set.of(country), null);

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
    switchToManager(Set.of(country), Set.of(bo), Set.of(bo), null);

    HttpResponse response =
        POST("/users", userJson("ywide", List.of(kenema), List.of(kenema), List.of(kenema)));

    assertEquals(
        List.of("dataViewOrganisationUnits:" + kenema.getUid()),
        errors(response, HttpStatus.CONFLICT, ErrorCode.E7617));
  }

  /** The search scope of the manager is its data capture plus its search units. */
  @Test
  void searchInsideManagerCaptureButOutsideItsExplicitSearchIsAccepted() {
    switchToManager(Set.of(country), Set.of(), Set.of(bo), null);

    assertStatus(
        HttpStatus.CREATED,
        POST("/users", userJson("ysearch", List.of(bo), List.of(), List.of(kenema))));
  }

  @Test
  void searchOutsideManagerCaptureAndSearchIsRejected() {
    switchToManager(Set.of(bo), Set.of(), Set.of(kenema), null);

    assertEquals(
        List.of("teiSearchOrganisationUnits:" + country.getUid()),
        errors(
            POST("/users", userJson("ysearch", List.of(badjia), List.of(), List.of(country))),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  @Test
  void userWithoutSearchUnitsUnderManagerWithNarrowerSearchIsAccepted() {
    switchToManager(Set.of(country), Set.of(), Set.of(bo), null);

    assertStatus(
        HttpStatus.CREATED,
        POST("/users", userJson("ynosearch", List.of(kenema), List.of(), List.of())));
  }

  /** A manager without data view or search units is bounded by its capture in those scopes. */
  @ParameterizedTest
  @ValueSource(strings = {"dataViewOrganisationUnits", "teiSearchOrganisationUnits"})
  void managerWithoutScopeFallsBackToItsCapture(String scope) {
    switchToManager(Set.of(bo), Set.of(), Set.of(), null);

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
    switchToManager(Set.of(country), Set.of(bo), Set.of(), null);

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

  /** The full sets are checked, also when the update leaves them unchanged. */
  @Test
  void renameOfUserHoldingUnitOutsideManagerScopeIsRejected() {
    User target = existingUser("target", Set.of(badjia), Set.of(country), Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of(), null);

    assertEquals(
        List.of("dataViewOrganisationUnits:" + country.getUid()),
        errors(
            PATCH(
                "/users/" + target.getUid(),
                "[{'op':'replace','path':'/firstName','value':'Renamed'}]"),
            HttpStatus.CONFLICT,
            ErrorCode.E7617));
  }

  // -------------------------------------------------------------------------
  // Data capture organisation unit is required
  // -------------------------------------------------------------------------

  @Test
  void createWithoutCaptureUnitIsRejected() {
    switchToManager(Set.of(bo), Set.of(), Set.of(), null);

    assertEquals(
        List.of("organisationUnits:organisationUnits"),
        errors(
            POST("/users", userJson("ynone", List.of(), List.of(), List.of())),
            HttpStatus.CONFLICT,
            ErrorCode.E4000));
  }

  @Test
  void metadataImportOfUserWithoutCaptureUnitIsRejected() {
    switchToManager(Set.of(bo), Set.of(), Set.of(), null);

    HttpResponse response =
        POST("/metadata", "{'users':[" + userJson("ynone", List.of(), List.of(), List.of()) + "]}");

    assertEquals(
        List.of("organisationUnits:organisationUnits"),
        errors(response, HttpStatus.CONFLICT, ErrorCode.E4000));
  }

  /** An existing user without capture unit: every save by a manager must add one. */
  @ParameterizedTest
  @ValueSource(strings = {"rename", "password", "role"})
  void editOfExistingUserWithoutCaptureUnitIsRejected(String edit) {
    User target = existingUser("target", Set.of(), Set.of(), Set.of());
    switchToManager(Set.of(country), Set.of(), Set.of(), null);

    String patch =
        switch (edit) {
          case "rename" -> "[{'op':'replace','path':'/firstName','value':'Renamed'}]";
          case "password" -> "[{'op':'add','path':'/password','value':'" + PASSWORD + "x'}]";
          default ->
              "[{'op':'add','path':'/userRoles','value':[{'id':'%s'}]}]"
                  .formatted(plainRole.getUid());
        };

    assertEquals(
        List.of("organisationUnits:organisationUnits"),
        errors(PATCH("/users/" + target.getUid(), patch), HttpStatus.CONFLICT, ErrorCode.E4000));
  }

  @Test
  void editOfExistingUserWithoutCaptureUnitIsAcceptedWhenOneIsAdded() {
    User target = existingUser("target", Set.of(), Set.of(), Set.of());
    switchToManager(Set.of(country), Set.of(), Set.of(), null);

    assertStatus(
        HttpStatus.OK,
        PUT("/users/" + target.getUid(), userJson("target", List.of(bo), List.of(), List.of())));
  }

  @Test
  void removingLastCaptureUnitIsRejected() {
    User target = existingUser("target", Set.of(bo), Set.of(), Set.of());
    switchToManager(Set.of(country), Set.of(), Set.of(), null);

    assertEquals(
        List.of("organisationUnits:organisationUnits"),
        errors(
            PATCH(
                "/users/" + target.getUid(),
                "[{'op':'replace','path':'/organisationUnits','value':[]}]"),
            HttpStatus.CONFLICT,
            ErrorCode.E4000));
  }

  /** Saves that do not go through the user import are not affected. */
  @Test
  void userWithoutCaptureUnitCanStillEditOwnProfile() {
    User target = existingUser("target", Set.of(), Set.of(), Set.of());
    switchContextToUser(target);

    assertStatus(HttpStatus.OK, PUT("/me", "{'firstName':'Renamed'}"));
  }

  @Test
  void superuserMayCreateUserWithoutCaptureUnitOrLevel() {
    assertStatus(
        HttpStatus.CREATED, POST("/users", userJson("ynone", List.of(), List.of(), List.of())));
  }

  // -------------------------------------------------------------------------
  // Data view max organisation unit level
  // -------------------------------------------------------------------------

  /** On create the level may not be looser (none or deeper) than the manager's. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "none, none, CREATED",
        "none, 4, CREATED",
        "3, none, CONFLICT",
        "3, 4, CONFLICT",
        "3, 3, CREATED",
        "3, 2, CREATED",
        "3, 0, CREATED",
        "3, -1, CREATED",
        "0, none, CONFLICT",
        "0, 1, CONFLICT",
        "0, 0, CREATED",
        "0, -1, CREATED"
      })
  void dataViewMaxLevelMayNotBeLooserThanManagers(
      Integer managerLevel, Integer userLevel, HttpStatus expected) {
    switchToManager(Set.of(bo), Set.of(), Set.of(), managerLevel);

    HttpResponse response =
        POST(
            "/users",
            withLevel(userJson("ylevel", List.of(badjia), List.of(), List.of()), userLevel));

    assertEquals(expected, response.status(), () -> response.contentUnchecked().toString());
    if (expected == HttpStatus.CONFLICT) {
      assertEquals(
          List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
          errors(response, HttpStatus.CONFLICT, ErrorCode.E4008));
    }
  }

  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "3, none, '[1 to 3], but number given was null'",
        "3, 4, '[1 to 3], but number given was 4'",
        "0, none, '[0 to 0], but number given was null'",
        "0, 1, '[0 to 0], but number given was 1'"
      })
  void dataViewMaxLevelErrorStatesTheAllowedRange(
      Integer managerLevel, Integer userLevel, String expected) {
    switchToManager(Set.of(bo), Set.of(), Set.of(), managerLevel);

    HttpResponse response =
        POST(
            "/users",
            withLevel(userJson("ylevel", List.of(badjia), List.of(), List.of()), userLevel));

    String message = errorReport(response, ErrorCode.E4008).getMessage();
    assertTrue(message.endsWith(expected), message);
  }

  /** An update that keeps the persisted level is not checked against the manager's level. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "none, put-rename",
        "none, patch-rename",
        "none, patch-role",
        "5, put-rename",
        "5, patch-rename"
      })
  void updateKeepingThePersistedLevelIsAccepted(Integer persistedLevel, String edit) {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    target.setDataViewMaxOrganisationUnitLevel(persistedLevel);
    userService.updateUser(target);
    switchToManager(Set.of(bo), Set.of(), Set.of(), 3);

    String url = "/users/" + target.getUid();
    HttpResponse response =
        switch (edit) {
          case "put-rename" ->
              PUT(
                  url,
                  withLevel(
                      userJson("target", List.of(badjia), List.of(), List.of())
                          .replace("'firstName':'F'", "'firstName':'Renamed'"),
                      persistedLevel));
          case "patch-rename" -> PATCH(url, "[{'op':'replace','path':'/firstName','value':'R'}]");
          default ->
              PATCH(
                  url,
                  "[{'op':'add','path':'/userRoles','value':[{'id':'%s'}]}]"
                      .formatted(plainRole.getUid()));
        };

    assertStatus(HttpStatus.OK, response);
  }

  /** An update that changes the level is checked: a PUT without the level clears it. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "none, 4, CONFLICT",
        "none, 3, OK",
        "2, none, CONFLICT",
        "2, 4, CONFLICT",
        "2, 1, OK",
        "5, 4, CONFLICT"
      })
  void updateChangingTheLevelIsChecked(
      Integer persistedLevel, Integer newLevel, HttpStatus expected) {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    target.setDataViewMaxOrganisationUnitLevel(persistedLevel);
    userService.updateUser(target);
    switchToManager(Set.of(bo), Set.of(), Set.of(), 3);

    HttpResponse response =
        PUT(
            "/users/" + target.getUid(),
            withLevel(userJson("target", List.of(badjia), List.of(), List.of()), newLevel));

    assertEquals(expected, response.status(), () -> response.contentUnchecked().toString());
    if (expected == HttpStatus.CONFLICT) {
      assertEquals(
          List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
          errors(response, HttpStatus.CONFLICT, ErrorCode.E4008));
    }
  }

  @Test
  void patchChangingTheLevelIsChecked() {
    User target = existingUser("target", Set.of(badjia), Set.of(), Set.of());
    switchToManager(Set.of(bo), Set.of(), Set.of(), 3);
    String url = "/users/" + target.getUid();

    assertEquals(
        List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
        errors(
            PATCH(url, "[{'op':'add','path':'/dataViewMaxOrganisationUnitLevel','value':4}]"),
            HttpStatus.CONFLICT,
            ErrorCode.E4008));
    assertStatus(
        HttpStatus.OK,
        PATCH(url, "[{'op':'add','path':'/dataViewMaxOrganisationUnitLevel','value':2}]"));
  }

  // -------------------------------------------------------------------------
  // Delete
  // -------------------------------------------------------------------------

  /** The save rules for data capture unit and level do not apply when a user is deleted. */
  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {"no-capture, none", "no-level, 3", "deeper-level, 3"})
  void deleteOfUserNotFollowingTheSaveRulesIsAccepted(String target, Integer managerLevel) {
    User user =
        switch (target) {
          case "no-capture" -> existingUser("target", Set.of(), Set.of(), Set.of());
          case "no-level" -> existingUser("target", Set.of(badjia), Set.of(), Set.of());
          default -> existingUserWithLevel("target", Set.of(badjia), 5);
        };
    switchToManager(Set.of(bo), Set.of(), Set.of(), managerLevel, "F_USER_DELETE");

    assertStatus(HttpStatus.OK, DELETE("/users/" + user.getUid()));
    switchToAdminUser();
    assertNull(userService.getUser(user.getUid()));
  }

  @Test
  void metadataImportDeleteOfUserByIdIsAccepted() {
    User user = existingUserWithLevel("target", Set.of(badjia), 5);
    switchToManager(Set.of(bo), Set.of(), Set.of(), 3, "F_USER_DELETE");

    assertStatus(
        HttpStatus.OK,
        POST(
            "/metadata?importStrategy=DELETE", "{'users':[{'id':'%s'}]}".formatted(user.getUid())));
    switchToAdminUser();
    assertNull(userService.getUser(user.getUid()));
  }

  /**
   * A delete checks every organisation unit of the user against the data capture scope of the
   * manager, as before the per-scope rules.
   */
  @ParameterizedTest
  @ValueSource(strings = {"capture-outside", "view-outside-capture", "search-outside-capture"})
  void deleteOfUserWithUnitOutsideManagerCaptureIsRejected(String target) {
    User user =
        switch (target) {
          case "capture-outside" -> existingUser("target", Set.of(kenema), Set.of(), Set.of());
          case "view-outside-capture" ->
              existingUser("target", Set.of(badjia), Set.of(country), Set.of());
          default -> existingUser("target", Set.of(badjia), Set.of(), Set.of(country));
        };
    switchToManager(Set.of(bo), Set.of(country), Set.of(country), null, "F_USER_DELETE");

    HttpResponse response = DELETE("/users/" + user.getUid());

    assertEquals(
        HttpStatus.CONFLICT, response.status(), () -> response.contentUnchecked().toString());
    assertNotNull(errorReport(response, ErrorCode.E7617));
    switchToAdminUser();
    assertNotNull(userService.getUser(user.getUid()));
  }

  // -------------------------------------------------------------------------
  // Invite
  // -------------------------------------------------------------------------

  @Test
  void inviteFollowingTheRulesIsAccepted() {
    switchToManager(Set.of(bo), Set.of(), Set.of(), null);

    assertStatus(
        HttpStatus.CREATED, POST("/users/invite", inviteJson("yinvited", List.of(badjia))));
  }

  @Test
  void inviteWithCaptureOutsideManagerCaptureIsRejected() {
    switchToManager(Set.of(bo), Set.of(), Set.of(), null);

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
    switchToManager(Set.of(bo), Set.of(), Set.of(), null);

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
    switchToManager(Set.of(bo), Set.of(), Set.of(), null);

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
    switchToManager(Set.of(bo), Set.of(country), Set.of(), null, "F_REPLICATE_USER");

    assertStatus(HttpStatus.CREATED, POST("/users/" + source.getUid() + "/replica", replica()));
  }

  @ParameterizedTest
  @CsvSource({
    "view-outside, E7617",
    "capture-outside-view, E7617",
    "no-capture, E4000",
    "no-level, E4008"
  })
  void replicaOfSourceBreakingTheRulesIsRejected(String source, ErrorCode expected) {
    User src =
        switch (source) {
          case "view-outside" -> existingUser("source", Set.of(bo), Set.of(kenema), Set.of());
          case "capture-outside-view" -> existingUser("source", Set.of(kenema), Set.of(), Set.of());
          case "no-capture" -> existingUser("source", Set.of(), Set.of(), Set.of());
          default -> existingUser("source", Set.of(bo), Set.of(), Set.of());
        };
    Integer managerLevel = "no-level".equals(source) ? 3 : null;
    switchToManager(Set.of(country), Set.of(bo), Set.of(), managerLevel, "F_REPLICATE_USER");

    HttpResponse response = POST("/users/" + src.getUid() + "/replica", replica());

    assertEquals(HttpStatus.FORBIDDEN, response.status());
    assertEquals(expected, response.error(HttpStatus.FORBIDDEN).getErrorCode());
    switchToAdminUser();
    assertNull(userService.getUserByUsername("clone"), "no replica must be created");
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
    User user = createUserWithAuth(username);
    user.getOrganisationUnits().addAll(capture);
    user.getDataViewOrganisationUnits().addAll(dataView);
    user.getTeiSearchOrganisationUnits().addAll(search);
    userService.updateUser(user);
    return user;
  }

  private User existingUserWithLevel(
      String username, Set<OrganisationUnit> capture, Integer level) {
    User user = existingUser(username, capture, Set.of(), Set.of());
    user.setDataViewMaxOrganisationUnitLevel(level);
    userService.updateUser(user);
    return user;
  }

  private void switchToManager(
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
    switchContextToUser(manager);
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

  private static String withLevel(String userJson, Integer level) {
    return level == null
        ? userJson
        : userJson.replace(
            "'userRoles'", "'dataViewMaxOrganisationUnitLevel':" + level + ",'userRoles'");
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
