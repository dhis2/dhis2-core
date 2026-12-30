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
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.security.acl.AccessStringHelper;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonErrorReport;
import org.hisp.dhis.test.webapi.json.domain.JsonIdentifiableObject;
import org.hisp.dhis.test.webapi.json.domain.JsonWebMessage;
import org.hisp.dhis.user.sharing.Sharing;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author viet@dhis2.org
 */
@Transactional
class BulkPatchSharingControllerTest extends H2ControllerIntegrationTestBase {

  @Autowired private ObjectMapper jsonMapper;

  private String userAId = "NOOF56dveaZ";

  private String userBId = "Kh68cDMwZsg";

  private String userCId;

  private String deAId = "fbfJHSPpUQD";

  private String deBId = "cYeuwXTCPkU";

  private String dsIdA = "em8Bg4LCr5k";

  @Test
  void testApplyPatchOk() throws IOException {
    assertStatus(HttpStatus.CREATED, POST("/users", createUser("usera", userAId)));
    assertStatus(HttpStatus.CREATED, POST("/users", createUser("userb", userBId)));
    userCId = assertStatus(HttpStatus.CREATED, POST("/users", createUser("userc")));
    assertStatus(
        HttpStatus.CREATED,
        POST(
            "/dataElements",
            jsonMapper.writeValueAsString(createDataElement('A', deAId, userCId))));
    assertStatus(
        HttpStatus.CREATED,
        POST(
            "/dataElements",
            jsonMapper.writeValueAsString(createDataElement('B', deBId, userCId))));
    assertStatus(
        HttpStatus.OK, PATCH("/dataElements/sharing", Path.of("patch/bulk_sharing_patch.json")));
    JsonIdentifiableObject saveDeA =
        GET("/dataElements/{uid}", deAId).content(HttpStatus.OK).as(JsonIdentifiableObject.class);
    JsonIdentifiableObject saveDeB =
        GET("/dataElements/{uid}", deBId).content(HttpStatus.OK).as(JsonIdentifiableObject.class);
    assertEquals(2, saveDeA.getSharing().getUsers().size());
    assertEquals(2, saveDeB.getSharing().getUsers().size());
  }

  /**
   * Payload contains two DataElements but only one exists in database.
   *
   * @throws IOException
   */
  @Test
  void testApplyPatchWithInvalidUid() throws IOException {
    assertStatus(HttpStatus.CREATED, POST("/users", createUser("usera", userAId)));
    assertStatus(HttpStatus.CREATED, POST("/users", createUser("userb", userBId)));
    userCId = assertStatus(HttpStatus.CREATED, POST("/users", createUser("userc")));
    assertStatus(
        HttpStatus.CREATED,
        POST("/dataElements", toJsonString(createDataElement('B', deBId, userCId))));
    HttpResponse response =
        PATCH("/dataElements/sharing", Path.of("patch/bulk_sharing_patch.json"));
    assertEquals(HttpStatus.CONFLICT, response.status());
    assertEquals(
        "Invalid UID `" + deAId + "` for property `dataElement`", getFirstErrorMessage(response));
    JsonIdentifiableObject savedDeB =
        GET("/dataElements/{uid}", deBId).content(HttpStatus.OK).as(JsonIdentifiableObject.class);
    assertEquals(2, savedDeB.getSharing().getUsers().size());
    assertNotNull(savedDeB.getSharing().getUsers().get(userAId));
    assertNotNull(savedDeB.getSharing().getUsers().get(userBId));
  }

  /**
   * Payload contains two DataElements but only one exists in database. Atomic = true so no sharing
   * settings will be saved.
   *
   * @throws IOException
   */
  @Test
  void testApplyPatchWithInvalidUidAtomic() throws IOException {
    assertStatus(HttpStatus.CREATED, POST("/users", createUser("usera", userAId)));
    assertStatus(HttpStatus.CREATED, POST("/users", createUser("userb", userBId)));
    userCId = assertStatus(HttpStatus.CREATED, POST("/users", createUser("userc")));
    assertStatus(
        HttpStatus.CREATED,
        POST(
            "/dataElements",
            jsonMapper.writeValueAsString(createDataElement('B', deBId, userCId))));
    HttpResponse response =
        PATCH("/dataElements/sharing?atomic=true", Path.of("patch/bulk_sharing_patch.json"));
    assertEquals(HttpStatus.CONFLICT, response.status());
    assertEquals(
        "Invalid UID `" + deAId + "` for property `dataElement`", getFirstErrorMessage(response));
    JsonIdentifiableObject savedDeB =
        GET("/dataElements/{uid}", deBId).content(HttpStatus.OK).as(JsonIdentifiableObject.class);
    assertEquals(0, savedDeB.getSharing().getUsers().size());
  }

