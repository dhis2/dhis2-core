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
package org.hisp.dhis.webapi.controller;

import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.hisp.dhis.test.utils.Assertions.assertContainsOnly;
import static org.hisp.dhis.user.CurrentUserUtil.getCurrentUserDetails;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import javax.sql.DataSource;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.merge.MergeLock;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonOrganisationUnit;
import org.hisp.dhis.test.webapi.json.domain.JsonWebMessage;
import org.hisp.dhis.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests the {@link org.hisp.dhis.organisationunit.OrganisationUnit} using (mocked) REST requests.
 *
 * @author Jan Bernitt
 */
@Transactional
class OrganisationUnitControllerTest extends PostgresControllerIntegrationTestBase {
  @Autowired private DataSource dataSource;

  private String ou0, ou1, ou21, ou22;

  @BeforeEach
  void setUp() {
    ou0 = addOrganisationUnit("L0");
    ou1 = addOrganisationUnit("L1", ou0);
    ou21 = addOrganisationUnit("L21", ou1);
    ou22 = addOrganisationUnit("L22", ou1);
    addOrganisationUnit("L31", ou21);
    addOrganisationUnit("L32", ou22);

    // what should not be matched but exists
    String ou1x = addOrganisationUnit("L1x", ou0);
    String ou2x = addOrganisationUnit("L2x", ou1x);
    addOrganisationUnit("L3x", ou2x);
  }

