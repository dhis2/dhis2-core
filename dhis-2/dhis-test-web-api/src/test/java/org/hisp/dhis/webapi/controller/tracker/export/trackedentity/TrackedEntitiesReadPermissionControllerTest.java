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
package org.hisp.dhis.webapi.controller.tracker.export.trackedentity;

import static org.hisp.dhis.test.utils.Assertions.assertContains;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.relationship.RelationshipType;
import org.hisp.dhis.security.Authorities;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.tracker.model.Relationship;
import org.hisp.dhis.tracker.model.RelationshipItem;
import org.hisp.dhis.tracker.model.TrackedEntity;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserRole;
import org.hisp.dhis.webapi.controller.tracker.JsonImportReport;
import org.hisp.dhis.webapi.controller.tracker.TestSetup;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Tests granular read permission of tracked entities, enabled by the {@code
 * tracker.granular.access.enabled} dhis.conf key.
 */
class TrackedEntitiesReadPermissionControllerTest extends PostgresControllerIntegrationTestBase {
  private static final String TE_TYPE = "ja8NY4PW7Xm";

  /** Tracked entity readable by {@link #USER} without granular access control. */
  private static final String TE = "mHWCacsGYYn";

  /** Second tracked entity of the same type and org unit, left without read permission. */
  private static final String OTHER_TE = "QesgJkTyTCk";

  /** Third tracked entity of the same type and org unit. */
  private static final String THIRD_TE = "QS6w44flWAf";

  /** Tracked entity of the same type in an org unit outside the scope of {@link #USER}. */
  private static final String OUT_OF_SCOPE_TE = "H8732208127";

  /**
   * Program with an enrollment of {@link #TE} and one of another tracked entity, and a single event
   * in the enrollment of {@link #TE}.
   */
  private static final String PROGRAM = "shPjYNifvMK";

  /** Enrollment of {@link #TE} in {@link #PROGRAM}. */
  private static final String TE_ENROLLMENT = "JuioKiICQqI";

  /** Event in {@link #TE_ENROLLMENT}. */
  private static final String TE_EVENT = "jxgFyJEMUPf";

  /** Relationship type between two tracked entities of {@link #TE_TYPE}. */
  private static final String TE_TO_TE_RELATIONSHIP_TYPE = "m1575931405";

  private static final String SUPERUSER = "tTgjgobT1oS";

  private static final String USER = "Z7870757a75";

  /** User group "not-used-user-group", which {@link #USER} is a member of. */
  private static final String USER_GROUP = "ruTop9IZjHu";

  /** User role "Basic", the only role of {@link #USER}. */
  private static final String BASIC_ROLE = "UbhT3bXWUyb";

  @Autowired private TestSetup testSetup;

  @Autowired private DhisConfigurationProvider config;

  private User user;

  @BeforeEach
  void setUp() throws IOException {
    testSetup.importMetadata();
    User importUser = userService.getUser(SUPERUSER);
    injectSecurityContextUser(importUser);
    testSetup.importTrackerData();
    manager.flush();
    manager.clear();

    user = userService.getUser(USER);
  }

  @AfterEach
  void tearDown() {
    config.getProperties().remove(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED.getKey());
  }

  @Test
  void shouldGetTrackedEntityWhenGranularAccessIsDisabledAndReadPermissionIsEmpty() {
    switchContextToUser(user);

    GET("/tracker/trackedEntities/{id}", TE).content(HttpStatus.OK);
    assertEquals(List.of(TE, OTHER_TE), getTrackedEntities());
  }

  @Test
  void shouldNotGetTrackedEntityWhenGranularAccessIsEnabledAndUserHasNoToken() {
    setReadPermission(TE, "u_someoneElse", "g_someGroup");
    enableGranularAccess();
    switchContextToUser(user);

    GET("/tracker/trackedEntities/{id}", TE).content(HttpStatus.NOT_FOUND);
    assertEquals(List.of(), getTrackedEntities());
    assertEquals(0, getTotal());
  }

