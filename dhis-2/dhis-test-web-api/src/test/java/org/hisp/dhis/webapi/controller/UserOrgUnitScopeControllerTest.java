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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Set;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpClientAdapter.HttpResponse;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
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

  private static final ObjectMapper JSON = new ObjectMapper();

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

  /** Inside the manager's capture is not enough when the manager has an explicit scope. */
  @Test
  void viewAndSearchOutsideExplicitManagerScopesAreRejected() {
    switchToManager(Set.of(country), Set.of(bo), Set.of(bo), null);

    HttpResponse response =
        POST("/users", userJson("ywide", List.of(kenema), List.of(kenema), List.of(kenema)));

    assertEquals(
        List.of(
            "dataViewOrganisationUnits:" + kenema.getUid(),
            "teiSearchOrganisationUnits:" + kenema.getUid()),
        errors(response, HttpStatus.CONFLICT, ErrorCode.E7617));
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

  /** Decision 5: the full sets are checked, also when the update leaves them unchanged. */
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

  @ParameterizedTest
  @CsvSource(
      nullValues = "none",
      value = {
        "none, none, CREATED",
        "none, 4, CREATED",
        "3, none, CONFLICT",
        "3, 4, CONFLICT",
        "3, 3, CREATED",
        "3, 2, CREATED"
      })
  void dataViewMaxLevelMayNotBeLooserThanManagers(
      Integer managerLevel, Integer userLevel, HttpStatus expected) {
    switchToManager(Set.of(bo), Set.of(), Set.of(), managerLevel);

    String json = userJson("ylevel", List.of(badjia), List.of(), List.of());
    if (userLevel != null) {
      json =
          json.replace(
              "'userRoles'", "'dataViewMaxOrganisationUnitLevel':" + userLevel + ",'userRoles'");
    }
    HttpResponse response = POST("/users", json);

    assertEquals(expected, response.status(), () -> response.contentUnchecked().toString());
    if (expected == HttpStatus.CONFLICT) {
      assertEquals(
          List.of("dataViewMaxOrganisationUnitLevel:dataViewMaxOrganisationUnitLevel"),
          errors(response, HttpStatus.CONFLICT, ErrorCode.E4008));
    }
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
    try {
      JsonNode root = JSON.readTree(response.contentUnchecked().toString());
      return root.findParents("errorCode").stream()
          .filter(report -> code.name().equals(report.path("errorCode").asText()))
          .filter(report -> report.has("args"))
          .map(
              report ->
                  report.path("errorProperty").asText()
                      + ":"
                      + report.path("args").path(0).asText())
          .toList();
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
