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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.tracker.imports.TrackerImportParams;
import org.hisp.dhis.tracker.imports.TrackerImportStrategy;
import org.hisp.dhis.tracker.imports.bundle.TrackerBundle;
import org.hisp.dhis.tracker.imports.bundle.TrackerBundleService;
import org.hisp.dhis.tracker.imports.domain.MetadataIdentifier;
import org.hisp.dhis.tracker.imports.domain.ReadPermission;
import org.hisp.dhis.tracker.imports.domain.TrackerObjects;
import org.hisp.dhis.tracker.model.TrackedEntity;
import org.hisp.dhis.user.CurrentUserUtil;
import org.hisp.dhis.webapi.controller.tracker.TestSetup;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

/** Tests that the import stores the {@code readPermission} of tracked entities. */
class TrackedEntityReadPermissionImportControllerTest
    extends PostgresControllerIntegrationTestBase {
  private static final String TE_TYPE = "ja8NY4PW7Xm";

  private static final String ORG_UNIT = "h4w96yEMlzO";

  /** Tracked entity of {@link #TE_TYPE} in {@link #ORG_UNIT}. */
  private static final String TE = "mHWCacsGYYn";

  private static final String SUPERUSER = "tTgjgobT1oS";

  private static final String READ_PERMISSION =
      """
      {"users": ["Z7870757a75", "Z7870757a75"], "userGroups": ["ruTop9IZjHu"]}
      """;

  @Autowired private TestSetup testSetup;

  @Autowired private DhisConfigurationProvider config;

  @Autowired private ObjectMapper jsonMapper;

  @Autowired private TrackerBundleService trackerBundleService;

  @BeforeEach
  void setUp() throws IOException {
    testSetup.importMetadata();
    injectSecurityContextUser(userService.getUser(SUPERUSER));
    testSetup.importTrackerData();
    manager.flush();
    manager.clear();
    enableGranularAccess();
  }

  @AfterEach
  void disableGranularAccess() {
    config.getProperties().remove(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED.getKey());
  }

  @Test
  void shouldStoreDeduplicatedTokensWhenCreatingTrackedEntityWithReadPermission() {
    String uid = CodeGenerator.generateUid();

    importTrackedEntity(uid, READ_PERMISSION);

    assertArrayEquals(new String[] {"u_Z7870757a75", "g_ruTop9IZjHu"}, getReadPermission(uid));
  }

  @Test
  void shouldKeepReadPermissionChangedDuringImportWhenUpdatingTrackedEntityWithoutIt() {
    setReadPermission(TE, "p");
    org.hisp.dhis.tracker.imports.domain.TrackedEntity payload =
        org.hisp.dhis.tracker.imports.domain.TrackedEntity.builder()
            .trackedEntity(UID.of(TE))
            .trackedEntityType(MetadataIdentifier.ofUid(TE_TYPE))
            .orgUnit(MetadataIdentifier.ofUid(ORG_UNIT))
            .inactive(true)
            .build();
    TrackerBundle bundle =
        trackerBundleService.create(
            new TrackerImportParams(),
            TrackerObjects.builder().trackedEntities(List.of(payload)).build(),
            CurrentUserUtil.getCurrentUserDetails());
    bundle.setStrategy(payload, TrackerImportStrategy.UPDATE);

    // another import changes the read permission after this one loaded it
    setReadPermission(TE, "u_Z7870757a75");
    trackerBundleService.commit(bundle);
    manager.clear();

    assertTrue(manager.get(TrackedEntity.class, TE).isInactive());
    assertArrayEquals(new String[] {"u_Z7870757a75"}, getReadPermission(TE));
  }

  @Test
  void shouldReplaceReadPermissionWhenUpdatingTrackedEntityWithIt() {
    importTrackedEntity(TE, READ_PERMISSION);

    importTrackedEntity(
        TE,
        """
        {"users": ["Z7870757a75"]}
        """);

    assertArrayEquals(new String[] {"u_Z7870757a75"}, getReadPermission(TE));
  }

  @Test
  void shouldStoreEmptyReadPermissionWhenUpdatingTrackedEntityWithEmptyLists() {
    importTrackedEntity(TE, READ_PERMISSION);

    importTrackedEntity(
        TE,
        """
        {"public": false, "users": [], "userGroups": []}
        """);

    assertArrayEquals(new String[0], getReadPermission(TE));
  }

  @Test
  void shouldStoreReadPermissionOfEachTrackedEntityWhenImportingSeveral() {
    String first = CodeGenerator.generateUid();
    String second = CodeGenerator.generateUid();
    String third = CodeGenerator.generateUid();

    importTrackedEntities(
        trackedEntity(first, "{\"users\": [\"Z7870757a75\"], \"userGroups\": [\"ruTop9IZjHu\"]}"),
        trackedEntity(second, null),
        trackedEntity(third, "{\"public\": true}"));

    assertArrayEquals(new String[] {"u_Z7870757a75", "g_ruTop9IZjHu"}, getReadPermission(first));
    assertArrayEquals(new String[0], getReadPermission(second));
    assertArrayEquals(new String[] {"p"}, getReadPermission(third));

    importTrackedEntities(
        trackedEntity(first, null),
        trackedEntity(second, "{\"userGroups\": [\"ruTop9IZjHu\"]}"),
        trackedEntity(third, "{}"));

    assertArrayEquals(new String[] {"u_Z7870757a75", "g_ruTop9IZjHu"}, getReadPermission(first));
    assertArrayEquals(new String[] {"g_ruTop9IZjHu"}, getReadPermission(second));
    assertArrayEquals(new String[0], getReadPermission(third));
  }

  @ParameterizedTest
  @ValueSource(strings = {"abc", ""})
  void shouldFailWhenReadPermissionHasInvalidUid(String uid) {
    String message =
        postTrackedEntities(trackedEntity(TE, "{\"users\": [\"%s\"]}".formatted(uid)))
            .error(HttpStatus.BAD_REQUEST)
            .getMessage();

    assertTrue(message.contains("UID must be an alphanumeric string"), message);
  }

  @Test
  void shouldFailWhenReadPermissionUserDoesNotExist() {
    String uid = CodeGenerator.generateUid();

    assertErrors(
        List.of("E1329"),
        postTrackedEntities(trackedEntity(uid, "{\"users\": [\"Z7870757a75\", \"unknownUid1\"]}")));

    assertNull(manager.get(TrackedEntity.class, uid));
  }

  @Test
  void shouldFailWhenReadPermissionUserGroupDoesNotExist() {
    importTrackedEntity(TE, READ_PERMISSION);

    // a user is not a user group
    assertErrors(
        List.of("E1330"),
        postTrackedEntities(trackedEntity(TE, "{\"userGroups\": [\"Z7870757a75\"]}")));

    assertArrayEquals(new String[] {"u_Z7870757a75", "g_ruTop9IZjHu"}, getReadPermission(TE));
  }

  @Test
  void shouldFailWhenReadPermissionHasNullUid() {
    assertErrors(
        List.of("E1329", "E1330"),
        postTrackedEntities(trackedEntity(TE, "{\"users\": [null], \"userGroups\": [null]}")));
  }

  @Test
  void shouldIgnoreReadPermissionWithWarningWhenCreatingAndGranularAccessIsDisabled() {
    disableGranularAccess();
    String uid = CodeGenerator.generateUid();

    assertWarnings(List.of("E1331"), trackedEntity(uid, READ_PERMISSION));

    assertArrayEquals(new String[0], getReadPermission(uid));
  }

  @Test
  void shouldKeepReadPermissionWithWarningWhenUpdatingAndGranularAccessIsDisabled() {
    importTrackedEntity(TE, READ_PERMISSION);
    disableGranularAccess();

    assertWarnings(List.of("E1331"), trackedEntity(TE, "{}"));

    assertArrayEquals(new String[] {"u_Z7870757a75", "g_ruTop9IZjHu"}, getReadPermission(TE));
  }

  @Test
  void shouldIgnoreUnknownUidsWhenGranularAccessIsDisabled() {
    disableGranularAccess();

    assertWarnings(
        List.of("E1331"),
        trackedEntity(
            TE, "{\"users\": [\"unknownUid1\", null], \"userGroups\": [\"unknownUid2\"]}"));

    assertArrayEquals(new String[0], getReadPermission(TE));
  }

  @Test
  void shouldNotWarnWhenTrackedEntityHasNoReadPermissionAndGranularAccessIsDisabled() {
    disableGranularAccess();

    assertWarnings(List.of(), trackedEntity(TE, null));
  }

  /** An async import stores the payload as JSON, which the import job then reads. */
  @Test
  void shouldKeepReadPermissionWhenTrackedEntityIsSerializedAndDeserialized()
      throws JsonProcessingException {
    ReadPermission readPermission =
        ReadPermission.builder()
            .publicAccess(true)
            .users(Set.of(UID.of("Z7870757a75")))
            .userGroups(Set.of(UID.of("ruTop9IZjHu")))
            .build();
    org.hisp.dhis.tracker.imports.domain.TrackedEntity trackedEntity =
        org.hisp.dhis.tracker.imports.domain.TrackedEntity.builder()
            .trackedEntity(UID.of(TE))
            .readPermission(readPermission)
            .build();

    String json = jsonMapper.writeValueAsString(trackedEntity);

    assertTrue(json.contains("\"public\":true"), json);
    assertEquals(
        readPermission,
        jsonMapper
            .readValue(json, org.hisp.dhis.tracker.imports.domain.TrackedEntity.class)
            .getReadPermission());
  }

  private void importTrackedEntity(String uid, String readPermission) {
    importTrackedEntities(trackedEntity(uid, readPermission));
  }

  private void importTrackedEntities(String... trackedEntities) {
    postTrackedEntities(trackedEntities).content(HttpStatus.OK);
    manager.clear();
  }

  private HttpResponse postTrackedEntities(String... trackedEntities) {
    return POST(
        "/tracker?async=false",
        "{\"trackedEntities\": [%s]}".formatted(String.join(",", trackedEntities)));
  }

  private void enableGranularAccess() {
    config
        .getProperties()
        .setProperty(ConfigurationKey.TRACKER_GRANULAR_ACCESS_ENABLED.getKey(), "on");
  }

  /** Imports the tracked entity and asserts the import succeeds with the given warnings. */
  private void assertWarnings(List<String> expected, String trackedEntity) {
    List<String> warningCodes =
        POST(
                "/tracker?async=false&reportMode=WARNINGS",
                "{\"trackedEntities\": [%s]}".formatted(trackedEntity))
            .content(HttpStatus.OK)
            .getObject("validationReport")
            .getList("warningReports", JsonObject.class)
            .stream()
            .map(warning -> warning.getString("warningCode").string())
            .toList();
    assertEquals(expected, warningCodes);
    manager.clear();
  }

  private void assertErrors(List<String> expected, HttpResponse response) {
    List<String> errorCodes =
        response
            .content(HttpStatus.CONFLICT)
            .getObject("validationReport")
            .getList("errorReports", JsonObject.class)
            .stream()
            .map(error -> error.getString("errorCode").string())
            .sorted()
            .toList();
    assertEquals(expected, errorCodes);
    manager.clear();
  }

  private static String trackedEntity(String uid, String readPermission) {
    String readPermissionField =
        readPermission == null ? "" : ", \"readPermission\": " + readPermission;
    return """
        {
          "trackedEntity": "%s",
          "trackedEntityType": "%s",
          "orgUnit": "%s"%s
        }
        """
        .formatted(uid, TE_TYPE, ORG_UNIT, readPermissionField);
  }

  private void setReadPermission(String uid, String... tokens) {
    TrackedEntity trackedEntity = manager.get(TrackedEntity.class, uid);
    trackedEntity.setReadPermission(tokens);
    manager.update(trackedEntity);
    manager.flush();
    manager.clear();
  }

  private String[] getReadPermission(String uid) {
    return manager.get(TrackedEntity.class, uid).getReadPermission();
  }
}
