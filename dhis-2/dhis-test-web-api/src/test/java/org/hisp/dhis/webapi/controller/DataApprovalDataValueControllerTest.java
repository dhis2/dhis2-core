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
import static org.hisp.dhis.http.HttpClientAdapter.Body;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonArray;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.period.Period;
import org.hisp.dhis.period.PeriodService;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonDataApprovalPermissions;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Regression test for the 2.43 data approval validation change.
 *
 * <p>Approval is done at a chiefdom. The facility is a child of that chiefdom. Once the chiefdom is
 * approved, writes at both the facility and the chiefdom must be rejected.
 *
 * @author AI (based on ticket with corrections)
 */
@Transactional
class DataApprovalDataValueControllerTest extends PostgresControllerIntegrationTestBase {

  private static final String PERIOD = "202609";

  @Autowired private CategoryService categoryService;

  @Autowired private PeriodService periodService;

  // note that this must not be named userService
  // because that name exits in superclass
  // and having it twice fails reflection magic
  @Autowired private UserService userService2;

  private String chiefdomId;
  private String facilityId;
  private String dataElementId;
  private String dataSetId;
  private String workflowId;
  private String defaultAocId;

  @BeforeEach
  void setUp() {
    defaultAocId = categoryService.getDefaultCategoryOptionCombo().getUid();

    Period period = createPeriod(PERIOD);
    periodService.addPeriod(period);

    // District (level 1) -> Chiefdom (level 2) -> Facility (level 3)
    String districtId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/api/organisationUnits/",
                """
                {
                  "name": "Approval District",
                  "shortName": "APPR-D",
                  "openingDate": "2020-01-01"
                }
                """));
    chiefdomId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/api/organisationUnits/",
                """
                {
                  "name": "Approval Chiefdom",
                  "shortName": "APPR-C",
                  "openingDate": "2020-01-01",
                  "parent": { "id": "%s" }
                }
                """
                    .formatted(districtId)));
    facilityId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/api/organisationUnits/",
                """
                {
                  "name": "Approval Facility",
                  "shortName": "APPR-F",
                  "openingDate": "2020-01-01",
                  "parent": { "id": "%s" }
                }
                """
                    .formatted(chiefdomId)));

    // add OUs to the admin user scope
    User admin = userService2.getUser(getAdminUser().getUid());
    admin.addOrganisationUnit(manager.get(OrganisationUnit.class, districtId));
    admin.addOrganisationUnit(manager.get(OrganisationUnit.class, chiefdomId));
    admin.addOrganisationUnit(manager.get(OrganisationUnit.class, facilityId));
    userService2.updateUser(admin);
    switchToAdminUser();

    // Approval level: Chiefdom is org unit level 2, and it is the only approval
    // level in the workflow (approval level 1).
    String levelId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/api/dataApprovalLevels/",
                """
                {
                  "name": "Chiefdom",
                  "level": 1,
                  "orgUnitLevel": 2
                }
                """));

    workflowId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/api/dataApprovalWorkflows/",
                """
                {
                  "name": "ZZIMP approval WF",
                  "periodType": "Monthly",
                  "dataApprovalLevels": [ { "id": "%s" } ]
                }
                """
                    .formatted(levelId)));

    dataElementId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/api/dataElements/",
                """
                {
                  "name": "ZZIMP approval DE",
                  "shortName": "ZZIMP approval DE",
                  "valueType": "NUMBER",
                  "domainType": "AGGREGATE",
                  "aggregationType": "SUM"
                }
                """));

    dataSetId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/api/dataSets/",
                """
                {
                  "name": "ZZIMP approval DS",
                  "shortName": "ZZIMP approval DS",
                  "periodType": "Monthly",
                  "workflow": { "id": "%s" },
                  "dataSetElements": [
                    { "dataElement": { "id": "%s" } }
                  ],
                  "organisationUnits": [
                    { "id": "%s" },
                    { "id": "%s" }
                  ],
                  "sharing": { "public": "rwrw----" }
                }
                """
                    .formatted(workflowId, dataElementId, chiefdomId, facilityId)));
  }

  @Test
  void approvedChiefdomRejectsWritesAtAndBelowChiefdom() {
    // Insert data for approval
    assertStatus(HttpStatus.OK, postDataValueSet(facilityId, "1"));
    assertStatus(HttpStatus.OK, postDataValueSet(chiefdomId, "1"));
    dbmsManager.flushSession();

    // Approve the data at chiefdom level
    assertStatus(
        HttpStatus.NO_CONTENT,
        POST("/api/dataApprovals?wf={wf}&pe={pe}&ou={ou}", workflowId, PERIOD, chiefdomId));
    dbmsManager.flushSession();

    assertEquals("APPROVED_HERE", approvalState(chiefdomId));
    assertEquals("APPROVED_ABOVE", approvalState(facilityId));

    // 1. Facility is below the approved chiefdom.
    assertStatus(HttpStatus.CONFLICT, postDataValueSet(facilityId, "5"));
    assertStatus(
        HttpStatus.CONFLICT, postDataValueSet(facilityId, "5", "", "&importStrategy=DELETE"));
    assertStatus(HttpStatus.CONFLICT, postDataValue(facilityId, "5"));

    // 2. The approved chiefdom itself.
    //    Omitted attributeOptionCombo used to be accepted.
    assertStatus(HttpStatus.CONFLICT, postDataValueSet(chiefdomId, "3"));
    //    Explicit attributeOptionCombo must also be rejected.
    assertStatus(
        HttpStatus.CONFLICT,
        postDataValueSet(
            chiefdomId,
            "4",
            """
            ,"attributeOptionCombo": "%s"
            """
                .formatted(defaultAocId),
            ""));

    // 3. The Data Entry app must no longer report OPEN for the facility.
    assertEquals("APPROVED", lockStatus(facilityId));
    assertEquals("APPROVED", lockStatus(chiefdomId));

    // 4. Nothing was changed.
    assertEquals("1", dataValue(facilityId));
    assertEquals("1", dataValue(chiefdomId));
  }

  private HttpResponse postDataValueSet(String orgUnitId, String value) {
    return postDataValueSet(orgUnitId, value, "", "");
  }

  private HttpResponse postDataValueSet(
      String orgUnitId, String value, String dataValueExtra, String queryExtra) {
    String body =
        """
        {
          "dataSet": "%s",
          "dataValues": [
            {
              "dataElement": "%s",
              "period": "%s",
              "orgUnit": "%s",
              "value": "%s"%s
            }
          ]
        }
        """
            .formatted(dataSetId, dataElementId, PERIOD, orgUnitId, value, dataValueExtra);

    return POST("/api/dataValueSets?async=false" + queryExtra, Body(body));
  }

  private HttpResponse postDataValue(String orgUnitId, String value) {
    String body =
        """
        {
          "dataElement": "%s",
          "period": "%s",
          "orgUnit": "%s",
          "dataSet": "%s",
          "value": "%s"
        }
        """
            .formatted(dataElementId, PERIOD, orgUnitId, dataSetId, value);

    return POST("/api/dataValues", Body(body));
  }

  private String approvalState(String orgUnitId) {
    dbmsManager.flushSession();
    return GET("/api/dataApprovals?wf={wf}&pe={pe}&ou={ou}", workflowId, PERIOD, orgUnitId)
        .content(HttpStatus.OK)
        .as(JsonDataApprovalPermissions.class)
        .getState();
  }

  private String lockStatus(String orgUnitId) {
    dbmsManager.flushSession();
    JsonObject response =
        GET("/api/dataEntry/dataValues?ds={ds}&pe={pe}&ou={ou}", dataSetId, PERIOD, orgUnitId)
            .content(HttpStatus.OK)
            .as(JsonObject.class);

    return response.getString("lockStatus").string();
  }

  private String dataValue(String orgUnitId) {
    JsonArray values =
        GET("/api/dataValues?de={de}&pe={pe}&ou={ou}", dataElementId, PERIOD, orgUnitId)
            .content(HttpStatus.OK);
    return values.get(0).string();
  }
}
