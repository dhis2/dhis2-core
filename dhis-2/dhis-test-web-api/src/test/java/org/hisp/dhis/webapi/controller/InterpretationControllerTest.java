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
import static org.hisp.dhis.http.HttpClientAdapter.Body;
import static org.hisp.dhis.http.HttpClientAdapter.ContentType;
import static org.hisp.dhis.test.webapi.Assertions.assertWebMessage;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.interpretation.Interpretation;
import org.hisp.dhis.interpretation.InterpretationService;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.visualization.Visualization;
import org.hisp.dhis.visualization.VisualizationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests the {@link InterpretationController} using (mocked) REST requests.
 *
 * @author Jan Bernitt
 */
@Transactional
class InterpretationControllerTest extends H2ControllerIntegrationTestBase {

  @Autowired private VisualizationService visualizationService;

  @Autowired private InterpretationService interpretationService;

  @Autowired private IdentifiableObjectManager manager;

  private Visualization vzA;

  private String uid;

  private String ouId;

  @BeforeEach
  void setUp() {
    OrganisationUnit ouA = createOrganisationUnit('A');
    manager.save(ouA);
    vzA = createVisualization('A');
    visualizationService.save(vzA);
    Interpretation ipA = new Interpretation(vzA, ouA, "Interpration of visualization A");
    interpretationService.saveInterpretation(ipA);
    uid = ipA.getUid();
    ouId = ouA.getUid();
  }

  @Test
  void testDeleteObject() {
    assertStatus(HttpStatus.NO_CONTENT, DELETE("/interpretations/" + uid));
  }

  @Test
  void testDeleteObject_NotFound() {
    assertWebMessage(
        "Not Found",
        404,
        "ERROR",
        "Interpretation does not exist: i1234567890",
        DELETE("/interpretations/i1234567890").content(HttpStatus.NOT_FOUND));
  }

  @Test
  void testDeleteObject_AsCreator() {
    switchToNewUser("creator");
    Interpretation interpretation = new Interpretation(vzA, null, "Interpretation text");
    interpretationService.saveInterpretation(interpretation);

    assertStatus(HttpStatus.NO_CONTENT, DELETE("/interpretations/" + interpretation.getUid()));

    assertNull(interpretationService.getInterpretation(interpretation.getUid()));
  }

  @Test
  void testDeleteObject_NotCreator() {
    switchToNewUser("other");

    assertEquals(
        "You are not allowed to delete this interpretation.",
        DELETE("/interpretations/" + uid).error(HttpStatus.FORBIDDEN).getMessage());
  }

  @Test
  @DisplayName("A superuser can delete an interpretation without a creator [DHIS2-22816]")
  void testDeleteObject_NoCreator() {
    unsetCreator();

    assertStatus(HttpStatus.NO_CONTENT, DELETE("/interpretations/" + uid));

    assertNull(interpretationService.getInterpretation(uid));
  }

  @Test
  @DisplayName("Other users cannot delete an interpretation without a creator [DHIS2-22816]")
  void testDeleteObject_NoCreatorNotSuperuser() {
    unsetCreator();
    switchToNewUser("other");

    assertEquals(
        "You are not allowed to delete this interpretation.",
        DELETE("/interpretations/" + uid).error(HttpStatus.FORBIDDEN).getMessage());
  }

