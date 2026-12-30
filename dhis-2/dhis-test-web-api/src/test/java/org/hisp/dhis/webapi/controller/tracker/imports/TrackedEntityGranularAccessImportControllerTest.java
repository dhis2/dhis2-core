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

import static org.junit.jupiter.api.Assertions.assertAll;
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
import java.util.function.UnaryOperator;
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
import org.hisp.dhis.user.UserGroup;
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

  private static final String OTHER_TE_TYPE = "Ip8NY4PW7Xm";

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

  /** Bidirectional relationship type from a tracked entity of {@link #TE_TYPE} to an enrollment. */
  private static final String TE_TO_ENROLLMENT_TYPE = "xLmPUYJX8Ks";

  /** Bidirectional relationship type from a tracked entity of {@link #TE_TYPE} to an event. */
  private static final String TE_TO_EVENT_TYPE = "TV9oB9LT3sh";

  private static final String EVENT_PROGRAM = "BFcipDERJne";

  private static final String EVENT_PROGRAM_STAGE = "NpsdDv6kKSe";

  private static final String SUPERUSER = "tTgjgobT1oS";

  private static final String USER = "Z7870757a75";

  /** User group {@link #USER} is a member of. */
  private static final String USER_GROUP = "ruTop9IZjHu";

  /** User group {@link #USER} is not a member of. */
  private static final String OTHER_USER_GROUP = "xfHoY6IZSWI";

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
    shareRelationshipType(RELATIONSHIP_TYPE);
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
  void shouldReportTrackedEntityEnrollmentAndEventAsMissingWhenUserHasNoReadPermission() {
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);
    String event = CodeGenerator.generateUid();
    assertImported(events(event(event)));
    hide(TE);
    String newUid = CodeGenerator.generateUid();

    assertAll(
        () ->
            assertReportedAsMissing(
                Set.of("E1063"), "UPDATE", TE, uid -> trackedEntities(trackedEntity(uid, null))),
        // invalid payloads must not reveal the tracked entity either
        () ->
            assertReportedAsMissing(
                Set.of("E1063"),
                "UPDATE",
                TE,
                uid -> trackedEntities(trackedEntity(uid, "{\"users\": [\"unknownUid1\"]}"))),
        () ->
            assertReportedAsMissing(
                Set.of("E1063"),
                "UPDATE",
                TE,
                uid -> trackedEntities(trackedEntity(uid, null).replace(TE_TYPE, OTHER_TE_TYPE))),
        () ->
            assertReportedAsMissing(
                Set.of("E1063"),
                "DELETE",
                TE,
                uid -> uidOnly("trackedEntities", "trackedEntity", uid)),
        () ->
            assertReportedAsMissing(
                Set.of("E1068"),
                "CREATE_AND_UPDATE",
                TE,
                uid -> enrollments(enrollment(newUid, uid))),
        () ->
            assertReportedAsMissing(
                Set.of("E1081"), "UPDATE", TE_ENROLLMENT, uid -> enrollments(enrollment(uid, TE))),
        () ->
            assertReportedAsMissing(
                Set.of("E1081"),
                "DELETE",
                TE_ENROLLMENT,
                uid -> uidOnly("enrollments", "enrollment", uid)),
        () ->
            assertReportedAsMissing(
                Set.of("E1079", "E1313"),
                "CREATE_AND_UPDATE",
                TE_ENROLLMENT,
                uid -> events(event(newUid, uid))),
        () -> assertReportedAsMissing(Set.of("E1032"), "UPDATE", event, uid -> events(event(uid))),
        () ->
            assertReportedAsMissing(
                Set.of("E1032"), "DELETE", event, uid -> uidOnly("events", "event", uid)));
  }

  @Test
  void shouldReportRelationshipItemsAndRelationshipsAsMissingWhenUserHasNoReadPermission() {
    shareRelationshipType(TE_TO_ENROLLMENT_TYPE);
    shareRelationshipType(TE_TO_EVENT_TYPE);
    setReadPermission(TE, "u_" + USER);
    setReadPermission(OTHER_TE, "u_" + USER);
    switchContextToUser(user);
    String event = CodeGenerator.generateUid();
    String toTrackedEntity = CodeGenerator.generateUid();
    String toEnrollment = CodeGenerator.generateUid();
    String toEvent = CodeGenerator.generateUid();
    assertImported(events(event(event)));
    // the user can write all of them while the tracked entity is readable
    assertImported(relationships(relationship(toTrackedEntity, OTHER_TE, TE)));
    assertImported(relationships(relationshipToEnrollment(toEnrollment, TE_ENROLLMENT)));
    assertImported(relationships(relationshipToEvent(toEvent, event)));
    hide(TE);
    String newUid = CodeGenerator.generateUid();

    assertAll(
        () ->
            assertReportedAsMissing(
                Set.of("E4012"),
                "CREATE_AND_UPDATE",
                TE,
                uid -> relationships(relationship(newUid, OTHER_TE, uid))),
        () ->
            assertReportedAsMissing(
                Set.of("E4012"),
                "CREATE_AND_UPDATE",
                TE_ENROLLMENT,
                uid -> relationships(relationshipToEnrollment(newUid, uid))),
        () ->
            assertReportedAsMissing(
                Set.of("E4012"),
                "CREATE_AND_UPDATE",
                event,
                uid -> relationships(relationshipToEvent(newUid, uid))),
        () -> assertRelationshipDeleteReportedAsMissing(toTrackedEntity),
        () -> assertRelationshipDeleteReportedAsMissing(toEnrollment),
        () -> assertRelationshipDeleteReportedAsMissing(toEvent));
  }

  @Test
  void shouldDeleteUnidirectionalRelationshipOnlyWhenToTrackedEntityIsReadable() {
    RelationshipType relationshipType = manager.get(RelationshipType.class, RELATIONSHIP_TYPE);
    relationshipType.setBidirectional(false);
    manager.update(relationshipType);
    grantAuthority(Authorities.F_DELETE_TRACKER_RECORDS);
    setReadPermission(TE, "u_" + USER);
    setReadPermission(OTHER_TE, "u_" + USER);
    switchContextToUser(user);
    String relationship = CodeGenerator.generateUid();
    assertImported(relationships(relationship(relationship, TE, OTHER_TE)));

    hide(OTHER_TE);
    assertRelationshipDeleteReportedAsMissing(relationship);

    switchContextToUser(userService.getUser(SUPERUSER));
    setReadPermission(OTHER_TE, "u_" + USER);
    switchContextToUser(user);
    delete("relationships", "relationship", relationship).content(HttpStatus.OK);
  }

  @Test
  void shouldReportSoftDeletedObjectsAsMissingWhenUserHasNoReadPermission() {
    switchContextToUser(userService.getUser(SUPERUSER));
    String trackedEntity = CodeGenerator.generateUid();
    String enrollment = CodeGenerator.generateUid();
    String event = CodeGenerator.generateUid();
    String relationship = CodeGenerator.generateUid();
    assertImported(
        "{\"trackedEntities\": [%s], \"enrollments\": [%s], \"events\": [%s]}"
            .formatted(
                trackedEntity(trackedEntity, null),
                enrollment(enrollment, trackedEntity),
                event(event, enrollment)));
    assertImported(relationships(relationship(relationship, trackedEntity, TE)));
    delete("relationships", "relationship", relationship).content(HttpStatus.OK);
    delete("events", "event", event).content(HttpStatus.OK);
    delete("enrollments", "enrollment", enrollment).content(HttpStatus.OK);
    delete("trackedEntities", "trackedEntity", trackedEntity).content(HttpStatus.OK);

    // a user who can read them is told they are deleted
    assertErrors(Set.of("E1114"), trackedEntities(trackedEntity(trackedEntity, null)));
    assertErrors(Set.of("E1113"), enrollments(enrollment(enrollment, trackedEntity)));
    assertErrors(Set.of("E1082"), events(event(event, enrollment)));
    assertErrors(Set.of("E4017"), relationships(relationship(relationship, trackedEntity, TE)));

    switchContextToUser(user);
    assertAll(
        () ->
            assertReportedAsMissing(
                Set.of("E1063"),
                "UPDATE",
                trackedEntity,
                uid -> trackedEntities(trackedEntity(uid, null))),
        () ->
            assertReportedAsMissing(
                Set.of("E1081"),
                "UPDATE",
                enrollment,
                uid -> enrollments(enrollment(uid, trackedEntity))),
        () ->
            assertReportedAsMissing(
                Set.of("E1032"), "UPDATE", event, uid -> events(event(uid, enrollment))),
        () -> assertRelationshipDeleteReportedAsMissing(relationship));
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

    assertErrors(Set.of("E1063"), trackedEntities(trackedEntity(TE, PUBLIC)));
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
  void shouldFailToDeleteWhenUserHasReadPermissionButNoDeleteAuthority() {
    DeletableObjects objects = createDeletableObjects();

    assertAll(
        () ->
            assertDeleteErrors(
                Set.of("E1333"), "relationships", "relationship", objects.relationship()),
        () -> assertDeleteErrors(Set.of("E1333"), "events", "event", objects.event()),
        () ->
            assertDeleteErrors(Set.of("E1333"), "enrollments", "enrollment", objects.enrollment()),
        () ->
            assertDeleteErrors(
                Set.of("E1333"), "trackedEntities", "trackedEntity", objects.trackedEntity()));
  }

  @Test
  void shouldDeleteWhenUserHasReadPermissionAndDeleteAuthority() {
    grantAuthority(Authorities.F_DELETE_TRACKER_RECORDS);

    assertDeleted(createDeletableObjects());
  }

  @Test
  void shouldDeleteWhenUserHasNoDeleteAuthorityAndGranularAccessIsDisabled() {
    DeletableObjects objects = createDeletableObjects();
    config.getProperties().remove(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED.getKey());

    assertDeleted(objects);
  }

  @Test
  void shouldDeleteRelationshipUserCannotDeleteWhenUserDeletesItsTrackedEntity() {
    grantAuthority(Authorities.F_DELETE_TRACKER_RECORDS);
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);
    String trackedEntity = CodeGenerator.generateUid();
    String relationship = CodeGenerator.generateUid();
    assertImported(trackedEntities(trackedEntity(trackedEntity, ONLY_USER)));
    assertImported(relationships(relationship(relationship, trackedEntity, TE)));
    hide(TE);
    assertRelationshipDeleteReportedAsMissing(relationship);

    delete("trackedEntities", "trackedEntity", trackedEntity).content(HttpStatus.OK);

    assertRelationshipIsDeleted(relationship);
  }

  @Test
  void shouldDeleteRelationshipUserCannotDeleteWhenUserDeletesItsSingleEvent() {
    shareRelationshipType(TE_TO_EVENT_TYPE);
    Program program = manager.get(Program.class, EVENT_PROGRAM);
    program.getSharing().setPublicAccess("rwrw----");
    manager.update(program);
    setReadPermission(OTHER_TE, "u_" + USER);
    switchContextToUser(user);
    String event = CodeGenerator.generateUid();
    String relationship = CodeGenerator.generateUid();
    assertImported(events(singleEvent(event)));
    assertImported(relationships(relationshipToEvent(relationship, event)));
    assertDeleteErrors(Set.of("E1333"), "relationships", "relationship", relationship);

    delete("events", "event", event).content(HttpStatus.OK);

    assertRelationshipIsDeleted(relationship);
  }

  @Test
  void shouldUpdateEnrollmentWhenUserHasReadPermission() {
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);

    assertImported(enrollments(enrollment(TE_ENROLLMENT, TE)));
  }

  @Test
  void shouldFailToCreateEnrollmentAndEventWhenTrackedEntityInSamePayloadIsNotReadable() {
    switchContextToUser(user);
    String trackedEntity = CodeGenerator.generateUid();
    String enrollment = CodeGenerator.generateUid();

    // the event is rejected with E5000 as its enrollment is invalid
    assertErrors(
        Set.of("E1068", "E5000"),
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

    assertEquals(Set.of("E1068"), errorCodes(report));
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
  void shouldFailToCreateRelationshipWhenTrackedEntityInSamePayloadIsNotReadable() {
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);
    String uid = CodeGenerator.generateUid();

    assertErrors(
        Set.of("E4012"),
        "{\"trackedEntities\": [%s], \"relationships\": [%s]}"
            .formatted(trackedEntity(uid, null), relationship(TE, uid)));
    assertImported(
        "{\"trackedEntities\": [%s], \"relationships\": [%s]}"
            .formatted(trackedEntity(uid, ONLY_USER), relationship(TE, uid)));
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
    assertImported(relationships(relationship(relationship, trackedEntity, TE)));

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

  @Test
  void shouldImportReadPermissionWhenUserHasNoAccessToUserGroup() {
    UserGroup userGroup = manager.get(UserGroup.class, OTHER_USER_GROUP);
    userGroup.getSharing().setPublicAccess("--------");
    manager.update(userGroup);
    grantManageAuthority();
    switchContextToUser(user);
    assertTrue(manager.getByUid(UserGroup.class, List.of(OTHER_USER_GROUP)).isEmpty());
    String uid = CodeGenerator.generateUid();

    assertImported(
        trackedEntities(
            trackedEntity(uid, "{\"userGroups\": [\"%s\"]}".formatted(OTHER_USER_GROUP))));

    assertReadPermission(uid, "g_" + OTHER_USER_GROUP);
  }

  @Test
  void shouldFailWhenReadPermissionHasNullUidAndPayloadHasEnrollmentAndRelationship() {
    grantManageAuthority();
    switchContextToUser(user);
    String trackedEntity = CodeGenerator.generateUid();

    assertContainsError(
        "E1329",
        POST(
            "/tracker?async=false",
            "{\"trackedEntities\": [%s], \"enrollments\": [%s], \"relationships\": [%s]}"
                .formatted(
                    trackedEntity(trackedEntity, "{\"users\": [null]}"),
                    enrollment(CodeGenerator.generateUid(), trackedEntity),
                    relationship(trackedEntity, TE))));
  }

  /** Asserts that a hidden object gives the expected errors, and a missing one the same errors. */
  private void assertReportedAsMissing(
      Set<String> expectedCodes,
      String importStrategy,
      String hiddenUid,
      UnaryOperator<String> payload) {
    String missingUid = CodeGenerator.generateUid();

    List<String> hidden = errors(importStrategy, payload.apply(hiddenUid));
    List<String> missing = errors(importStrategy, payload.apply(missingUid));

    assertEquals(
        expectedCodes,
        hidden.stream().map(error -> error.split(" ")[0]).collect(Collectors.toSet()));
    assertEquals(
        missing.stream().map(error -> error.replace(missingUid, hiddenUid)).toList(), hidden);
  }

  private void assertRelationshipDeleteReportedAsMissing(String relationship) {
    assertReportedAsMissing(
        Set.of("E4016"),
        "DELETE",
        relationship,
        uid -> uidOnly("relationships", "relationship", uid));
  }

  /**
   * Checks as superuser, who is told that the relationship is deleted and not that it is missing.
   */
  private void assertRelationshipIsDeleted(String relationship) {
    switchContextToUser(userService.getUser(SUPERUSER));
    assertDeleteErrors(Set.of("E4017"), "relationships", "relationship", relationship);
  }

  /** Takes away the read permission of {@link #user}, who stays the current user. */
  private void hide(String trackedEntity) {
    switchContextToUser(userService.getUser(SUPERUSER));
    setReadPermission(trackedEntity);
    switchContextToUser(user);
  }

  private List<String> errors(String importStrategy, String payload) {
    JsonObject report =
        POST("/tracker?async=false&importStrategy=" + importStrategy, payload)
            .content(HttpStatus.CONFLICT)
            .as(JsonObject.class);
    manager.clear();
    return report.getObject("validationReport").getList("errorReports", JsonObject.class).stream()
        .map(e -> e.getString("errorCode").string() + " " + e.getString("message").string())
        .sorted()
        .toList();
  }

  private void assertImported(String payload) {
    POST("/tracker?async=false", payload).content(HttpStatus.OK);
    manager.clear();
  }

  private HttpResponse delete(String collection, String uidField, String uid) {
    HttpResponse response =
        POST("/tracker?async=false&importStrategy=DELETE", uidOnly(collection, uidField, uid));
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

  private void assertDeleteErrors(
      Set<String> expected, String collection, String uidField, String uid) {
    HttpResponse response = delete(collection, uidField, uid);
    assertEquals(expected, errorCodes(response.content(HttpStatus.CONFLICT).as(JsonObject.class)));
  }

  /** A tracked entity with an enrollment, an event of the enrollment, and a relationship. */
  private record DeletableObjects(
      String trackedEntity, String enrollment, String event, String relationship) {}

  /**
   * Creates objects {@link #user}, who becomes the current user, can read and write. The user also
   * gets the cascade delete authorities, as {@link #PROGRAM} auto-generates events.
   */
  private DeletableObjects createDeletableObjects() {
    grantAuthority(Authorities.F_TEI_CASCADE_DELETE);
    grantAuthority(Authorities.F_ENROLLMENT_CASCADE_DELETE);
    setReadPermission(TE, "u_" + USER);
    switchContextToUser(user);
    DeletableObjects objects =
        new DeletableObjects(
            CodeGenerator.generateUid(),
            CodeGenerator.generateUid(),
            CodeGenerator.generateUid(),
            CodeGenerator.generateUid());
    assertImported(
        "{\"trackedEntities\": [%s], \"enrollments\": [%s], \"events\": [%s]}"
            .formatted(
                trackedEntity(objects.trackedEntity(), ONLY_USER),
                enrollment(objects.enrollment(), objects.trackedEntity()),
                event(objects.event(), objects.enrollment())));
    assertImported(
        relationships(relationship(objects.relationship(), objects.trackedEntity(), TE)));
    return objects;
  }

  /** Deletes the objects one by one, so that each type is deleted directly and not by a cascade. */
  private void assertDeleted(DeletableObjects objects) {
    delete("relationships", "relationship", objects.relationship()).content(HttpStatus.OK);
    delete("events", "event", objects.event()).content(HttpStatus.OK);
    delete("enrollments", "enrollment", objects.enrollment()).content(HttpStatus.OK);
    delete("trackedEntities", "trackedEntity", objects.trackedEntity()).content(HttpStatus.OK);
  }

  private void grantManageAuthority() {
    grantAuthority(Authorities.F_MANAGE_TRACKER_GRANULAR_ACCESS);
  }

  private void grantAuthority(Authorities authority) {
    UserRole role = new UserRole();
    role.setName(authority.name());
    role.setAuthorities(new HashSet<>(List.of(authority.name())));
    manager.save(role);
    User managed = manager.get(User.class, USER);
    managed.getUserRoles().add(role);
    manager.update(managed);
    manager.flush();
    user = managed;
  }

  private void shareRelationshipType(String uid) {
    RelationshipType relationshipType = manager.get(RelationshipType.class, uid);
    relationshipType.getSharing().setPublicAccess("rwrw----");
    manager.update(relationshipType);
  }

  private static String uidOnly(String collection, String uidField, String uid) {
    return "{\"%s\": [{\"%s\": \"%s\"}]}".formatted(collection, uidField, uid);
  }

  private static String relationships(String relationship) {
    return "{\"relationships\": [%s]}".formatted(relationship);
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

  private static String singleEvent(String uid) {
    return """
        {
          "event": "%s",
          "program": "%s",
          "programStage": "%s",
          "orgUnit": "%s",
          "status": "ACTIVE",
          "occurredAt": "2021-03-01"
        }
        """
        .formatted(uid, EVENT_PROGRAM, EVENT_PROGRAM_STAGE, ORG_UNIT);
  }

  private static String relationship(String from, String to) {
    return relationship(CodeGenerator.generateUid(), from, to);
  }

  private static String relationship(String uid, String from, String to) {
    return relationship(uid, RELATIONSHIP_TYPE, from, "trackedEntity", to);
  }

  private static String relationshipToEnrollment(String uid, String enrollment) {
    return relationship(uid, TE_TO_ENROLLMENT_TYPE, OTHER_TE, "enrollment", enrollment);
  }

  private static String relationshipToEvent(String uid, String event) {
    return relationship(uid, TE_TO_EVENT_TYPE, OTHER_TE, "event", event);
  }

  private static String relationship(
      String uid, String type, String from, String toField, String to) {
    return """
        {
          "relationship": "%s",
          "relationshipType": "%s",
          "from": {"trackedEntity": {"trackedEntity": "%s"}},
          "to": {"%s": {"%s": "%s"}}
        }
        """
        .formatted(uid, type, from, toField, toField, to);
  }
}