  @Test
  void shouldGetTrackedEntityWhenGranularAccessIsEnabledAndUserHasUserToken() {
    setReadPermission(TE, "u_" + USER);
    enableGranularAccess();
    switchContextToUser(user);

    GET("/tracker/trackedEntities/{id}", TE).content(HttpStatus.OK);
    assertEquals(List.of(TE), getTrackedEntities());
    assertEquals(1, getTotal());
  }

  @Test
  void shouldGetTrackedEntityWhenGranularAccessIsEnabledAndUserHasUserGroupToken() {
    setReadPermission(TE, "g_" + USER_GROUP);
    enableGranularAccess();
    switchContextToUser(user);

    GET("/tracker/trackedEntities/{id}", TE).content(HttpStatus.OK);
    assertEquals(List.of(TE), getTrackedEntities());
  }

  @Test
  void shouldGetTrackedEntityWhenGranularAccessIsEnabledAndReadPermissionIsPublic() {
    setReadPermission(TE, "p");
    enableGranularAccess();
    switchContextToUser(user);

    GET("/tracker/trackedEntities/{id}", TE).content(HttpStatus.OK);
    assertEquals(List.of(TE), getTrackedEntities());
  }

  @Test
  void shouldGetTrackedEntityWhenGranularAccessIsEnabledAndUserIsSuperuser() {
    enableGranularAccess();
    switchContextToUser(userService.getUser(SUPERUSER));

    GET("/tracker/trackedEntities/{id}", TE).content(HttpStatus.OK);
    assertEquals(List.of(TE, OTHER_TE), getTrackedEntities());
  }

  @Test
  void shouldNotGetRelationshipsOfTrackedEntityWhenGranularAccessIsEnabledAndUserHasNoToken() {
    enableGranularAccess();
    switchContextToUser(user);

    assertEquals(
        HttpStatus.FORBIDDEN, GET("/tracker/relationships?trackedEntity={id}", TE).status());
  }

  @Test
  void shouldGetRelationshipsOfTrackedEntityWhenGranularAccessIsEnabledAndUserHasToken() {
    setReadPermission(TE, "u_" + USER);
    enableGranularAccess();
    switchContextToUser(user);

    JsonObject response =
        GET("/tracker/relationships?trackedEntity={id}", TE).content(HttpStatus.OK);

    assertEquals(List.of(), getUids(response, "relationships", "relationship"));
  }

  @Test
  void shouldNotGetRelationshipsOfEnrollmentWhenGranularAccessIsEnabledAndUserHasNoToken() {
    enableGranularAccess();
    switchContextToUser(user);

    assertEquals(
        HttpStatus.FORBIDDEN,
        GET("/tracker/relationships?enrollment={id}", TE_ENROLLMENT).status());
  }

  @Test
  void shouldGetRelationshipsOfEnrollmentWhenGranularAccessIsEnabledAndUserHasToken() {
    setReadPermission(TE, "u_" + USER);
    enableGranularAccess();
    switchContextToUser(user);

    JsonObject response =
        GET("/tracker/relationships?enrollment={id}", TE_ENROLLMENT).content(HttpStatus.OK);

    assertEquals(List.of(), getUids(response, "relationships", "relationship"));
  }

  @Test
  void shouldNotGetRelationshipsOfEventWhenGranularAccessIsEnabledAndUserHasNoToken() {
    enableGranularAccess();
    switchContextToUser(user);

    assertEquals(HttpStatus.FORBIDDEN, GET("/tracker/relationships?event={id}", TE_EVENT).status());
  }

  @Test
  void shouldGetRelationshipsOfEventWhenGranularAccessIsEnabledAndUserHasToken() {
    setReadPermission(TE, "u_" + USER);
    enableGranularAccess();
    switchContextToUser(user);

    JsonObject response = GET("/tracker/relationships?event={id}", TE_EVENT).content(HttpStatus.OK);

    assertEquals(List.of(), getUids(response, "relationships", "relationship"));
  }

