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

import static java.util.stream.Collectors.toSet;
import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.hisp.dhis.jsontree.JsonSelector.AT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.dxf2.metadata.objectbundle.hooks.IdentifiableObjectBundleHook;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonNodeType;
import org.hisp.dhis.sharing.AccessObject;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonErrorReport;
import org.hisp.dhis.test.webapi.json.domain.JsonWebMessage;
import org.hisp.dhis.user.sharing.Sharing;
import org.hisp.dhis.user.sharing.UserAccess;
import org.hisp.dhis.user.sharing.UserGroupAccess;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Tests that an object can be saved when a user or user group it is shared with was deleted.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
class SharingMissingReferenceControllerTest extends PostgresControllerIntegrationTestBase {

  private static final String MISSING = "QaMissing01";

  private static final String MISSING_ENTRY =
      "'QaMissing01':{'id':'QaMissing01','access':'rw------'}";

  @Autowired private JdbcTemplate jdbcTemplate;

  private String deletedUser;
  private String keptUser;
  private String deletedGroup;
  private String keptGroup;
  private String dataSetId;

  @BeforeEach
  void setUp() {
    deletedUser = createAndAddUser("deleted").getUid();
    keptUser = createAndAddUser("kept").getUid();
    deletedGroup = assertStatus(HttpStatus.CREATED, POST("/userGroups", "{'name':'deleted'}"));
    keptGroup = assertStatus(HttpStatus.CREATED, POST("/userGroups", "{'name':'kept'}"));
    dataSetId = assertStatus(HttpStatus.CREATED, POST("/dataSets", dataSet("DS", "")));
  }

