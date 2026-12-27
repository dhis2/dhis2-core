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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mockStatic;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.stream.Stream;
import org.hisp.dhis.common.ValueType;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.fileresource.DefaultFileResourceService;
import org.hisp.dhis.fileresource.FileResource;
import org.hisp.dhis.fileresource.FileResourceCleanUpJob;
import org.hisp.dhis.fileresource.FileResourceDomain;
import org.hisp.dhis.fileresource.FileResourceStore;
import org.hisp.dhis.http.HttpClientAdapter.HttpResponse;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.scheduling.JobProgress;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonError;
import org.hisp.dhis.test.webapi.json.domain.JsonErrorReport;
import org.hisp.dhis.test.webapi.json.domain.JsonImportSummary;
import org.hisp.dhis.test.webapi.json.domain.JsonTypeReport;
import org.joda.time.DateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.MockedStatic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Transactional;

/**
 * DHIS2-22739: a file resource referenced by a metadata attribute value of type {@code
 * FILE_RESOURCE} or {@code IMAGE} is not assigned, so {@link FileResourceCleanUpJob} must keep it
 * for as long as a value references it.
 *
 * <p>The flow mirrors the Metadata Management App: upload to {@code POST /api/fileResources} with
 * domain {@code DOCUMENT}, then save the object through the metadata API.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Transactional
class FileResourceAttributeValueCleanUpTest extends PostgresControllerIntegrationTestBase {

  private static final String MISSING_FILE_RESOURCE = "abcdefghijk";

  /** An IMAGE value as old data can hold it: saved before IMAGE values were validated. */
  private static final String LEGACY_IMAGE_VALUE = "https://example.org/logo.png";

  /** The ways a metadata object is saved again. */
  enum SavePath {
    PUT,
    PATCH,
    METADATA
  }

  @Autowired private FileResourceCleanUpJob cleanUpJob;

  @Autowired private FileResourceStore fileResourceStore;

  @ParameterizedTest
  @EnumSource(
      value = ValueType.class,
      names = {"FILE_RESOURCE", "IMAGE"})
  @DisplayName("A file resource used as an attribute value survives the clean-up job")
  void fileResourceUsedAsAttributeValueIsNotDeleted(ValueType valueType) throws IOException {
    String attributeId = createAttribute(valueType, "dataElementAttribute");
    String referencedFile = upload(valueType);
    String unreferencedFile = upload(valueType);
    String dataElementId = createDataElement("DE", attributeId, referencedFile);

    assertEquals(
        referencedFile,
        GET("/dataElements/{id}?fields=attributeValues[value]", dataElementId)
            .content()
            .getArray("attributeValues")
            .getObject(0)
            .getString("value")
            .string(),
        "precondition: the attribute value holds the file resource id");

    runCleanUpJobPastGracePeriod();

    assertNull(
        fileResourceStore.getByUid(unreferencedFile),
        "control: the job ran and deleted an unreferenced DOCUMENT upload");
    FileResource kept = fileResourceStore.getByUid(referencedFile);
    assertNotNull(kept, "file resource referenced by the attribute value was deleted");
    assertFalse(kept.isAssigned(), "an attribute value reference does not change the flag");
  }

  @ParameterizedTest
  @EnumSource(
      value = ValueType.class,
      names = {"FILE_RESOURCE", "IMAGE"})
  @DisplayName("An attribute value must point at an existing file resource")
  void attributeValueOfMissingFileResourceIsRejected(ValueType valueType) {
    String attributeId = createAttribute(valueType, "dataElementAttribute");

    HttpResponse response =
        POST("/dataElements", dataElementJson("DE", attributeId, MISSING_FILE_RESOURCE));

    assertEquals(
        List.of(ErrorCode.E6019),
        errorCodes(response.content(HttpStatus.CONFLICT).as(JsonError.class).getTypeReport()));
  }

  @ParameterizedTest
  @EnumSource(
      value = ValueType.class,
      names = {"FILE_RESOURCE", "IMAGE"})
  @DisplayName("A replaced file resource is deleted once the grace period has passed")
  void replacedFileResourceIsDeletedAfterGracePeriod(ValueType valueType) throws IOException {
    String attributeId = createAttribute(valueType, "dataElementAttribute");
    String oldFile = upload(valueType);
    String newFile = upload(valueType);
    String dataElementId = createDataElement("DE", attributeId, oldFile);

    assertStatus(
        HttpStatus.OK,
        PUT("/dataElements/" + dataElementId, dataElementJson("DE", attributeId, newFile)));

    runCleanUpJobWithinGracePeriod();
    assertNotNull(fileResourceStore.getByUid(oldFile), "deleted before the grace period passed");

    runCleanUpJobPastGracePeriod();
    assertNull(fileResourceStore.getByUid(oldFile), "the replaced file resource was kept");
    assertNotNull(fileResourceStore.getByUid(newFile), "the new file resource was deleted");
  }

  @ParameterizedTest
  @EnumSource(
      value = ValueType.class,
      names = {"FILE_RESOURCE", "IMAGE"})
  @DisplayName(
      "A file resource whose attribute value was removed is deleted after the grace period")
  void removedFileResourceIsDeletedAfterGracePeriod(ValueType valueType) throws IOException {
    String attributeId = createAttribute(valueType, "dataElementAttribute");
    String file = upload(valueType);
    String dataElementId = createDataElement("DE", attributeId, file);

    assertStatus(
        HttpStatus.OK,
        PUT(
            "/dataElements/" + dataElementId,
            "{'name':'DE','shortName':'DE','valueType':'NUMBER','aggregationType':'SUM',"
                + "'domainType':'AGGREGATE'}"));

    runCleanUpJobWithinGracePeriod();
    assertNotNull(fileResourceStore.getByUid(file), "deleted before the grace period passed");

    runCleanUpJobPastGracePeriod();
    assertNull(fileResourceStore.getByUid(file), "the unreferenced file resource was kept");
  }

  @ParameterizedTest
  @EnumSource(
      value = ValueType.class,
      names = {"FILE_RESOURCE", "IMAGE"})
  @DisplayName("An old file resource gets a grace period when its last reference goes away")
  void oldFileResourceGetsGracePeriodWhenValueIsRemoved(ValueType valueType) throws IOException {
    String attributeId = createAttribute(valueType, "dataElementAttribute");
    String file = upload(valueType);
    String dataElementId = createDataElement("DE", attributeId, file);
    setLastUpdatedDaysAgo(file, 10);
    runCleanUpJobWithinGracePeriod();

    assertStatus(
        HttpStatus.OK, PUT("/dataElements/" + dataElementId, dataElementJson("DE", null, null)));
    runCleanUpJobWithinGracePeriod();
    assertNotNull(fileResourceStore.getByUid(file), "deleted without a grace period");

    assertStatus(
        HttpStatus.OK,
        PUT("/dataElements/" + dataElementId, dataElementJson("DE", attributeId, file)));
    assertStatus(
        HttpStatus.OK, PUT("/dataElements/" + dataElementId, dataElementJson("DE", null, null)));
    runCleanUpJobPastGracePeriod();
    assertNull(fileResourceStore.getByUid(file), "the unreferenced file resource was kept");
  }

  @Test
  @DisplayName("A file resource two objects reference is kept until the last reference goes away")
  void sharedFileResourceIsKeptUntilLastReferenceIsRemoved() {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String file = uploadDocument();
    String firstId = createDataElement("DE", attributeId, file);
    String secondId = createDataElement("DE2", attributeId, file);

    assertStatus(HttpStatus.OK, DELETE("/dataElements/" + firstId));
    runCleanUpJobPastGracePeriod();
    assertNotNull(fileResourceStore.getByUid(file), "deleted while still referenced");

    assertStatus(HttpStatus.OK, DELETE("/dataElements/" + secondId));
    runCleanUpJobWithinGracePeriod();
    assertNotNull(fileResourceStore.getByUid(file), "deleted before the grace period passed");
    runCleanUpJobPastGracePeriod();
    assertNull(fileResourceStore.getByUid(file), "the unreferenced file resource was kept");
  }

  @Test
  @DisplayName("Each run restarts the grace period of a referenced file resource")
  void runRestartsGracePeriodBeforeItHasPassed() {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String file = uploadDocument();
    createDataElement("DE", attributeId, file);
    setLastUpdatedDaysAgo(file, 1);

    runCleanUpJobWithinGracePeriod();

    assertTrue(
        fileResourceStore
            .getByUid(file)
            .getLastUpdated()
            .after(DateTime.now().minusHours(12).toDate()),
        "a run without any file resource to delete must restart the grace period too");
  }

  @Test
  @DisplayName("An old file resource is kept while referenced and deleted if never referenced")
  void oldFileResourceIsKeptOnlyWhileReferenced() {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String referencedFile = uploadDocument();
    String neverReferencedFile = uploadDocument();
    createDataElement("DE", attributeId, referencedFile);
    setLastUpdatedDaysAgo(referencedFile, 10);
    setLastUpdatedDaysAgo(neverReferencedFile, 10);

    runCleanUpJobWithinGracePeriod();
    assertNull(fileResourceStore.getByUid(neverReferencedFile), "an unreferenced file was kept");
    assertNotNull(fileResourceStore.getByUid(referencedFile), "a referenced file was deleted");

    runCleanUpJobWithinGracePeriod();
    assertNotNull(fileResourceStore.getByUid(referencedFile), "a referenced file was deleted");
  }

  @Test
  @DisplayName("A file resource of a deleted object is deleted after the grace period")
  void fileResourceOfDeletedObjectIsDeletedAfterGracePeriod() throws IOException {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String file = upload(ValueType.FILE_RESOURCE);
    String dataElementId = createDataElement("DE", attributeId, file);

    assertStatus(HttpStatus.OK, DELETE("/dataElements/" + dataElementId));

    runCleanUpJobPastGracePeriod();
    assertNull(fileResourceStore.getByUid(file), "the unreferenced file resource was kept");
  }

  @ParameterizedTest
  @EnumSource(
      value = ValueType.class,
      names = {"FILE_RESOURCE", "IMAGE"})
  @DisplayName("A file resource referenced through the bulk metadata import survives the clean-up")
  void fileResourceReferencedByMetadataImportIsNotDeleted(ValueType valueType) throws IOException {
    String attributeId = createAttribute(valueType, "dataElementAttribute");
    String file = upload(valueType);

    POST("/metadata", metadataJson(attributeId, file)).content(HttpStatus.OK);

    runCleanUpJobPastGracePeriod();
    assertNotNull(fileResourceStore.getByUid(file), "the referenced file resource was deleted");
  }

  @ParameterizedTest
  @EnumSource(
      value = ValueType.class,
      names = {"FILE_RESOURCE", "IMAGE"})
  @DisplayName("The bulk metadata import rejects an attribute value of a missing file resource")
  void metadataImportOfMissingFileResourceIsRejected(ValueType valueType) {
    String attributeId = createAttribute(valueType, "dataElementAttribute");

    JsonImportSummary summary =
        POST("/metadata", metadataJson(attributeId, MISSING_FILE_RESOURCE))
            .content(HttpStatus.CONFLICT)
            .get("response")
            .as(JsonImportSummary.class);

    assertEquals(List.of(ErrorCode.E6019), errorCodes(summary.getTypeReport(DataElement.class)));
  }

  /**
   * An import from another instance: the payload holds the file resource id, but not the file. By
   * default one such object rejects the whole import.
   */
  @Test
  @DisplayName("New objects with an IMAGE value import once the file is uploaded with the same id")
  void metadataImportWithUnknownImageIsRejectedUntilFileIsUploaded() throws IOException {
    String attributeId = createAttribute(ValueType.IMAGE, "dataElementAttribute");
    String payload =
        """
        {"dataElements": [
          {"id": "DeWithImage", "name": "DE image", "shortName": "DE image",
           "valueType": "NUMBER", "aggregationType": "SUM", "domainType": "AGGREGATE",
           "attributeValues": [%s]},
          {"id": "DeWithoutIm", "name": "DE plain", "shortName": "DE plain",
           "valueType": "NUMBER", "aggregationType": "SUM", "domainType": "AGGREGATE"}]}
        """
            .formatted(attributeValue(attributeId, MISSING_FILE_RESOURCE));

    assertEquals(
        List.of(ErrorCode.E6019), errorCodes(SavePath.METADATA, POST("/metadata", payload)));
    assertEquals(HttpStatus.NOT_FOUND, GET("/dataElements/DeWithImage").status());
    assertEquals(HttpStatus.NOT_FOUND, GET("/dataElements/DeWithoutIm").status());

    POST_MULTIPART(
            "/fileResources?domain=DOCUMENT&uid=" + MISSING_FILE_RESOURCE,
            new MockMultipartFile(
                "file",
                "dhis2.png",
                "image/png",
                Files.readAllBytes(new ClassPathResource("file/dhis2.png").getFile().toPath())))
        .content(HttpStatus.ACCEPTED);

    POST("/metadata", payload).content(HttpStatus.OK);
    assertEquals(MISSING_FILE_RESOURCE, storedAttributeValue("DeWithImage"));
    assertEquals(HttpStatus.OK, GET("/dataElements/DeWithoutIm").status());
  }

  @ParameterizedTest
  @EnumSource(
      value = ValueType.class,
      names = {"FILE_RESOURCE", "IMAGE"})
  @DisplayName("A file resource referenced through PATCH survives the clean-up")
  void fileResourceReferencedByPatchIsNotDeleted(ValueType valueType) throws IOException {
    String attributeId = createAttribute(valueType, "dataElementAttribute");
    String file = upload(valueType);
    String dataElementId = createDataElement("DE", null, null);

    assertStatus(
        HttpStatus.OK, PATCH("/dataElements/" + dataElementId, patchJson(attributeId, file)));

    runCleanUpJobPastGracePeriod();
    assertNotNull(fileResourceStore.getByUid(file), "the referenced file resource was deleted");
  }

  @ParameterizedTest
  @EnumSource(
      value = ValueType.class,
      names = {"FILE_RESOURCE", "IMAGE"})
  @DisplayName("PATCH rejects an attribute value of a missing file resource")
  void patchOfMissingFileResourceIsRejected(ValueType valueType) {
    String attributeId = createAttribute(valueType, "dataElementAttribute");
    String dataElementId = createDataElement("DE", null, null);

    HttpResponse response =
        PATCH("/dataElements/" + dataElementId, patchJson(attributeId, MISSING_FILE_RESOURCE));

    assertEquals(
        List.of(ErrorCode.E6019),
        errorCodes(response.content(HttpStatus.CONFLICT).as(JsonError.class).getTypeReport()));
  }

  @Test
  @DisplayName("A file resource used as an attribute value of an organisation unit survives")
  void fileResourceUsedByOrganisationUnitIsNotDeleted() throws IOException {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "organisationUnitAttribute");
    String file = upload(ValueType.FILE_RESOURCE);

    assertStatus(
        HttpStatus.CREATED,
        POST(
            "/organisationUnits",
            "{'name':'OU','shortName':'OU','openingDate':'2020-01-01',"
                + "'attributeValues':[{'attribute':{'id':'%s'},'value':'%s'}]}"
                    .formatted(attributeId, file)));

    runCleanUpJobPastGracePeriod();
    assertNotNull(fileResourceStore.getByUid(file), "the referenced file resource was deleted");
  }

  /**
   * Validation only checks that the file resource exists. A file a document owns can therefore be
   * referenced too, and the reference keeps it when the document is deleted.
   */
  @Test
  @DisplayName("A file resource owned by a document stays when the document is deleted")
  void fileResourceOfDeletedDocumentIsKeptWhileReferenced() {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String file = uploadDocument();
    String documentId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/documents",
                "{'name':'Doc','external':false,'type':'UPLOAD_FILE','attachment':false,'url':'"
                    + file
                    + "'}"));
    assertTrue(fileResourceStore.getByUid(file).isAssigned(), "precondition: document owns it");

    createDataElement("DE", attributeId, file);
    assertStatus(HttpStatus.OK, DELETE("/documents/" + documentId));
    entityManager.flush();
    entityManager.clear();
    assertFalse(
        fileResourceStore.getByUid(file).isAssigned(),
        "precondition: deleting the document unassigns the file resource");

    runCleanUpJobPastGracePeriod();
    assertNotNull(fileResourceStore.getByUid(file), "the referenced file resource was deleted");
  }

  /** Validation only checks that the file resource exists, whatever its domain or owner. */
  @Test
  @DisplayName("A file resource used as a user avatar can be referenced by an attribute value")
  void avatarFileResourceCanBeReferenced() throws IOException {
    String attributeId = createAttribute(ValueType.IMAGE, "dataElementAttribute");
    String avatar = uploadPng(FileResourceDomain.USER_AVATAR);
    assertStatus(
        HttpStatus.CREATED,
        POST(
            "/users",
            "{'username':'avataruser','password':'-hu@_ka9$P','firstName':'A','surname':'B',"
                + "'userRoles':[{'id':'yrB6vc5Ip3r'}],'avatar':{'id':'"
                + avatar
                + "'}}"));
    assertTrue(fileResourceStore.getByUid(avatar).isAssigned(), "precondition: user owns it");

    createDataElement("DE", attributeId, avatar);
    setLastUpdatedDaysAgo(avatar, 10);

    runCleanUpJobPastGracePeriod();
    FileResource kept = fileResourceStore.getByUid(avatar);
    assertNotNull(kept);
    assertTrue(kept.isAssigned(), "the clean-up must not change the assignment");
    assertTrue(
        kept.getLastUpdated().before(DateTime.now().minusDays(9).toDate()),
        "the clean-up must not touch an assigned file resource");
  }

  @Test
  @DisplayName("A referenced JOB_DATA file resource is kept, this domain has no grace period")
  void jobDataFileResourceIsKeptWhileReferenced() {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String file =
        upload(
            FileResourceDomain.JOB_DATA,
            new MockMultipartFile("file", "job.json", "application/json", "{}".getBytes()));
    String dataElementId = createDataElement("DE", attributeId, file);

    runCleanUpJobWithinGracePeriod();
    assertNotNull(fileResourceStore.getByUid(file), "the referenced file resource was deleted");

    assertStatus(HttpStatus.OK, DELETE("/dataElements/" + dataElementId));
    runCleanUpJobWithinGracePeriod();
    assertNull(fileResourceStore.getByUid(file), "the unreferenced file resource was kept");
  }

  @Test
  @DisplayName("Another user can reference a file they did not upload, but not read it")
  void otherUserCanReferenceButNotReadForeignUpload() throws IOException {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String adminFile = upload(ValueType.FILE_RESOURCE);
    createDataElement("DE admin", attributeId, adminFile);

    switchToNewUser("metadataEditor", "F_DATAELEMENT_PUBLIC_ADD");
    assertStatus(
        HttpStatus.CREATED,
        POST("/dataElements", dataElementJson("DE editor", attributeId, adminFile)));
    assertEquals(HttpStatus.FORBIDDEN, GET("/fileResources/{uid}/data", adminFile).status());
    assertEquals(HttpStatus.FORBIDDEN, GET("/fileResources/{uid}", adminFile).status());
  }

  @ParameterizedTest
  @EnumSource(SavePath.class)
  @DisplayName("An object with an unchanged stored non-file IMAGE value can be saved again")
  void unchangedLegacyImageValueIsNotValidated(SavePath path) {
    String attributeId = createAttribute(ValueType.IMAGE, "dataElementAttribute");
    String dataElementId = createDataElement("DE", null, null);
    storeAttributeValueBypassingValidation(dataElementId, attributeId, LEGACY_IMAGE_VALUE);

    HttpResponse response =
        saveDataElement(path, dataElementId, attributeValue(attributeId, LEGACY_IMAGE_VALUE));

    assertTrue(response.success(), () -> response.contentUnchecked().toJson());
    assertEquals(LEGACY_IMAGE_VALUE, storedAttributeValue(dataElementId));
  }

  @ParameterizedTest
  @EnumSource(SavePath.class)
  @DisplayName("A stored non-file IMAGE value changed to another non-file value is rejected")
  void changedLegacyImageValueIsValidated(SavePath path) {
    String attributeId = createAttribute(ValueType.IMAGE, "dataElementAttribute");
    String dataElementId = createDataElement("DE", null, null);
    storeAttributeValueBypassingValidation(dataElementId, attributeId, LEGACY_IMAGE_VALUE);

    HttpResponse response =
        saveDataElement(
            path, dataElementId, attributeValue(attributeId, "https://example.org/other.png"));

    assertEquals(List.of(ErrorCode.E6019), errorCodes(path, response));
  }

  @ParameterizedTest
  @EnumSource(SavePath.class)
  @DisplayName("An unchanged FILE_RESOURCE value whose file no longer exists can be saved again")
  void unchangedValueOfDeletedFileResourceIsNotValidated(SavePath path) {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String file = uploadDocument();
    String dataElementId = createDataElement("DE", attributeId, file);
    deleteFileResourceBypassingDeletionHandlers(file);

    HttpResponse response = saveDataElement(path, dataElementId, attributeValue(attributeId, file));

    assertTrue(response.success(), () -> response.contentUnchecked().toJson());
  }

  @ParameterizedTest
  @EnumSource(SavePath.class)
  @DisplayName("A FILE_RESOURCE value changed to a missing file resource is rejected")
  void valueChangedToMissingFileResourceIsValidated(SavePath path) {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String dataElementId = createDataElement("DE", attributeId, uploadDocument());

    HttpResponse response =
        saveDataElement(path, dataElementId, attributeValue(attributeId, MISSING_FILE_RESOURCE));

    assertEquals(List.of(ErrorCode.E6019), errorCodes(path, response));
  }

  @ParameterizedTest
  @EnumSource(SavePath.class)
  @DisplayName("An object without stored attribute values gets its first FILE_RESOURCE value")
  void firstFileValueOfObjectWithNullAttributeValues(SavePath path) {
    String attributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String file = uploadDocument();
    String dataElementId = createDataElement("DE", null, null);
    entityManager.flush();
    entityManager
        .createNativeQuery("update dataelement set attributevalues = null where uid = :uid")
        .setParameter("uid", dataElementId)
        .executeUpdate();
    entityManager.clear();

    HttpResponse response = saveDataElement(path, dataElementId, attributeValue(attributeId, file));

    assertTrue(response.success(), () -> response.contentUnchecked().toJson());
    assertEquals(file, storedAttributeValue(dataElementId));
  }

  @Test
  @DisplayName("A TEXT attribute value that equals a file resource id does not keep the file")
  void textValueDoesNotReferenceFileResource() {
    String fileAttributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String textAttributeId = createAttribute(ValueType.TEXT, "dataElementAttribute");
    String referencedFile = uploadDocument();
    String mentionedFile = uploadDocument();
    createDataElement("DE", fileAttributeId, referencedFile);
    createDataElement("DE2", textAttributeId, mentionedFile);

    runCleanUpJobPastGracePeriod();

    assertNotNull(fileResourceStore.getByUid(referencedFile), "a referenced file was deleted");
    assertNull(fileResourceStore.getByUid(mentionedFile), "a TEXT value kept a file");
  }

  @Test
  @DisplayName("An unchanged legacy value does not block changing another file attribute value")
  void unchangedLegacyValueAllowsChangingOtherFileValue() {
    String imageAttributeId = createAttribute(ValueType.IMAGE, "dataElementAttribute");
    String fileAttributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String oldFile = uploadDocument();
    String newFile = uploadDocument();
    String dataElementId = createDataElement("DE", fileAttributeId, oldFile);
    storeAttributeValueBypassingValidation(dataElementId, imageAttributeId, LEGACY_IMAGE_VALUE);

    HttpResponse response =
        saveDataElement(
            SavePath.PUT,
            dataElementId,
            attributeValue(imageAttributeId, LEGACY_IMAGE_VALUE)
                + ","
                + attributeValue(fileAttributeId, newFile));

    assertTrue(response.success(), () -> response.contentUnchecked().toJson());
    runCleanUpJobPastGracePeriod();
    assertNull(fileResourceStore.getByUid(oldFile), "the replaced file resource was kept");
    assertNotNull(fileResourceStore.getByUid(newFile), "the new file resource was deleted");
  }

  @Test
  @DisplayName("Stored non-file IMAGE values neither break the clean-up nor keep a file")
  void legacyImageValueDoesNotAffectCleanUp() {
    String attributeId = createAttribute(ValueType.IMAGE, "dataElementAttribute");
    String dataElementId = createDataElement("DE", null, null);
    storeAttributeValueBypassingValidation(dataElementId, attributeId, LEGACY_IMAGE_VALUE);
    String unreferencedFile = uploadDocument();
    String fileAttributeId = createAttribute(ValueType.FILE_RESOURCE, "dataElementAttribute");
    String referencedFile = uploadDocument();
    createDataElement("DE referencing", fileAttributeId, referencedFile);

    runCleanUpJobPastGracePeriod();

    assertNull(fileResourceStore.getByUid(unreferencedFile), "an unreferenced file was kept");
    assertNotNull(fileResourceStore.getByUid(referencedFile), "a referenced file was deleted");
  }

  /** The grace period counts from {@code lastupdated}, which an upload sets. */
  private void setLastUpdatedDaysAgo(String uid, int days) {
    entityManager.flush();
    entityManager
        .createNativeQuery("update fileresource set lastupdated = :date where uid = :uid")
        .setParameter("date", DateTime.now().minusDays(days).toDate())
        .setParameter("uid", uid)
        .executeUpdate();
    entityManager.clear();
  }

  private void runCleanUpJobPastGracePeriod() {
    try (MockedStatic<DefaultFileResourceService> mocked =
        mockStatic(DefaultFileResourceService.class)) {
      mocked
          .when(DefaultFileResourceService::getGracePeriod)
          .thenReturn(DateTime.now().plusDays(1));
      runCleanUpJob();
    }
  }

  private void runCleanUpJobWithinGracePeriod() {
    runCleanUpJob();
  }

  private void runCleanUpJob() {
    entityManager.flush();
    cleanUpJob.execute(null, JobProgress.noop());
    entityManager.flush();
    entityManager.clear();
  }

  private HttpResponse saveDataElement(SavePath path, String id, String attributeValues) {
    String dataElement =
        """
        {"id": "%s", "name": "DE", "shortName": "DE", "valueType": "NUMBER",
         "aggregationType": "SUM", "domainType": "AGGREGATE", "attributeValues": [%s]}
        """
            .formatted(id, attributeValues);
    return switch (path) {
      case PUT -> PUT("/dataElements/" + id, dataElement);
      case PATCH ->
          PATCH(
              "/dataElements/" + id,
              """
              [{"op": "replace", "path": "/attributeValues", "value": [%s]}]
              """
                  .formatted(attributeValues));
      case METADATA -> POST("/metadata", "{\"dataElements\": [" + dataElement + "]}");
    };
  }

  private static String attributeValue(String attributeId, String value) {
    return """
        {"attribute": {"id": "%s"}, "value": "%s"}"""
        .formatted(attributeId, value);
  }

  private List<ErrorCode> errorCodes(SavePath path, HttpResponse response) {
    if (path == SavePath.METADATA) {
      JsonImportSummary summary =
          response.content(HttpStatus.CONFLICT).get("response").as(JsonImportSummary.class);
      return errorCodes(summary.getTypeReport(DataElement.class));
    }
    return errorCodes(response.content(HttpStatus.CONFLICT).as(JsonError.class).getTypeReport());
  }

  /** Writes the value the way old data holds it, without the metadata import validation. */
  private void storeAttributeValueBypassingValidation(
      String dataElementId, String attributeId, String value) {
    entityManager.flush();
    entityManager
        .createNativeQuery(
            "update dataelement set attributevalues = attributevalues"
                + " || jsonb_build_object(cast(:attribute as text),"
                + " jsonb_build_object('value', cast(:value as text)))"
                + " where uid = :uid")
        .setParameter("attribute", attributeId)
        .setParameter("value", value)
        .setParameter("uid", dataElementId)
        .executeUpdate();
    entityManager.clear();
  }

  /** Removes the file resource row the way a past clean-up run did, leaving the value behind. */
  private void deleteFileResourceBypassingDeletionHandlers(String uid) {
    entityManager.flush();
    entityManager
        .createNativeQuery("delete from fileresource where uid = :uid")
        .setParameter("uid", uid)
        .executeUpdate();
    entityManager.clear();
  }

  private String storedAttributeValue(String dataElementId) {
    return GET("/dataElements/{id}?fields=attributeValues[value]", dataElementId)
        .content()
        .getArray("attributeValues")
        .getObject(0)
        .getString("value")
        .string();
  }

  private String createAttribute(ValueType valueType, String objectTypeProperty) {
    return assertStatus(
        HttpStatus.CREATED,
        POST(
            "/attributes",
            "{'name':'Attr %s','valueType':'%s','%s':true}"
                .formatted(valueType, valueType, objectTypeProperty)));
  }

  private String createDataElement(String name, String attributeId, String value) {
    return assertStatus(
        HttpStatus.CREATED, POST("/dataElements", dataElementJson(name, attributeId, value)));
  }

  private static String dataElementJson(String name, String attributeId, String value) {
    String attributeValues =
        attributeId == null
            ? "[]"
            : "[{'attribute':{'id':'%s'},'value':'%s'}]".formatted(attributeId, value);
    return """
        {'name':'%s','shortName':'%s','valueType':'NUMBER','aggregationType':'SUM',
         'domainType':'AGGREGATE','attributeValues':%s}
        """
        .formatted(name, name, attributeValues);
  }

  private static String metadataJson(String attributeId, String value) {
    return """
        {"dataElements": [{"id": "DeMetadata1", "name": "DE", "shortName": "DE",
          "valueType": "NUMBER", "aggregationType": "SUM", "domainType": "AGGREGATE",
          "attributeValues": [{"attribute": {"id": "%s"}, "value": "%s"}]}]}
        """
        .formatted(attributeId, value);
  }

  private static String patchJson(String attributeId, String value) {
    return """
        [{"op": "add", "path": "/attributeValues",
          "value": [{"attribute": {"id": "%s"}, "value": "%s"}]}]
        """
        .formatted(attributeId, value);
  }

  private static List<ErrorCode> errorCodes(JsonTypeReport typeReport) {
    Stream<JsonErrorReport> typeErrors = errorReports(typeReport.getErrorReports());
    Stream<JsonErrorReport> objectErrors =
        typeReport.getObjectReports().stream().flatMap(r -> errorReports(r.getErrorReports()));
    return Stream.concat(typeErrors, objectErrors)
        .map(JsonErrorReport::getErrorCode)
        .distinct()
        .toList();
  }

  private static Stream<JsonErrorReport> errorReports(JsonList<JsonErrorReport> reports) {
    return reports.isUndefined() ? Stream.empty() : reports.stream();
  }

  /** Uploads like the Metadata Management App: domain DOCUMENT, a PNG for IMAGE attributes. */
  private String upload(ValueType valueType) throws IOException {
    return valueType == ValueType.IMAGE ? uploadPng(FileResourceDomain.DOCUMENT) : uploadDocument();
  }

  private String uploadDocument() {
    return upload(
        FileResourceDomain.DOCUMENT,
        new MockMultipartFile("file", "report.pdf", "application/pdf", "payload".getBytes()));
  }

  private String uploadPng(FileResourceDomain domain) throws IOException {
    return upload(
        domain,
        new MockMultipartFile(
            "file",
            "dhis2.png",
            "image/png",
            Files.readAllBytes(new ClassPathResource("file/dhis2.png").getFile().toPath())));
  }

  private String upload(FileResourceDomain domain, MockMultipartFile file) {
    return POST_MULTIPART("/fileResources?domain=" + domain.name(), file)
        .content(HttpStatus.ACCEPTED)
        .getObject("response")
        .getObject("fileResource")
        .getString("id")
        .string();
  }
}