  @Test
  void shouldReturnReadPermissionWhenGranularAccessIsEnabledAndUserHasManageAuthority() {
    enableGranularAccess();
    setReadPermission(TE, "p", "u_" + USER, "g_" + USER_GROUP);
    grantManageTrackerGranularAccessAuthority();
    switchContextToUser(user);

    JsonObject readPermission =
        GET("/tracker/trackedEntities/{id}?fields=trackedEntity,readPermission", TE)
            .content(HttpStatus.OK)
            .getObject("readPermission");

    assertReadPermission(true, List.of(USER), List.of(USER_GROUP), readPermission);
  }

  @Test
  void shouldReturnEmptyReadPermissionWhenGranularAccessIsEnabledAndNobodyHasReadPermission() {
    enableGranularAccess();
    setReadPermission(TE);
    switchContextToUser(userService.getUser(SUPERUSER));

    JsonObject readPermission =
        GET("/tracker/trackedEntities/{id}?fields=trackedEntity,readPermission", TE)
            .content(HttpStatus.OK)
            .getObject("readPermission");

    assertReadPermission(false, List.of(), List.of(), readPermission);
  }

  @Test
  void
      shouldReturnReadPermissionInTrackedEntityListWhenGranularAccessIsEnabledAndUserHasManageAuthority() {
    enableGranularAccess();
    setReadPermission(TE, "u_" + USER);
    setReadPermission(OTHER_TE, "p", "g_" + USER_GROUP);
    grantManageTrackerGranularAccessAuthority();
    switchContextToUser(user);

    Map<String, JsonObject> readPermissions =
        GET(
                "/tracker/trackedEntities?trackedEntityType={type}&trackedEntities={te},{other}&fields=trackedEntity,readPermission",
                TE_TYPE,
                TE,
                OTHER_TE)
            .content(HttpStatus.OK)
            .getList("trackedEntities", JsonObject.class)
            .stream()
            .collect(
                Collectors.toMap(
                    te -> te.getString("trackedEntity").string(),
                    te -> te.getObject("readPermission")));

    assertReadPermission(false, List.of(USER), List.of(), readPermissions.get(TE));
    assertReadPermission(true, List.of(), List.of(USER_GROUP), readPermissions.get(OTHER_TE));
  }

  @Test
  void shouldNotReturnReadPermissionWhenGranularAccessIsDisabledAndUserHasManageAuthority() {
    setReadPermission(TE, "u_" + USER);
    grantManageTrackerGranularAccessAuthority();
    switchContextToUser(user);

    JsonObject trackedEntity =
        GET("/tracker/trackedEntities/{id}?fields=trackedEntity,readPermission", TE)
            .content(HttpStatus.OK);

    assertFalse(trackedEntity.has("readPermission"));
  }

  @Test
  void shouldNotReturnReadPermissionWhenGranularAccessIsEnabledAndUserLacksManageAuthority() {
    enableGranularAccess();
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);

    JsonObject trackedEntity =
        GET("/tracker/trackedEntities/{id}?fields=trackedEntity,readPermission", TE)
            .content(HttpStatus.OK);