  @Test
  void testApplyPatches() throws IOException {
    assertStatus(HttpStatus.CREATED, POST("/users", createUser("usera", userAId)));
    assertStatus(HttpStatus.CREATED, POST("/users", createUser("userb", userBId)));
    userCId = assertStatus(HttpStatus.CREATED, POST("/users", createUser("userc")));
    assertStatus(
        HttpStatus.CREATED,
        POST("/dataSets", jsonMapper.writeValueAsString(createDataSet('A', dsIdA, userCId))));
    assertStatus(
        HttpStatus.CREATED,
        POST(
            "/dataElements",
            jsonMapper.writeValueAsString(createDataElement('A', deAId, userCId))));
    assertStatus(
        HttpStatus.CREATED,
        POST(
            "/dataElements",
            jsonMapper.writeValueAsString(createDataElement('B', deBId, userCId))));
    assertStatus(
        HttpStatus.OK, PATCH("/metadata/sharing", Path.of("patch/bulk_sharing_patches.json")));
    JsonIdentifiableObject savedDeA =
        GET("/dataElements/{uid}", deAId).content(HttpStatus.OK).as(JsonIdentifiableObject.class);
    JsonIdentifiableObject savedDeB =
        GET("/dataElements/{uid}", deBId).content(HttpStatus.OK).as(JsonIdentifiableObject.class);
    JsonIdentifiableObject savedDsA =
        GET("/dataSets/{uid}", dsIdA).content(HttpStatus.OK).as(JsonIdentifiableObject.class);
    assertEquals(2, savedDeA.getSharing().getUsers().size());
    assertEquals(2, savedDeB.getSharing().getUsers().size());
    assertEquals(2, savedDsA.getSharing().getUsers().size());
    assertNotNull(savedDeA.getSharing().getUsers().get(userAId));
    assertNotNull(savedDeB.getSharing().getUsers().get(userAId));
    assertNotNull(savedDsA.getSharing().getUsers().get(userAId));
    assertNotNull(savedDeA.getSharing().getUsers().get(userBId));
    assertNotNull(savedDeB.getSharing().getUsers().get(userBId));
    assertNotNull(savedDsA.getSharing().getUsers().get(userBId));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/metadata/sharing", "/metadata/sharing?atomic=true"})
  void testApplyPatchesSavesAllValidChanges(String url) throws IOException {
    createUsers();
    postDataElement('A', deAId);
    postDataElement('B', deBId);
    postDataSet('A', dsIdA);

    HttpResponse response = patchInNewSession(url, "patch/bulk_sharing_patches.json");

    assertEquals(HttpStatus.OK, response.status());
    assertEquals(patchedUsers(), getStoredUsers("dataElements", deAId));
    assertEquals(patchedUsers(), getStoredUsers("dataElements", deBId));
    assertEquals(patchedUsers(), getStoredUsers("dataSets", dsIdA));
  }

  /** Payload contains two DataElements and one DataSet but DataElement A does not exist. */
  @Test
  void testApplyPatchesWithInvalidUid() throws IOException {
    createUsers();
    postDataElement('B', deBId);
    postDataSet('A', dsIdA);

    HttpResponse response =
        patchInNewSession("/metadata/sharing", "patch/bulk_sharing_patches.json");

    assertInvalidUid(deAId, response);
    assertEquals(patchedUsers(), getStoredUsers("dataElements", deBId));
    assertEquals(patchedUsers(), getStoredUsers("dataSets", dsIdA));
  }

  /**
   * Payload contains two DataElements and one DataSet but DataElement A does not exist. Atomic =
   * true so no sharing settings will be saved.
   */
  @Test
  void testApplyPatchesWithInvalidUidAtomic() throws IOException {
    createUsers();
    postDataElement('B', deBId);
    postDataSet('A', dsIdA);

    HttpResponse response =
        patchInNewSession("/metadata/sharing?atomic=true", "patch/bulk_sharing_patches.json");

    assertInvalidUid(deAId, response);
    assertEquals(Map.of(), getStoredUsers("dataElements", deBId));
    assertEquals(Map.of(), getStoredUsers("dataSets", dsIdA));
  }

  @Test
  void testApplyPatchesInvalidClass() {
    HttpResponse response =
        PATCH("/metadata/sharing", Path.of("patch/bulk_sharing_patches_invalid_class.json"));
    assertEquals(HttpStatus.CONFLICT, response.status());
    assertEquals(
        "Sharing is not enabled for this object `organisationUnit`",
        getFirstErrorMessage(response));
  }

  private void createUsers() {
    assertStatus(HttpStatus.CREATED, POST("/users", createUser("usera", userAId)));
    assertStatus(HttpStatus.CREATED, POST("/users", createUser("userb", userBId)));
    userCId = assertStatus(HttpStatus.CREATED, POST("/users", createUser("userc")));
  }

  private void postDataElement(char uniqueChar, String uid) throws IOException {
    assertStatus(
        HttpStatus.CREATED,
        POST("/dataElements", toJsonString(createDataElement(uniqueChar, uid, userCId))));
  }

  private void postDataSet(char uniqueChar, String uid) throws IOException {
    assertStatus(
        HttpStatus.CREATED,
        POST("/dataSets", toJsonString(createDataSet(uniqueChar, uid, userCId))));
  }

  /** Clears the session before and after the request, so that a later GET reads the database. */
  private HttpResponse patchInNewSession(String url, String payload) {
    startNewRequestSession();
    HttpResponse response = PATCH(url, Path.of(payload));
    startNewRequestSession();
    return response;
  }

  /** User IDs and access strings which the payload sets on every object. */
  private Map<String, String> patchedUsers() {
    return Map.of(userAId, "rw------", userBId, "rw------");
  }

  private Map<String, String> getStoredUsers(String type, String uid) {
    return GET("/" + type + "/{uid}?fields=sharing", uid)
        .content(HttpStatus.OK)
        .as(JsonIdentifiableObject.class)
        .getSharing()
        .getUsers()
        .toMap(user -> user.getString("access").string());
  }

  private void assertInvalidUid(String uid, HttpResponse response) {
    assertEquals(HttpStatus.CONFLICT, response.status());
    JsonErrorReport error =
        response.error().as(JsonWebMessage.class).findErrorReport(ErrorCode.E4014);
    assertEquals(List.of(uid, "dataElement"), error.getErrorProperties());
  }

  private String toJsonString(Object object) throws JsonProcessingException {
    return jsonMapper.writeValueAsString(object);
  }

  private String getFirstErrorMessage(HttpResponse response) {
    return response
        .error()
        .getString("response.typeReports[0].objectReports[0].errorReports[0].message")
        .string();
  }

  private DataSet createDataSet(char uniqueChar, String uid, String owner) {
    DataSet dataSet = createDataSet(uniqueChar);
    dataSet.setUid(uid);
    dataSet.setSharing(
        Sharing.builder().publicAccess(AccessStringHelper.DEFAULT).owner(owner).build());
    return dataSet;
  }

  private DataElement createDataElement(char uniqueChar, String uid, String owner) {
    DataElement de = createDataElement(uniqueChar);
    de.setUid(uid);
    de.setSharing(Sharing.builder().owner(owner).publicAccess(AccessStringHelper.DEFAULT).build());
    return de;
  }

  private String createUser(String name, String uid) {
    return "{'name': '"
        + name
        + "', 'id': '"
        + uid
        + "', 'firstName':'"
        + name
        + "', 'surname': '"
        + name
        + "', 'username':'"
        + name
        + "', 'userRoles': [{'id': 'yrB6vc5Ip3r'}]}";
  }

  private String createUser(String name) {
    return "{'name': '"
        + name
        + "', 'firstName':'"
        + name
        + "', 'surname': '"
        + name
        + "', 'username':'"
        + name
        + "', 'userRoles': [{'id': 'yrB6vc5Ip3r'}]}";
  }
}
