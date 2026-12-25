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
package org.hisp.dhis.webapi.controller.tracker.imports;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.program.ProgramStage;
import org.hisp.dhis.relationship.RelationshipType;
import org.hisp.dhis.security.Authorities;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.tracker.model.Enrollment;
import org.hisp.dhis.tracker.model.TrackedEntity;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserRole;
import org.hisp.dhis.webapi.controller.tracker.TestSetup;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Tests the import validations of granular access control, enabled by the {@code
 * tracker.granular.access.enabled} dhis.conf key.
 */
class TrackedEntityGranularAccessImportControllerTest
    extends PostgresControllerIntegrationTestBase {
  private static final String TE_TYPE = "ja8NY4PW7Xm";

  private static final String ORG_UNIT = "h4w96yEMlzO";

  /** Tracked entity of {@link #TE_TYPE} in {@link #ORG_UNIT}. */
  private static final String TE = "mHWCacsGYYn";

  /** Second tracked entity of {@link #TE_TYPE} in {@link #ORG_UNIT}. */
  private static final String OTHER_TE = "QesgJkTyTCk";

  private static final String PROGRAM = "shPjYNifvMK";

  private static final String PROGRAM_STAGE = "SKNvpoLioON";

  /** Enrollment of {@link #TE} in {@link #PROGRAM}. */
  private static final String TE_ENROLLMENT = "JuioKiICQqI";

  /** Attribute option combo of the category combo of {@link #PROGRAM}. */
  private static final String EVENT_AOC = "cr89ebDZrac";

  private static final String ENROLLMENT_ORG_UNIT = "uoNW0E3xXUy";

  /** Bidirectional relationship type between two tracked entities of {@link #TE_TYPE}. */
  private static final String RELATIONSHIP_TYPE = "m1575931405";

  private static final String SUPERUSER = "tTgjgobT1oS";

  private static final String USER = "Z7870757a75";

  /** User group {@link #USER} is a member of. */
  private static final String USER_GROUP = "ruTop9IZjHu";

  private static final String ONLY_USER = "{\"users\": [\"%s\"]}".formatted(USER);

  private static final String PUBLIC = "{\"public\": true}";

  @Autowired private TestSetup testSetup;

  @Autowired private DhisConfigurationProvider config;

  private User user;

  @BeforeEach
  void setUp() throws IOException {
    testSetup.importMetadata();
    injectSecurityContextUser(userService.getUser(SUPERUSER));
    testSetup.importTrackerData();

    Program program = manager.get(Program.class, PROGRAM);
    program.getSharing().setPublicAccess("rwrw----");
    manager.update(program);
    ProgramStage programStage = manager.get(ProgramStage.class, PROGRAM_STAGE);
    programStage.getSharing().setPublicAccess("rwrw----");
    manager.update(programStage);
    RelationshipType relationshipType = manager.get(RelationshipType.class, RELATIONSHIP_TYPE);
    relationshipType.getSharing().setPublicAccess("rwrw----");
    manager.update(relationshipType);
    for (CategoryOption option :
        manager.get(CategoryOptionCombo.class, EVENT_AOC).getCategoryOptions()) {
      option.getSharing().setPublicAccess("rwrw----");
      manager.update(option);
    }
    manager.flush();
    manager.clear();

    user = userService.getUser(USER);
    config
        .getProperties()
        .setProperty(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED.getKey(), "on");
  }

  @AfterEach
  void tearDown() {
    config.getProperties().remove(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED.getKey());
  }

  @Test
  void shouldCreateTrackedEntityNobodyCanReadWhenItHasNoReadPermission() {
    switchContextToUser(user);
    String uid = CodeGenerator.generateUid();

    assertImported(trackedEntities(trackedEntity(uid, null)));

    assertReadPermission(uid);
    GET("/tracker/trackedEntities/{id}", uid).content(HttpStatus.NOT_FOUND);
  }

  @Test
  void shouldCreateTrackedEntityWhenReadPermissionGrantsOnlyTheCreatorAccess() {
    switchContextToUser(user);
    String uid = CodeGenerator.generateUid();

    assertImported(trackedEntities(trackedEntity(uid, ONLY_USER)));

    GET("/tracker/trackedEntities/{id}", uid).content(HttpStatus.OK);
  }

  @Test
  void shouldCreateTrackedEntityWhenReadPermissionIsEmpty() {
    switchContextToUser(user);
    String uid = CodeGenerator.generateUid();

    assertImported(trackedEntities(trackedEntity(uid, "{}")));

    assertReadPermission(uid);
  }

  @Test
  void shouldFailToCreateTrackedEntityWhenReadPermissionGrantsOthersAccess() {
    switchContextToUser(user);

    assertErrors(
        Set.of("E1328"), trackedEntities(trackedEntity(CodeGenerator.generateUid(), PUBLIC)));
  }

  @Test
  void shouldCreateTrackedEntityWhenReadPermissionGrantsOthersAccessAndUserHasAuthority() {
    grantManageAuthority();
    switchContextToUser(user);
    String uid = CodeGenerator.generateUid();

    assertImported(trackedEntities(trackedEntity(uid, PUBLIC)));

    assertReadPermission(uid, "p");
  }

  @Test
  void shouldFailToUpdateTrackedEntityWhenUserHasNoReadPermission() {
    switchContextToUser(user);

    assertErrors(Set.of("E1327"), trackedEntities(trackedEntity(TE, null)));
  }

  @Test
  void shouldKeepReadPermissionWhenUserWithReadPermissionUpdatesTrackedEntityWithoutIt() {
    setReadPermission(TE, "g_" + USER_GROUP);
    switchContextToUser(user);

    assertImported(trackedEntities(trackedEntity(TE, null)));

    assertReadPermission(TE, "g_" + USER_GROUP);
  }

  @Test
  void shouldFailToUpdateReadPermissionWhenUserHasReadPermissionButNoAuthority() {
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);

    assertErrors(Set.of("E1328"), trackedEntities(trackedEntity(TE, ONLY_USER)));
    assertErrors(Set.of("E1328"), trackedEntities(trackedEntity(TE, "{}")));
  }

  @Test
  void shouldFailToUpdateReadPermissionWhenUserHasAuthorityButNoReadPermission() {
    grantManageAuthority();
    switchContextToUser(user);

    assertErrors(Set.of("E1327"), trackedEntities(trackedEntity(TE, PUBLIC)));
  }

  @Test
  void shouldUpdateReadPermissionWhenUserHasReadPermissionAndAuthority() {
    grantManageAuthority();
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);

    assertImported(trackedEntities(trackedEntity(TE, PUBLIC)));

    assertReadPermission(TE, "p");
  }

  @Test
  void shouldUpdateReadPermissionWhenUserIsSuperuser() {
    switchContextToUser(userService.getUser(SUPERUSER));

    assertImported(trackedEntities(trackedEntity(TE, PUBLIC)));

    assertReadPermission(TE, "p");
  }

  @Test
  void shouldDeleteTrackedEntityWhenUserHasNoReadPermission() {
    switchContextToUser(user);
    String uid = CodeGenerator.generateUid();
    assertImported(trackedEntities(trackedEntity(uid, null)));

    delete("trackedEntities", "trackedEntity", uid).content(HttpStatus.OK);
  }

  @Test
  void shouldFailToWriteEnrollmentWhenUserHasNoReadPermission() {
    switchContextToUser(user);

    assertErrors(Set.of("E1327"), enrollments(enrollment(CodeGenerator.generateUid(), OTHER_TE)));
    assertErrors(Set.of("E1327"), enrollments(enrollment(TE_ENROLLMENT, TE)));
    assertContainsError("E1327", delete("enrollments", "enrollment", TE_ENROLLMENT));
  }

  @Test
  void shouldUpdateEnrollmentWhenUserHasReadPermission() {
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);

    assertImported(enrollments(enrollment(TE_ENROLLMENT, TE)));
  }

  @Test
  void shouldFailToWriteEventWhenUserHasNoReadPermission() {
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);
    String event = CodeGenerator.generateUid();
    assertImported(events(event(event)));

    switchContextToUser(userService.getUser(SUPERUSER));
    setReadPermission(TE);
    switchContextToUser(user);

    assertErrors(Set.of("E1327"), events(event(CodeGenerator.generateUid())));
    assertErrors(Set.of("E1327"), events(event(event)));
    assertContainsError("E1327", delete("events", "event", event));
  }

  @Test
  void shouldFailToCreateEnrollmentAndEventWhenTrackedEntityInSamePayloadIsNotReadable() {
    switchContextToUser(user);
    String trackedEntity = CodeGenerator.generateUid();
    String enrollment = CodeGenerator.generateUid();

    // the event is rejected with E5000 as its enrollment is invalid
    assertErrors(
        Set.of("E1327", "E5000"),
        "{\"trackedEntities\": [%s], \"enrollments\": [%s], \"events\": [%s]}"
            .formatted(
                trackedEntity(trackedEntity, null),
                enrollment(enrollment, trackedEntity),
                event(CodeGenerator.generateUid(), enrollment)));
  }

  @Test
  void shouldCreateOnlyTrackedEntityWhenItIsNotReadableAndAtomicModeIsObject() {
    switchContextToUser(user);
    String trackedEntity = CodeGenerator.generateUid();
    String enrollment = CodeGenerator.generateUid();

    JsonObject report =
        POST(
                "/tracker?async=false&atomicMode=OBJECT",
                "{\"trackedEntities\": [%s], \"enrollments\": [%s]}"
                    .formatted(
                        trackedEntity(trackedEntity, null), enrollment(enrollment, trackedEntity)))
            .content(HttpStatus.OK)
            .as(JsonObject.class);
    manager.clear();

    assertEquals(Set.of("E1327"), errorCodes(report));
    assertReadPermission(trackedEntity);
    assertNull(manager.get(Enrollment.class, enrollment));
  }

  @Test
  void shouldCreateEnrollmentWhenTrackedEntityInSamePayloadIsReadable() {
    switchContextToUser(user);
    String uid = CodeGenerator.generateUid();

    assertImported(
        "{\"trackedEntities\": [%s], \"enrollments\": [%s]}"
            .formatted(
                trackedEntity(uid, ONLY_USER), enrollment(CodeGenerator.generateUid(), uid)));
  }

  @Test
  void shouldFailToCreateRelationshipWhenOneTrackedEntityIsNotReadable() {
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);

    assertErrors(
        Set.of("E1327"), "{\"relationships\": [%s]}".formatted(relationship(TE, OTHER_TE)));
  }

  @Test
  void shouldFailToCreateRelationshipWhenTrackedEntityInSamePayloadIsNotReadable() {
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);
    String uid = CodeGenerator.generateUid();

    assertErrors(
        Set.of("E1327"),
        "{\"trackedEntities\": [%s], \"relationships\": [%s]}"
            .formatted(trackedEntity(uid, null), relationship(TE, uid)));
    assertImported(
        "{\"trackedEntities\": [%s], \"relationships\": [%s]}"
            .formatted(trackedEntity(uid, ONLY_USER), relationship(TE, uid)));
  }

  @Test
  void shouldFailToCreateUnidirectionalRelationshipWhenToTrackedEntityIsNotReadable() {
    RelationshipType relationshipType = manager.get(RelationshipType.class, RELATIONSHIP_TYPE);
    relationshipType.setBidirectional(false);
    manager.update(relationshipType);
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);

    assertErrors(
        Set.of("E1327"), "{\"relationships\": [%s]}".formatted(relationship(TE, OTHER_TE)));
  }

  @Test
  void shouldFailToDeleteRelationshipWhenOneTrackedEntityIsNotReadable() {
    setReadPermission(TE, "u_" + USER);
    setReadPermission(OTHER_TE, "u_" + USER);
    switchContextToUser(user);
    String uid = CodeGenerator.generateUid();
    assertImported("{\"relationships\": [%s]}".formatted(relationship(uid, TE, OTHER_TE)));

    switchContextToUser(userService.getUser(SUPERUSER));
    setReadPermission(OTHER_TE);
    switchContextToUser(user);

    assertContainsError("E1327", delete("relationships", "relationship", uid));
  }

  @Test
  void shouldWriteDataOfUnreadableTrackedEntityWhenUserIsSuperuser() {
    switchContextToUser(userService.getUser(SUPERUSER));
    String trackedEntity = CodeGenerator.generateUid();
    String enrollment = CodeGenerator.generateUid();
    String event = CodeGenerator.generateUid();
    String relationship = CodeGenerator.generateUid();
    String payload =
        "{\"trackedEntities\": [%s], \"enrollments\": [%s], \"events\": [%s]}"
            .formatted(
                trackedEntity(trackedEntity, null),
                enrollment(enrollment, trackedEntity),
                event(event, enrollment));

    // create, then update
    assertImported(payload);
    assertImported(payload);
    assertReadPermission(trackedEntity);
    assertImported(
        "{\"relationships\": [%s]}".formatted(relationship(relationship, trackedEntity, TE)));

    delete("relationships", "relationship", relationship).content(HttpStatus.OK);
    delete("events", "event", event).content(HttpStatus.OK);
    delete("enrollments", "enrollment", enrollment).content(HttpStatus.OK);
    delete("trackedEntities", "trackedEntity", trackedEntity).content(HttpStatus.OK);
  }

  @Test
  void shouldNotValidateReadPermissionWhenGranularAccessIsDisabled() {
    config.getProperties().remove(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED.getKey());
    switchContextToUser(user);

    assertImported(trackedEntities(trackedEntity(TE, null)));
    assertImported(enrollments(enrollment(TE_ENROLLMENT, TE)));
  }

  private void assertImported(String payload) {
    POST("/tracker?async=false", payload).content(HttpStatus.OK);
    manager.clear();
  }

  private HttpResponse delete(String collection, String uidField, String uid) {
    HttpResponse response =
        POST(
            "/tracker?async=false&importStrategy=DELETE",
            "{\"%s\": [{\"%s\": \"%s\"}]}".formatted(collection, uidField, uid));
    manager.clear();
    return response;
  }

  private void assertErrors(Set<String> expected, String payload) {
    JsonObject report =
        POST("/tracker?async=false", payload).content(HttpStatus.CONFLICT).as(JsonObject.class);
    assertEquals(expected, errorCodes(report));
    manager.clear();
  }

  private void assertContainsError(String expected, HttpResponse response) {
    Set<String> errorCodes = errorCodes(response.content(HttpStatus.CONFLICT).as(JsonObject.class));
    assertTrue(errorCodes.contains(expected), errorCodes.toString());
    manager.clear();
  }

  private static Set<String> errorCodes(JsonObject report) {
    return report.getObject("validationReport").getList("errorReports", JsonObject.class).stream()
        .map(error -> error.getString("errorCode").string())
        .collect(Collectors.toSet());
  }

  private void assertReadPermission(String uid, String... tokens) {
    TrackedEntity trackedEntity = manager.get(TrackedEntity.class, uid);
    assertNotNull(trackedEntity);
    assertArrayEquals(
        tokens,
        trackedEntity.getReadPermission(),
        Arrays.toString(trackedEntity.getReadPermission()));
  }

  private void setReadPermission(String trackedEntity, String... tokens) {
    TrackedEntity te = manager.get(TrackedEntity.class, trackedEntity);
    te.setReadPermission(tokens);
    manager.update(te);
    manager.flush();
    manager.clear();
  }

  private void grantManageAuthority() {
    UserRole role = new UserRole();
    role.setName("Manage tracker granular access");
    role.setAuthorities(
        new HashSet<>(List.of(Authorities.F_MANAGE_TRACKER_GRANULAR_ACCESS.name())));
    manager.save(role);
    User managed = manager.get(User.class, USER);
    managed.getUserRoles().add(role);
    manager.update(managed);
    manager.flush();
    user = managed;
  }

  private static String trackedEntities(String trackedEntity) {
    return "{\"trackedEntities\": [%s]}".formatted(trackedEntity);
  }

  private static String enrollments(String enrollment) {
    return "{\"enrollments\": [%s]}".formatted(enrollment);
  }

  private static String events(String event) {
    return "{\"events\": [%s]}".formatted(event);
  }

  private static String trackedEntity(String uid, String readPermission) {
    return """
        {"trackedEntity": "%s", "trackedEntityType": "%s", "orgUnit": "%s"%s}
        """
        .formatted(
            uid,
            TE_TYPE,
            ORG_UNIT,
            readPermission == null ? "" : ", \"readPermission\": " + readPermission);
  }

  private static String enrollment(String uid, String trackedEntity) {
    return """
        {
          "enrollment": "%s",
          "trackedEntity": "%s",
          "program": "%s",
          "orgUnit": "%s",
          "status": "ACTIVE",
          "enrolledAt": "2021-02-28",
          "occurredAt": "2021-02-28"
        }
        """
        .formatted(uid, trackedEntity, PROGRAM, ENROLLMENT_ORG_UNIT);
  }

  private static String event(String uid) {
    return event(uid, TE_ENROLLMENT);
  }

  private static String event(String uid, String enrollment) {
    return """
        {
          "event": "%s",
          "enrollment": "%s",
          "program": "%s",
          "programStage": "%s",
          "orgUnit": "%s",
          "status": "ACTIVE",
          "occurredAt": "2021-03-01",
          "attributeOptionCombo": "%s"
        }
        """
        .formatted(uid, enrollment, PROGRAM, PROGRAM_STAGE, ENROLLMENT_ORG_UNIT, EVENT_AOC);
  }

  private static String relationship(String from, String to) {
    return relationship(CodeGenerator.generateUid(), from, to);
  }

  private static String relationship(String uid, String from, String to) {
    return """
        {
          "relationship": "%s",
          "relationshipType": "%s",
          "from": {"trackedEntity": {"trackedEntity": "%s"}},
          "to": {"trackedEntity": {"trackedEntity": "%s"}}
        }
        """
        .formatted(uid, RELATIONSHIP_TYPE, from, to);
  }
}