  @ParameterizedTest(name = "{0} deleted with {1}, saved with {2}")
  @CsvSource({
    "users,endpoint,PUT",
    "users,endpoint,PATCH",
    "users,endpoint,IMPORT",
    "users,endpoint,IMPORT_BY_CODE",
    "users,import,PUT",
    "users,import,PATCH",
    "users,import,IMPORT",
    "users,import,IMPORT_BY_CODE",
    "userGroups,import,PUT",
    "userGroups,import,PATCH",
    "userGroups,import,IMPORT",
    "userGroups,import,IMPORT_BY_CODE",
    "users,import,IMPORT_UNVALIDATED",
    "userGroups,import,IMPORT_UNVALIDATED"
  })
  @DisplayName("Saving removes a user or user group that was deleted")
  void testSave_DeletedReference(String type, String deletedWith, String savedWith) {
    String owner = getStored().getSharing().getOwner();
    delete(type, deletedWith);

    // the full payload is as a client has it that read the object before the delete
    assertStatus(
        HttpStatus.OK,
        switch (savedWith) {
          case "PUT" -> PUT("/dataSets/" + dataSetId, dataSet("DS2", ""));
          case "PATCH" -> PATCH("/dataSets/" + dataSetId, rename("DS2"));
          case "IMPORT" -> importDataSet("", dataSet("DS2", ""));
          case "IMPORT_BY_CODE" -> importDataSet("?identifier=CODE", dataSet("DS2", ""));
          default -> importDataSet("?skipValidation=true", dataSet("DS2", ""));
        });

    DataSet stored = getStored();
    Sharing sharing = stored.getSharing();
    assertEquals("DS2", stored.getName());
    if ("users".equals(type)) {
      assertShared(Set.of(keptUser), Set.of(keptGroup, deletedGroup));
    } else {
      assertShared(Set.of(keptUser, deletedUser), Set.of(keptGroup));
    }
    assertEquals("r-------", sharing.getUsers().get(keptUser).getAccess());
    assertEquals("r-------", sharing.getUserGroups().get(keptGroup).getAccess());
    assertEquals("rw------", sharing.getPublicAccess());
    assertEquals(owner, sharing.getOwner());
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("Saving without sharing keeps a user or user group that was deleted")
  void testSave_SkipSharing(String type) {
    delete(type, "import");

    assertStatus(
        HttpStatus.OK, PATCH("/dataSets/" + dataSetId + "?skipSharing=true", rename("DS2")));

    assertEquals("DS2", getStored().getName());
    assertSharedUnchanged();
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("A validate-only import accepts a deleted user or user group and keeps it")
  void testImport_ValidateOnly(String type) {
    delete(type, "import");

    assertStatus(HttpStatus.OK, importDataSet("?importMode=VALIDATE", dataSet("DS2", "")));

    assertEquals("DS", getStored().getName());
    assertSharedUnchanged();
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("A missing user or user group that is new in the sharing of an object is rejected")
  void testSave_NewMissingReference(String type) {
    // a deleted reference must not make other missing references acceptable
    delete(type, "import");

    assertMissing(MISSING, PATCH("/dataSets/" + dataSetId, "[" + addMissing(type) + "]"));
    assertSharedUnchanged();
  }

  @ParameterizedTest
  @CsvSource({"users,VALIDATE", "users,COMMIT", "userGroups,VALIDATE", "userGroups,COMMIT"})
  @DisplayName("A new missing reference is rejected when the code used as identifier changes too")
  void testSave_NewMissingReferenceAndNewCode(String type, String importMode) {
    assertMissing(
        MISSING,
        PATCH(
            "/dataSets/" + dataSetId + "?identifier=CODE&importMode=" + importMode,
            "[{'op':'replace','path':'/code','value':'NEW'}," + addMissing(type) + "]"));
    assertSharedUnchanged();
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("An entry that has the ID of a deleted reference under another key is rejected")
  void testSave_KeyOfOtherReference(String type) {
    delete(type, "import");
    boolean isUser = "users".equals(type);
    String kept = isUser ? keptUser : keptGroup;
    String deleted = isUser ? deletedUser : deletedGroup;

    assertMissing(
        deleted,
        PATCH(
            "/dataSets/" + dataSetId,
            "[{'op':'replace','path':'/sharing/%s/%s/id','value':'%s'}]"
                .formatted(type, kept, deleted)));
    assertSharedUnchanged();
  }

  @Test
  @DisplayName("A user group that the same import creates again is kept")
  void testImport_CreatesDeletedGroup() {
    delete("userGroups", "import");

    assertStatus(HttpStatus.OK, importDataSetAndGroup("UID"));
    assertSharedUnchanged();
  }

  @Test
  @DisplayName("A user group that the same import creates by code is not removed silently")
  void testImport_CreatesDeletedGroupByCode() {
    delete("userGroups", "import");

    assertMissing(deletedGroup, importDataSetAndGroup("CODE"));
    assertSharedUnchanged();
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("A deleted reference does not hide a new missing reference in the same payload")
  void testImport_DeletedAndNewMissingReference(String type) {
    delete(type, "import");

    assertMissing(MISSING, importDataSet("", dataSet("DS2", type)));
    assertEquals("DS", getStored().getName());
    assertSharedUnchanged();
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("A user without access to the object sees no difference for a deleted reference")
  void testImport_DeletedReferenceWithoutAccess(String type) {
    assertStatus(
        HttpStatus.OK,
        PATCH(
            "/dataSets/" + dataSetId,
            "[{'op':'replace','path':'/sharing/public','value':'--------'}]"));
    delete(type, "import");
    switchToNewUser("importer", "F_METADATA_IMPORT", "F_DATASET_PUBLIC_ADD");
    assertStatus(HttpStatus.NOT_FOUND, GET("/dataSets/{id}", dataSetId));

    assertMissing(
        Set.of("users".equals(type) ? deletedUser : deletedGroup, MISSING),
        importDataSet("", dataSet("DS2", type)));
    assertSharedUnchanged();
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("An import that can only create objects does not accept a deleted reference")
  void testImport_DeletedReferenceCreateOnly(String type) {
    delete(type, "import");

    assertMissing(
        Set.of("users".equals(type) ? deletedUser : deletedGroup, MISSING),
        importDataSet("?importStrategy=CREATE", dataSet("DS2", type)));
    assertSharedUnchanged();
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("A deleted reference is reported when the update of a user role is refused")
  void testSave_DeletedReferenceOfRefusedUserRole(String type) {
    String deleted = "users".equals(type) ? deletedUser : deletedGroup;
    String roleId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/userRoles",
                """
                {'name':'other','authorities':['F_PERFORM_MAINTENANCE'],'sharing':{'public':'rw------',
                '%1$s':{'%2$s':{'id':'%2$s','access':'rw------'}}}}"""
                    .formatted(type, deleted)));
    delete(type, "import", "userrole", roleId);
    switchToNewUser("roleadmin", "F_USERROLE_PUBLIC_ADD");

    HttpResponse response = PATCH("/userRoles/" + roleId, rename("renamed"));
    assertNotNull(
        response
            .content(HttpStatus.CONFLICT)
            .as(JsonWebMessage.class)
            .findErrorReport(ErrorCode.E3003));
    assertMissing(deleted, response);
  }

  @ParameterizedTest
  @CsvSource({"VALIDATE,''", "COMMIT,users"})
  @DisplayName("An import that is not committed does not write to an object without sharing")
  void testImport_ObjectWithoutSharing(String importMode, String missingType) {
    jdbcTemplate.update("update dataset set sharing = null where uid = ?", dataSetId);
    assertStatus(HttpStatus.OK, POST("/maintenance?cacheClear=true"));
    manager.clear();

    HttpStatus status =
        importDataSet("?importMode=" + importMode, dataSet("DS2", missingType)).status();

    assertEquals(missingType.isEmpty() ? HttpStatus.OK : HttpStatus.CONFLICT, status);
    assertEquals(
        1,
        jdbcTemplate.queryForObject(
            "select count(*) from dataset where uid = ? and sharing is null",
            Integer.class,
            dataSetId));
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("A new object that is shared with a missing user or user group is rejected")
  void testCreate_MissingReference(String type) {
    assertMissing(
        MISSING,
        importDataSet(
            "",
            """
            {'name':'New','shortName':'New','periodType':'Monthly',
            'sharing':{'public':'rw------','%1$s':{'%2$s':{'id':'%2$s','access':'rw------'}}}}"""
                .formatted(type, MISSING)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("The log has the number of removed references and only names valid UIDs")
  void testSave_LogsRemovedReferences(String type) {
    String deleted = "users".equals(type) ? deletedUser : deletedGroup;
    delete(type, "import");
    addStoredEntry(type, "notAUid");

    List<String> messages =
        captureLog(() -> PATCH("/dataSets/" + dataSetId, rename("DS2")).content(HttpStatus.OK));

    assertEquals(
        List.of(
            "INFO Removed 2 deleted users or user groups from the sharing of DataSet %s: [%s]"
                .formatted(dataSetId, deleted)),
        messages);
    assertShared(
        "users".equals(type) ? Set.of(keptUser) : Set.of(keptUser, deletedUser),
        "users".equals(type) ? Set.of(keptGroup, deletedGroup) : Set.of(keptGroup));
  }

  @Test
  @DisplayName("Saving keeps a user group that the current user cannot read")
  void testSave_UnreadableUserGroup() {
    assertStatus(
        HttpStatus.OK,
        PATCH(
            "/userGroups/" + keptGroup,
            "[{'op':'replace','path':'/sharing/public','value':'--------'}]"));
    switchToNewUser("editor", "F_DATASET_PUBLIC_ADD");
    assertStatus(HttpStatus.NOT_FOUND, GET("/userGroups/{id}", keptGroup));

    assertStatus(HttpStatus.OK, PATCH("/dataSets/" + dataSetId, rename("DS2")));

    assertEquals("DS2", getStored().getName());
    assertSharedUnchanged();
  }

  /** Puts the sharing back after the delete, as in a database from before deletes cleaned it. */
  private void delete(String type, String deletedWith) {
    delete(type, deletedWith, "dataset", dataSetId);
  }

  private void delete(String type, String deletedWith, String table, String objectId) {
    Object sharing =
        jdbcTemplate.queryForObject(
            "select sharing from %s where uid = ?".formatted(table), Object.class, objectId);
    String id = "users".equals(type) ? deletedUser : deletedGroup;
    assertStatus(
        HttpStatus.OK,
        "endpoint".equals(deletedWith)
            ? DELETE("/" + type + "/" + id)
            : POST("/metadata?importStrategy=DELETE", "{'%s':[{'id':'%s'}]}".formatted(type, id)));
    jdbcTemplate.update(
        "update %s set sharing = ? where uid = ?".formatted(table), sharing, objectId);
    assertStatus(HttpStatus.OK, POST("/maintenance?cacheClear=true"));
  }

  private void addStoredEntry(String type, String key) {
    DataSet dataSet = getStored();
    if ("users".equals(type)) {
      dataSet.getSharing().addUserAccess(new UserAccess("r-------", key));
    } else {
      dataSet.getSharing().addUserGroupAccess(new UserGroupAccess("r-------", key));
    }
    manager.updateNoAcl(dataSet);
  }

  private static List<String> captureLog(Runnable action) {
    List<String> messages = new ArrayList<>();
    AbstractAppender appender =
        new AbstractAppender("capture", null, null, true, Property.EMPTY_ARRAY) {
          @Override
          public void append(LogEvent event) {
            messages.add(event.getLevel() + " " + event.getMessage().getFormattedMessage());
          }
        };
    appender.start();
    Logger logger = (Logger) LogManager.getLogger(IdentifiableObjectBundleHook.class);
    Level previous = logger.getLevel();
    logger.addAppender(appender);
    logger.setLevel(Level.INFO);
    try {
      action.run();
    } finally {
      logger.removeAppender(appender);
      logger.setLevel(previous);
      appender.stop();
    }
    return messages;
  }

  private HttpResponse importDataSet(String params, String dataSet) {
    return POST("/metadata" + params, "{'dataSets':[" + dataSet + "]}");
  }

  private HttpResponse importDataSetAndGroup(String identifier) {
    return POST(
        "/metadata?identifier=" + identifier,
        "{'userGroups':[{'id':'%s','code':'GROUP','name':'again'}],'dataSets':[%s]}"
            .formatted(deletedGroup, dataSet("DS2", "")));
  }

  private static void assertMissing(String uid, HttpResponse response) {
    assertMissing(Set.of(uid), response);
  }

  /** The given UIDs must be the only ones that are reported as invalid references. */
  private static void assertMissing(Set<String> uids, HttpResponse response) {
    JsonWebMessage message = response.content(HttpStatus.CONFLICT).as(JsonWebMessage.class);
    Set<String> references = new HashSet<>();
    message.query(
        AT.find(
            JsonNodeType.OBJECT,
            node -> node.as(JsonErrorReport.class).getErrorCode() == ErrorCode.E5002),
        error -> references.add(error.as(JsonErrorReport.class).getErrorProperties().get(0)));
    // a reference is named like: first last [uid] (User)
    assertEquals(
        uids,
        references.stream()
            .map(name -> name.substring(name.indexOf('[') + 1, name.indexOf(']')))
            .collect(toSet()),
        message.toJson());
  }

  private void assertSharedUnchanged() {
    assertShared(Set.of(keptUser, deletedUser), Set.of(keptGroup, deletedGroup));
  }

  /** Reads the entity, as the API cannot show the sharing with a deleted user group. */
  private void assertShared(Set<String> users, Set<String> userGroups) {
    Sharing sharing = getStored().getSharing();
    assertEntries(users, sharing.getUsers());
    assertEntries(userGroups, sharing.getUserGroups());
  }

  private static void assertEntries(Set<String> uids, Map<String, ? extends AccessObject> entries) {
    assertEquals(uids, entries.keySet());
    entries.forEach((uid, access) -> assertEquals(uid, access.getId()));
  }

  private DataSet getStored() {
    return manager.getNoAcl(DataSet.class, dataSetId);
  }

  /** The data set of the test, when set with a missing reference of the given type. */
  private String dataSet(String name, String missingType) {
    return """
    {%7$s'code':'DS','name':'%1$s','shortName':'DS','periodType':'Monthly','sharing':{'public':'rw------',
    'users':{%5$s'%2$s':{'id':'%2$s','access':'rw------'},'%3$s':{'id':'%3$s','access':'r-------'}},
    'userGroups':{%6$s'%4$s':{'id':'%4$s','access':'rw------'},'%8$s':{'id':'%8$s','access':'r-------'}}}}"""
        .formatted(
            name,
            deletedUser,
            keptUser,
            deletedGroup,
            "users".equals(missingType) ? MISSING_ENTRY + "," : "",
            "userGroups".equals(missingType) ? MISSING_ENTRY + "," : "",
            dataSetId == null ? "" : "'id':'" + dataSetId + "',",
            keptGroup);
  }

  private static String addMissing(String type) {
    return "{'op':'add','path':'/sharing/%1$s/%2$s','value':{'id':'%2$s','access':'rw------'}}"
        .formatted(type, MISSING);
  }

  private static String rename(String name) {
    return "[{'op':'replace','path':'/name','value':'%s'}]".formatted(name);
  }
}