  @Test
  void testGetChildren() {
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/children", ou0).content(), "L0", "L1", "L1x");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/children", ou1).content(), "L1", "L21", "L22");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/children", ou21).content(), "L21", "L31");
  }

  @Test
  void testGetOrgUnitWithIeqFilter() {
    JsonWebMessage jsonWebMessage =
        GET("/organisationUnits?filter=name:ieq:l0").content().as(JsonWebMessage.class);
    JsonList<JsonOrganisationUnit> organisationUnits =
        jsonWebMessage.getList("organisationUnits", JsonOrganisationUnit.class);
    assertFalse(organisationUnits.isEmpty());
    assertEquals("L0", organisationUnits.get(0).getDisplayName());
  }

  @Test
  void getOrgUnitNameableFieldsTest() {
    JsonWebMessage jsonWebMessage =
        GET("/organisationUnits/" + ou0 + "?fields=:nameable").content().as(JsonWebMessage.class);
    JsonOrganisationUnit organisationUnit = jsonWebMessage.as(JsonOrganisationUnit.class);
    assertEquals("L0", organisationUnit.getName());
    assertEquals("L0", organisationUnit.getString("shortName").string());
    assertEquals("Org desc", organisationUnit.getString("description").string());
    assertEquals("CL0", organisationUnit.getString("code").string());
    assertNotNull(organisationUnit.getCreated());
    assertNotNull(organisationUnit.getLastUpdated());
    assertNotNull(organisationUnit.getId());
  }

  @Test
  void testGetIncludeChildren() {
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}?includeChildren=true", ou0).content(), "L0", "L1", "L1x");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}?includeChildren=true", ou1).content(), "L1", "L21", "L22");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}?includeChildren=true", ou21).content(), "L21", "L31");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}?includeChildren=true&filter=displayName:ilike:L2", ou1)
            .content(),
        "L21",
        "L22");
  }

  @Test
  void testGetChildrenWithLevel() {
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/children?level=1", ou1).content(), "L21", "L22");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/children?level=2", ou1).content(), "L31", "L32");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/children?level=2&filter=displayName:ilike:31", ou1).content(),
        "L31");
  }

  @Test
  void testGetObjectWithLevel() {
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}?level=1", ou1).content(), "L21", "L22");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}?level=2", ou1).content(), "L31", "L32");
  }

  @Test
  void testGetDescendants() {
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/descendants", ou1).content(),
        "L1",
        "L21",
        "L22",
        "L31",
        "L32");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/descendants", ou21).content(), "L21", "L31");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/descendants?filter=displayName:ilike:L2", ou1).content(),
        "L21",
        "L22");
  }

  @Test
  void testGetIncludeDescendants() {
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}?includeDescendants=true", ou1).content(),
        "L1",
        "L21",
        "L22",
        "L31",
        "L32");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}?includeDescendants=true", ou21).content(), "L21", "L31");
  }

  @Test
  void testGetAncestors() {
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/ancestors", ou22).content(), "L22", "L1", "L0");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/ancestors?filter=displayName:ilike:22", ou22).content(),
        "L22");
  }

  @Test
  void testGetIncludeAncestors() {
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}?includeAncestors=true", ou22).content(), "L22", "L1", "L0");
  }

  @Test
  void testGetParents() {
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/parents", ou21).content(), "L1", "L0");
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/parents?filter=displayName:ilike:L0", ou21).content(), "L0");
  }

  @Test
  void testGetParents_Root() {
    assertListOfOrganisationUnits(GET("/organisationUnits/{id}/parents", ou0).content());
  }

  @Test
  void testGetQuery() {
    assertListOfOrganisationUnits(GET("/organisationUnits?query=L21").content(), "L21");
    assertListOfOrganisationUnits(
        GET("/organisationUnits?query=L21&filter=displayName:ilike:L2").content(), "L21");
  }

  @Test
  void testGetLevel() {
    assertListOfOrganisationUnits(GET("/organisationUnits?level=3").content(), "L21", "L22", "L2x");
  }

  @Test
  void testGetLevelAndQuery() {
    // just to show what the result without level filter looks like
    assertListOfOrganisationUnits(GET("/organisationUnits?query=x").content(), "L1x", "L2x", "L3x");
    // now the filter of level and query combined only L2x matches x and level 3
    assertListOfOrganisationUnits(GET("/organisationUnits?level=3&query=x").content(), "L2x");
  }

  @Test
  void testGetMaxLevel() {
    assertListOfOrganisationUnits(
        GET("/organisationUnits?maxLevel=2").content(), "L0", "L1", "L1x");
  }

  @Test
  void testGetAllOrganisationUnitsByLevel() {
    JsonObject response =
        GET("/organisationUnits?levelSorted=true&fields=id,displayName,level").content();
    assertContainsOnly(
        List.of("L0", "L1x", "L1", "L2x", "L22", "L21", "L3x", "L31", "L32"),
        toOrganisationUnitNames(response));
    assertTrue(isNonDecreasing(toOrganisationUnitLevels(response)));
  }

  @Test
  void testGetUserRoleUsersAreTransformed() {
    User user = makeUser("Y");
    user.setEmail("y@y.org");

    OrganisationUnit organisationUnit = manager.get(OrganisationUnit.class, ou0);
    user.addOrganisationUnit(organisationUnit);
    userService.addUser(user);

    JsonObject userInRole =
        GET("/organisationUnits/{id}?fields=users[*]", ou0)
            .content(HttpStatus.OK)
            .getArray("users")
            .getObject(0);

    assertFalse(userInRole.has("email"), "email should not be exposed");
    assertEquals(user.getUid(), userInRole.getString("id").string());
  }

  @Test
  void testGetWithinDataViewUserHierarchy() {
    // Create a new user with data view org units
    User user = makeUser("a");
    OrganisationUnit ou1Unit = manager.get(OrganisationUnit.class, ou1);
    user.getDataViewOrganisationUnits().add(ou1Unit);
    userService.addUser(user);

    switchToNewUser(user);

    // When withinDataViewUserHierarchy is true, should only get org units
    // at or below the data view org units (ou1)
    // Expected: L1, L21, L22, L31, L32 (ou1 and its descendants)
    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinDataViewUserHierarchy=true").content(),
        "L1",
        "L21",
        "L22",
        "L31",
        "L32");
  }

  @Test
  void testGetWithinDataViewUserHierarchyAndLevel() {
    // Create a new user with data view org units
    User user = makeUser("b");
    OrganisationUnit ou1Unit = manager.get(OrganisationUnit.class, ou1);
    user.getDataViewOrganisationUnits().add(ou1Unit);
    userService.addUser(user);

    switchToNewUser(user);

    // Combine withinDataViewUserHierarchy with level filter
    // Should only get level 3 org units within the data view hierarchy
    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinDataViewUserHierarchy=true&level=3").content(), "L21", "L22");
  }

  @Test
  void testGetWithinUserHierarchyWithDisjointRoots() {
    switchToHierarchyUser(List.of(ou21, ou22), List.of(), List.of());

    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinUserHierarchy=true").content(), "L21", "L22", "L31", "L32");
  }

  @Test
  void testGetWithinUserSearchHierarchyWithOverlappingRoots() {
    switchToHierarchyUser(List.of(), List.of(), List.of(ou1, ou21));

    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinUserSearchHierarchy=true").content(),
        "L1",
        "L21",
        "L22",
        "L31",
        "L32");
  }

  @Test
  void testGetWithinUserSearchHierarchyUsesSearchInsteadOfCaptureRoots() {
    switchToHierarchyUser(List.of(ou21), List.of(), List.of(ou22));

    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinUserSearchHierarchy=true").content(), "L22", "L32");
  }

  @Test
  void testGetWithinUserHierarchyFlagsCombineRoots() {
    switchToHierarchyUser(List.of(ou21), List.of(ou22), List.of(ou1));

    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinUserHierarchy=true&withinDataViewUserHierarchy=true")
            .content(),
        "L21",
        "L22",
        "L31",
        "L32");
    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinUserHierarchy=true&withinUserSearchHierarchy=true").content(),
        "L1",
        "L21",
        "L22",
        "L31",
        "L32");
  }

  @Test
  void testGetWithinUserSearchAndDataViewHierarchyFallBackToCaptureRoots() {
    switchToHierarchyUser(List.of(ou21), List.of(), List.of());

    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinUserSearchHierarchy=true").content(), "L21", "L31");
    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinDataViewUserHierarchy=true").content(), "L21", "L31");
  }

  @Test
  void testGetWithinEmptyUserHierarchyPreservesUnrestrictedResults() {
    switchToHierarchyUser(List.of(), List.of(), List.of());

    // These optional scope flags historically add no restriction when all effective roots are
    // empty.
    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinUserHierarchy=true&withinDataViewUserHierarchy=true"
                + "&withinUserSearchHierarchy=true")
            .content(),
        "L0",
        "L1",
        "L1x",
        "L21",
        "L22",
        "L2x",
        "L31",
        "L32",
        "L3x");
  }

  @Test
  void testGetWithinMissingUserHierarchyDoesNotBecomeUnrestricted() {
    switchToHierarchyUser(List.of(), List.of(), List.of());
    // Simulate an authenticated session retaining a root UID after its organisation unit is
    // deleted.
    getCurrentUserDetails().getUserOrgUnitIds().add("missingRoot");

    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinUserHierarchy=true&rootJunction=OR&filter=name:eq:L0")
            .content());
  }

  @Test
  void testGetWithinUserHierarchyCannotBeBypassedByRootJunction() {
    switchToHierarchyUser(List.of(ou21, ou22), List.of(), List.of());

    assertListOfOrganisationUnits(
        GET("/organisationUnits?withinUserHierarchy=true&rootJunction=OR"
                + "&filter=name:eq:L0&filter=name:eq:L31")
            .content(),
        "L31");
  }

  @ParameterizedTest
  @CsvSource({
    "withinUserHierarchy=true, L21",
    "withinDataViewUserHierarchy=true, L21",
    "withinUserSearchHierarchy=true, L21",
    "level=3, L21",
    "maxLevel=2, L0",
    "userOnly=true, L21",
    "userDataViewOnly=true, L21",
    "userDataViewFallback=true, L21"
  })
  void testGetScopeLimitationIsNotCombinedWithRootJunction(String limitation, String expected) {
    switchToHierarchyUser(List.of(ou21), List.of(ou21), List.of(ou21));

    // A search on two fields combined with OR must stay within the limitation.
    assertListOfOrganisationUnits(
        GET("/organisationUnits?"
                + limitation
                + "&rootJunction=OR&filter=shortName:eq:L0&filter=name:eq:L21")
            .content(),
        expected);
  }

  @ParameterizedTest
  @CsvSource({
    "/organisationUnits/{id}/children?, L31",
    "/organisationUnits/{id}/children?level=1&, L31",
    "/organisationUnits/{id}/descendants?, L31",
    "/organisationUnits/{id}/ancestors?, L0",
    "/organisationUnits/{id}/parents?, L0"
  })
  void testGetRelativesAreNotCombinedWithRootJunction(String relatives, String expected) {
    assertListOfOrganisationUnits(
        GET(relatives + "rootJunction=OR&filter=shortName:eq:L0&filter=name:eq:L31", ou21)
            .content(),
        expected);
  }

  @Test
  void testGetUserOnlyWithoutOrganisationUnitsAndRootJunction() {
    switchToHierarchyUser(List.of(), List.of(), List.of());

    assertListOfOrganisationUnits(
        GET("/organisationUnits?userOnly=true&rootJunction=OR&filter=shortName:eq:L0").content());
  }

  @Test
  void testGetWithinUserHierarchyAndDisplayNamePaging() {
    switchToHierarchyUser(List.of(ou21, ou22), List.of(), List.of());
    String request =
        "/organisationUnits?withinUserHierarchy=true&filter=displayName:ilike:L3"
            + "&paging=true&pageSize=1&order=displayName:asc,id:asc";

    JsonObject first = GET(request + "&page=1").content();
    JsonObject second = GET(request + "&page=2").content();
    assertEquals(List.of("L31"), toOrganisationUnitNames(first));
    assertEquals(List.of("L32"), toOrganisationUnitNames(second));
    assertEquals(2, first.getObject("pager").getNumber("total").intValue());
    assertEquals(2, second.getObject("pager").getNumber("total").intValue());
  }

  @Test
  void testGetWithinUserHierarchyAndDisplayNameRootJunctionPaging() {
    switchToHierarchyUser(List.of(ou21, ou22), List.of(), List.of());
    String request =
        "/organisationUnits?withinUserHierarchy=true&rootJunction=OR"
            + "&filter=displayName:ilike:L3&filter=name:eq:L0"
            + "&paging=true&pageSize=1&order=name:asc";

    JsonObject first = GET(request + "&page=1").content();
    JsonObject second = GET(request + "&page=2").content();
    assertEquals(List.of("L31"), toOrganisationUnitNames(first));
    assertEquals(List.of("L32"), toOrganisationUnitNames(second));
    assertEquals(2, first.getObject("pager").getNumber("total").intValue());
    assertEquals(2, second.getObject("pager").getNumber("total").intValue());
  }

  @ParameterizedTest
  @ValueSource(strings = {"displayName", "name"})
  void testGetFilteredByRootJunctionAndOrderedByNonPersistedProperty(String property) {
    String request =
        "/organisationUnits?rootJunction=OR&order=leaf:desc,name:asc"
            + "&filter=%1$s:ilike:L1&filter=%1$s:ilike:L31".formatted(property);

    JsonObject all = GET(request).content();
    assertEquals(List.of("L31", "L1", "L1x"), toOrganisationUnitNames(all));
    assertEquals(3, all.getObject("pager").getNumber("total").intValue());

    JsonObject secondPage = GET(request + "&pageSize=1&page=2").content();
    assertEquals(List.of("L1"), toOrganisationUnitNames(secondPage));
    assertEquals(3, secondPage.getObject("pager").getNumber("total").intValue());
  }

  @Test
  void testMergeRejectedWhileAnotherMergeHoldsTheMergeLock() throws SQLException {
    // Simulate a merge in progress on another connection, e.g. another cluster instance
    try (Connection other = dataSource.getConnection()) {
      assertTrue(callMergeLockFunction(other, "pg_try_advisory_lock"));
      try {
        assertEquals(
            ErrorCode.E1505,
            POST("/organisationUnits/merge", mergeBody(ou21, ou22))
                .error(HttpStatus.CONFLICT)
                .getErrorCode());
      } finally {
        callMergeLockFunction(other, "pg_advisory_unlock");
      }
    }

    GET("/organisationUnits/{id}", ou21).content(HttpStatus.OK);
  }

  @Test
  void testMergeRequiresMergeAuthority() {
    switchToNewUser("guest");

    JsonWebMessage response =
        POST("/organisationUnits/merge", mergeBody(ou21, ou22))
            .content(HttpStatus.FORBIDDEN)
            .as(JsonWebMessage.class);
    assertEquals(
        "Access is denied, requires one Authority from [F_ORGANISATION_UNIT_MERGE]",
        response.getMessage());
    assertNotNull(manager.get(OrganisationUnit.class, ou21));
  }

  @Test
  void testMerge() {
    assertStatus(HttpStatus.OK, POST("/organisationUnits/merge", mergeBody(ou21, ou22)));

    GET("/organisationUnits/{id}", ou21).content(HttpStatus.NOT_FOUND);
    assertListOfOrganisationUnits(
        GET("/organisationUnits/{id}/children", ou22).content(), "L22", "L31", "L32");
  }

  private static String mergeBody(String source, String target) {
    return """
        {"sources": ["%s"], "target": "%s", "deleteSources": true}"""
        .formatted(source, target);
  }

  private static boolean callMergeLockFunction(Connection connection, String function)
      throws SQLException {
    try (PreparedStatement ps = connection.prepareStatement("select " + function + "(?)")) {
      ps.setLong(1, MergeLock.LOCK_KEY);
      try (ResultSet rs = ps.executeQuery()) {
        assertTrue(rs.next());
        return rs.getBoolean(1);
      }
    }
  }

  private void switchToHierarchyUser(
      List<String> captureRoots, List<String> dataViewRoots, List<String> searchRoots) {
    User user = makeUser("h");
    user.setOrganisationUnits(Set.copyOf(manager.getByUid(OrganisationUnit.class, captureRoots)));
    user.setDataViewOrganisationUnits(
        Set.copyOf(manager.getByUid(OrganisationUnit.class, dataViewRoots)));
    user.setTeiSearchOrganisationUnits(
        Set.copyOf(manager.getByUid(OrganisationUnit.class, searchRoots)));
    userService.addUser(user);
    switchToNewUser(user);
  }

  private void assertListOfOrganisationUnits(JsonObject response, String... names) {
    assertContainsOnly(List.of(names), toOrganisationUnitNames(response));
    assertEquals(names.length, response.getObject("pager").getNumber("total").intValue());
  }

  private List<Integer> toOrganisationUnitLevels(JsonObject response) {
    return response
        .getList("organisationUnits", JsonObject.class)
        .toList(ou -> ou.getNumber("level").intValue());
  }

  private boolean isNonDecreasing(List<Integer> values) {
    int prev = Integer.MIN_VALUE;
    for (int value : values) {
      if (value < prev) {
        return false;
      }
      prev = value;
    }
    return true;
  }
}