    assertFalse(trackedEntity.has("readPermission"));
  }

  @Test
  void shouldFailToImportRelationshipToTrackedEntityWhenGranularAccessIsEnabledAndUserHasNoToken() {
    RelationshipType relationshipType =
        manager.get(RelationshipType.class, TE_TO_TE_RELATIONSHIP_TYPE);
    relationshipType.setBidirectional(false);
    relationshipType.getSharing().setPublicAccess("rwrw----");
    manager.update(relationshipType);
    setReadPermission(TE, "u_" + USER);
    enableGranularAccess();
    switchContextToUser(user);

    JsonImportReport report =
        POST(
                "/tracker?async=false",
                """
                {
                  "relationships": [
                    {
                      "relationshipType": "%s",
                      "from": {"trackedEntity": {"trackedEntity": "%s"}},
                      "to": {"trackedEntity": {"trackedEntity": "%s"}}
                    }
                  ]
                }
                """
                    .formatted(TE_TO_TE_RELATIONSHIP_TYPE, TE, OTHER_TE))
            .content(HttpStatus.CONFLICT)
            .as(JsonImportReport.class);

    String message =
        report.getList("validationReport.errorReports", JsonObject.class).stream()
            .filter(e -> "E1327".equals(e.getString("errorCode").string()))
            .map(e -> e.getString("message").string())
            .findFirst()
            .orElseThrow(() -> new AssertionError("expected E1327 in " + report));
    assertContains(OTHER_TE, message);
  }

  @Test
  void shouldCountOnlyReadableEnrollmentsWhenGranularAccessIsEnabled() {
    setReadPermission(TE, "u_" + USER);
    enableGranularAccess();
    switchContextToUser(user);

    JsonObject response =
        GET("/tracker/enrollments?program={program}&totalPages=true&fields=enrollment", PROGRAM)
            .content(HttpStatus.OK);

    assertEquals(List.of(TE_ENROLLMENT), getUids(response, "enrollments", "enrollment"));
    assertEquals(1, response.getObject("pager").getNumber("total").intValue());
  }

  @Test
  void shouldCountAllEnrollmentsWhenGranularAccessIsDisabledAndReadPermissionIsEmpty() {
    switchContextToUser(user);

    JsonObject response =
        GET("/tracker/enrollments?program={program}&totalPages=true&fields=enrollment", PROGRAM)
            .content(HttpStatus.OK);

    assertEquals(2, getUids(response, "enrollments", "enrollment").size());
    assertEquals(2, response.getObject("pager").getNumber("total").intValue());
  }

  @Test
  void shouldCountNoEventsWhenGranularAccessIsEnabledAndUserHasNoToken() {
    enableGranularAccess();
    switchContextToUser(user);

    JsonObject response =
        GET("/tracker/events?program={program}&totalPages=true&fields=event", PROGRAM)
            .content(HttpStatus.OK);

    assertEquals(List.of(), getUids(response, "events", "event"));
    assertEquals(0, response.getObject("pager").getNumber("total").intValue());
  }

  @Test
  void shouldGetEventWhenGranularAccessIsEnabledAndUserHasToken() {
    setReadPermission(TE, "u_" + USER);
    enableGranularAccess();
    switchContextToUser(user);

    GET("/tracker/events/{id}", TE_EVENT).content(HttpStatus.OK);

    JsonObject response =
        GET("/tracker/events?program={program}&totalPages=true&fields=event", PROGRAM)
            .content(HttpStatus.OK);

    assertEquals(List.of(TE_EVENT), getUids(response, "events", "event"));
    assertEquals(1, response.getObject("pager").getNumber("total").intValue());
  }

  @Test
  void shouldNotGetTrackedEntityWhenReadPermissionIsPublicAndOrgUnitIsOutsideUserScope() {
    setReadPermission(TE, "p");
    setReadPermission(OUT_OF_SCOPE_TE, "p");
    enableGranularAccess();
    switchContextToUser(user);

    GET("/tracker/trackedEntities/{id}", OUT_OF_SCOPE_TE).content(HttpStatus.NOT_FOUND);

    JsonObject response =
        GET(
                "/tracker/trackedEntities?trackedEntityType={type}&trackedEntities={te},{outOfScope}&totalPages=true&fields=trackedEntity",
                TE_TYPE,
                TE,
                OUT_OF_SCOPE_TE)
            .content(HttpStatus.OK);

    assertEquals(List.of(TE), getUids(response, "trackedEntities", "trackedEntity"));
    assertEquals(1, response.getObject("pager").getNumber("total").intValue());
  }

  @Test
  void shouldGetOnlyRelationshipsToReadableTrackedEntitiesWhenGranularAccessIsEnabled() {
    RelationshipType relationshipType =
        manager.get(RelationshipType.class, TE_TO_TE_RELATIONSHIP_TYPE);
    relationshipType.getSharing().setPublicAccess("rwrw----");
    manager.update(relationshipType);
    String readable = createRelationship(relationshipType, TE, THIRD_TE);
    String hidden = createRelationship(relationshipType, TE, OTHER_TE);
    setReadPermission(TE, "u_" + USER);
    setReadPermission(THIRD_TE, "u_" + USER);
    enableGranularAccess();
    switchContextToUser(user);

    assertEquals(Set.of(readable), getRelationshipsOfTrackedEntity());
    GET("/tracker/relationships/{id}", hidden).content(HttpStatus.NOT_FOUND);

    setReadPermission(OTHER_TE, "u_" + USER);

    assertEquals(Set.of(readable, hidden), getRelationshipsOfTrackedEntity());
    GET("/tracker/relationships/{id}", hidden).content(HttpStatus.OK);
  }

  private String createRelationship(RelationshipType type, String from, String to) {
    Relationship relationship = new Relationship();
    relationship.setRelationshipType(type);
    relationship.setFrom(createRelationshipItem(relationship, from));
    relationship.setTo(createRelationshipItem(relationship, to));
    relationship.setAutoFields();
    relationship.setKey(relationship.getUid());
    relationship.setInvertedKey(relationship.getUid());
    manager.save(relationship, false);
    return relationship.getUid();
  }

  private RelationshipItem createRelationshipItem(Relationship relationship, String trackedEntity) {
    RelationshipItem item = new RelationshipItem();
    item.setRelationship(relationship);
    item.setTrackedEntity(manager.get(TrackedEntity.class, trackedEntity));
    return item;
  }

  private Set<String> getRelationshipsOfTrackedEntity() {
    JsonObject response =
        GET("/tracker/relationships?trackedEntity={id}&fields=relationship", TE)
            .content(HttpStatus.OK);
    return Set.copyOf(getUids(response, "relationships", "relationship"));
  }

  private static List<String> getUids(JsonObject response, String collection, String uidField) {
    return response.getList(collection, JsonObject.class).stream()
        .map(o -> o.getString(uidField).string())
        .toList();
  }

  private static void assertReadPermission(
      boolean expectedPublic,
      List<String> expectedUsers,
      List<String> expectedUserGroups,
      JsonObject readPermission) {
    assertAll(
        () -> assertEquals(expectedPublic, readPermission.getBoolean("public").booleanValue()),
        () -> assertEquals(expectedUsers, readPermission.getArray("users").stringValues()),
        () ->
            assertEquals(expectedUserGroups, readPermission.getArray("userGroups").stringValues()));
  }

  private void grantManageTrackerGranularAccessAuthority() {
    UserRole role = new UserRole();
    role.setName("Manage tracker granular access");
    role.setAuthorities(
        new HashSet<>(List.of(Authorities.F_MANAGE_TRACKER_GRANULAR_ACCESS.name())));
    manager.save(role);
    user.setUserRoles(new HashSet<>(List.of(manager.get(UserRole.class, BASIC_ROLE), role)));
    manager.update(user);
    manager.flush();
  }

  private void enableGranularAccess() {
    config
        .getProperties()
        .setProperty(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED.getKey(), "on");
  }

  private void setReadPermission(String trackedEntity, String... tokens) {
    TrackedEntity te = manager.get(TrackedEntity.class, trackedEntity);
    te.setReadPermission(tokens);
    manager.update(te);
    manager.flush();
    manager.clear();
  }

  private List<String> getTrackedEntities() {
    return GET(
            "/tracker/trackedEntities?trackedEntityType={type}&trackedEntities={te},{other}&fields=trackedEntity&order=createdAt",
            TE_TYPE,
            TE,
            OTHER_TE)
        .content(HttpStatus.OK)
        .getList("trackedEntities", JsonObject.class)
        .stream()
        .map(te -> te.getString("trackedEntity").string())
        .sorted((a, b) -> a.equals(TE) ? -1 : b.equals(TE) ? 1 : a.compareTo(b))
        .toList();
  }

  private int getTotal() {
    return GET(
            "/tracker/trackedEntities?trackedEntityType={type}&trackedEntities={te},{other}&totalPages=true",
            TE_TYPE,
            TE,
            OTHER_TE)
        .content(HttpStatus.OK)
        .getObject("pager")
        .getNumber("total")
        .intValue();
  }
}