  @Test
  void testWriteVisualizationInterpretation() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Visualization does not exist or is not accessible: xyz",
        POST(
                "/interpretations/visualization/xyz?pe=2021&ou=" + ouId,
                ContentType("text/plain"),
                Body("text"))
            .content(HttpStatus.CONFLICT));
  }

  @Test
  void testWriteEventVisualizationInterpretation() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "EventVisualization does not exist or is not accessible: xyz",
        POST(
                "/interpretations/eventVisualization/xyz?pe=2021&ou=" + ouId,
                ContentType("text/plain"),
                Body("text"))
            .content(HttpStatus.CONFLICT));
  }

  @Test
  void testWriteMapInterpretation() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Map does not exist or is not accessible: xyz",
        POST("/interpretations/map/xyz?pe=2021&ou=" + ouId, ContentType("text/plain"), Body("text"))
            .content(HttpStatus.CONFLICT));
  }

  @Test
  void testWriteEventReportInterpretation() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Event report does not exist or is not accessible: xyz",
        POST(
                "/interpretations/eventReport/xyz?pe=2021&ou=" + ouId,
                ContentType("text/plain"),
                Body("text"))
            .content(HttpStatus.CONFLICT));
  }

  @Test
  void testWriteEventChartInterpretation() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Event chart does not exist or is not accessible: xyz",
        POST(
                "/interpretations/eventChart/xyz?pe=2021&ou=" + ouId,
                ContentType("text/plain"),
                Body("text"))
            .content(HttpStatus.CONFLICT));
  }

  @Test
  void testWriteDataSetReportInterpretation() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Data set does not exist or is not accessible: xyz",
        POST(
                "/interpretations/dataSetReport/xyz?pe=2021&ou=" + ouId,
                ContentType("text/plain"),
                Body("text"))
            .content(HttpStatus.CONFLICT));
  }

  @Test
  void testUpdateInterpretation() {
    assertStatus(
        HttpStatus.NO_CONTENT,
        PUT("/interpretations/" + uid, ContentType("text/plain"), Body("text")));
  }

  @Test
  void testUpdateInterpretation_NoSuchObject() {
    assertWebMessage(
        "Not Found",
        404,
        "ERROR",
        "Interpretation does not exist: xyz",
        PUT("/interpretations/xyz", ContentType("text/plain"), Body("text"))
            .content(HttpStatus.NOT_FOUND));
  }

  @Test
  void testPostComment() {
    assertWebMessage(
        "Created",
        201,
        "OK",
        "Commented created",
        POST("/interpretations/" + uid + "/comments", ContentType("text/plain"), Body("comment"))
            .content(HttpStatus.CREATED));
    JsonObject comments = GET("/interpretations/{uid}/comments", uid).content(HttpStatus.OK);
    assertEquals(1, comments.getArray("comments").size());
  }

  @Test
  void testPostComment_NoSuchObject() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Interpretation does not exist: xyz",
        POST("/interpretations/xyz/comments", ContentType("text/plain"), Body("comment"))
            .content(HttpStatus.CONFLICT));
  }

  @Test
  void testUpdateComment() {
    String cuid =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/interpretations/" + uid + "/comments",
                ContentType("text/plain"),
                Body("comment")));
    assertStatus(
        HttpStatus.NO_CONTENT,
        PUT(
            "/interpretations/" + uid + "/comments/" + cuid,
            ContentType("text/plain"),
            Body("new comment")));
    JsonObject comments = GET("/interpretations/{uid}/comments/", uid).content();
    assertEquals(
        "new comment", comments.getArray("comments").getObject(0).getString("text").string());
  }

  @Test
  void testUpdateComment_NoSuchObject() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Interpretation does not exist: xyz",
        PUT("/interpretations/xyz/comments/abc", ContentType("text/plain"), Body("comment"))
            .content(HttpStatus.CONFLICT));
  }

  @Test
  void testDeleteComment() {
    String cuid =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/interpretations/" + uid + "/comments",
                ContentType("text/plain"),
                Body("comment")));
    assertStatus(HttpStatus.NO_CONTENT, DELETE("/interpretations/" + uid + "/comments/" + cuid));
    JsonObject comments = GET("/interpretations/{uid}/comments", uid).content(HttpStatus.OK);
    assertEquals(0, comments.getArray("comments").size());
  }

  @Test
  void testDeleteComment_NoSuchObject() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Interpretation does not exist: xyz",
        DELETE("/interpretations/xyz/comments/abc").content(HttpStatus.CONFLICT));
  }

  @Test
  void testLike() {
    assertWebMessage(
        "Created",
        201,
        "OK",
        "Like added to interpretation",
        POST("/interpretations/" + uid + "/like").content(HttpStatus.CREATED));
  }

  @Test
  void testLike_NoSuchObject() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Interpretation does not exist: xyz",
        POST("/interpretations/xyz/like").content(HttpStatus.CONFLICT));
  }

  @Test
  void testLike_AlreadyLiked() {
    assertStatus(HttpStatus.CREATED, POST("/interpretations/" + uid + "/like"));
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Could not add like, user had already liked interpretation",
        POST("/interpretations/" + uid + "/like").content(HttpStatus.CONFLICT));
  }

  @Test
  void testUnlike() {
    assertStatus(HttpStatus.CREATED, POST("/interpretations/" + uid + "/like"));
    assertWebMessage(
        "Created",
        201,
        "OK",
        "Like removed from interpretation",
        DELETE("/interpretations/" + uid + "/like").content(HttpStatus.CREATED));
  }

  @Test
  void testUnlike_NoSuchObject() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Interpretation does not exist: xyz",
        DELETE("/interpretations/xyz/like").content(HttpStatus.CONFLICT));
  }

  @Test
  void testUnlike_NotYetLiked() {
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Could not remove like, user had not previously liked interpretation",
        DELETE("/interpretations/" + uid + "/like").content(HttpStatus.CONFLICT));
  }

  @Test
  void testGetWithAccessObject() {
    assertWebMessage(
        "Created",
        201,
        "OK",
        "Commented created",
        POST("/interpretations/" + uid + "/comments", ContentType("text/plain"), Body("comment"))
            .content(HttpStatus.CREATED));
    JsonObject comments =
        GET("/interpretations/{uid}/comments?fields=access,id", uid).content(HttpStatus.OK);
    assertEquals(1, comments.getArray("comments").size());
    assertNotNull(comments.getArray("comments").getObject(0).getString("access"));
  }

  /** Interpretations are left without a creator when the user who created them is deleted. */
  private void unsetCreator() {
    interpretationService.getInterpretation(uid).setCreatedBy(null);
    startNewRequestSession();
    assertNull(interpretationService.getInterpretation(uid).getCreatedBy());
  }
}
