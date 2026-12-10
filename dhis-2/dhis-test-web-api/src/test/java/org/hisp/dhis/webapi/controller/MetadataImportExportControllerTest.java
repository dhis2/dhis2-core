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

import static org.hisp.dhis.http.HttpClientAdapter.Body;
import static org.hisp.dhis.http.HttpClientAdapter.ContentType;
import static org.hisp.dhis.test.webapi.Assertions.assertWebMessage;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.geojson.GeoJsonObject;
import org.geojson.Polygon;
import org.hisp.dhis.category.CategoryCombo;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.common.IdProperty;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataelement.DataElementService;
import org.hisp.dhis.dataexchange.aggregate.AggregateDataExchange;
import org.hisp.dhis.dataexchange.aggregate.Api;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonArray;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.jsontree.JsonMixed;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.jsontree.JsonValue;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonAttributeValue;
import org.hisp.dhis.test.webapi.json.domain.JsonCategoryOptionCombo;
import org.hisp.dhis.test.webapi.json.domain.JsonDataElement;
import org.hisp.dhis.test.webapi.json.domain.JsonDataSet;
import org.hisp.dhis.test.webapi.json.domain.JsonErrorReport;
import org.hisp.dhis.test.webapi.json.domain.JsonIdentifiableObject;
import org.hisp.dhis.test.webapi.json.domain.JsonImportSummary;
import org.hisp.dhis.test.webapi.json.domain.JsonProgram;
import org.hisp.dhis.test.webapi.json.domain.JsonSection;
import org.hisp.dhis.test.webapi.json.domain.JsonTypeReport;
import org.hisp.dhis.test.webapi.json.domain.JsonWebMessage;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests the {@link org.hisp.dhis.webapi.controller.metadata.MetadataImportExportController} using
 * (mocked) REST requests.
 *
 * @author Jan Bernitt
 */
@Transactional
class MetadataImportExportControllerTest extends H2ControllerIntegrationTestBase {

  private static final Path CAT_METADATA_IMPORT =
      Path.of("metadata/category/cat_model_expected_cocs.json");

  @Autowired private DataElementService dataElementService;

  @Test
  void testPostJsonMetadata() {
    assertWebMessage(
        "OK",
        200,
        "OK",
        null,
        POST(
                "/38/metadata",
                "{'organisationUnits':[{'name':'My Unit', 'shortName':'OU1', 'openingDate':"
                    + " '2020-01-01'}]}")
            .content(HttpStatus.OK));
  }

  @Test
  void testPostJsonMetadata_Empty() {
    assertWebMessage("OK", 200, "OK", null, POST("/38/metadata", "{}").content(HttpStatus.OK));
  }

  @Test
  void testPostCsvMetadata() {
    assertWebMessage(
        "OK",
        200,
        "OK",
        null,
        POST("/38/metadata?classKey=ORGANISATION_UNIT", Body(","), ContentType("application/csv"))
            .content(HttpStatus.OK));
  }

  @Test
  void testPostGmlMetadata() {
    assertWebMessage(
        "OK",
        200,
        "OK",
        null,
        POST("/38/metadata/gml", Body("<metadata></metadata>"), ContentType("application/xml"))
            .content(HttpStatus.OK));
  }

  @Test
  void testPostProgramStageWithoutProgram() {
    JsonWebMessage message =
        POST("/metadata/", "{'programStages':[{'name':'test programStage'}]}")
            .content(HttpStatus.CONFLICT)
            .as(JsonWebMessage.class);
    JsonImportSummary response = message.get("response", JsonImportSummary.class);
    assertEquals(
        1, response.getTypeReports().get(0).getObjectReports().get(0).getErrorReports().size());
    assertEquals(
        ErrorCode.E4053,
        response
            .getTypeReports()
            .get(0)
            .getObjectReports()
            .get(0)
            .getErrorReports()
            .get(0)
            .getErrorCode());
  }

  @Test
  void testPostProgramStageWithProgram() {
    POST(
            "/metadata/",
            "{'programs':[{'name':'test program', 'id':'VoZMWi7rBgj', 'shortName':'test"
                + " program','programType':'WITH_REGISTRATION','programStages':[{'id':'VoZMWi7rBgf'}]"
                + " }],'programStages':[{'id':'VoZMWi7rBgf','name':'test programStage'}]}")
        .content(HttpStatus.OK);
    assertEquals(
        "VoZMWi7rBgj",
        GET("/programStages/{id}", "VoZMWi7rBgf").content().getString("program.id").string());
    assertEquals(
        "VoZMWi7rBgf",
        GET("/programs/{id}", "VoZMWi7rBgj").content().getString("programStages[0].id").string());
  }

  @Test
  void testGetWithIeqFilter() {
    POST(
            "/metadata/",
            "{'programs':[{'name':'Test Program', 'id':'VoZMWi7rBgj', 'shortName':'test"
                + " program','programType':'WITH_REGISTRATION', 'version':'5'}]}")
        .content(HttpStatus.OK);

    assertEquals(
        "Test Program",
        GET("/metadata?programs=true&filter=name:ieq:test program")
            .content()
            .getList("programs", JsonProgram.class)
            .get(0)
            .getName());
  }

  @Test
  void testGetWithIeqFilterNonString() {
    POST(
            "/metadata/",
            "{'programs':[{'name':'Test Program', 'id':'VoZMWi7rBgj', 'shortName':'test"
                + " program','programType':'WITH_REGISTRATION', 'version':'5'}]}")
        .content(HttpStatus.OK);

    JsonWebMessage response =
        GET("/metadata?programs=true&filter=version:ieq:5")
            .content(HttpStatus.Series.CLIENT_ERROR)
            .as(JsonWebMessage.class);

    assertEquals(
        "Value `5` of type `Integer` is not supported by this operator.", response.getMessage());
    assertEquals(409, response.getHttpStatusCode());
    assertEquals("Conflict", response.getHttpStatus());
  }

  @Test
  void testPostValidGeoJsonAttribute() throws IOException {
    POST(
            "/metadata",
            "{\"organisationUnits\": [ {\"id\":\"rXnqqH2Pu6N\",\"name\": \"My Unit"
                + " 2\",\"shortName\": \"OU2\",\"openingDate\": \"2020-01-01\",\"attributeValues\":"
                + " [{\"value\":  \"{\\\"type\\\": \\\"Polygon\\\",\\\"coordinates\\\": "
                + " [[[100,0],[101,0],[101,1],[100,1],[100,0]]] }\",\"attribute\": {\"id\":"
                + " \"RRH9IFiZZYN\"}}]}],"
                + "\"attributes\":[{\"id\":\"RRH9IFiZZYN\",\"valueType\":\"GEOJSON\",\"organisationUnitAttribute\":true,\"name\":\"testgeojson\"}]}")
        .content(HttpStatus.OK);

    JsonIdentifiableObject organisationUnit =
        GET("/organisationUnits/{id}", "rXnqqH2Pu6N").content().asA(JsonIdentifiableObject.class);

    assertEquals(1, organisationUnit.getAttributeValues().size());
    JsonAttributeValue attributeValue = organisationUnit.getAttributeValues().get(0);
    GeoJsonObject geoJSON =
        new ObjectMapper().readValue(attributeValue.value(), GeoJsonObject.class);
    assertTrue(geoJSON instanceof Polygon);
    Polygon polygon = (Polygon) geoJSON;
    assertEquals(100, polygon.getCoordinates().get(0).get(0).getLongitude());
  }

  @Test
  void testPostInValidGeoJsonAttribute() {
    JsonWebMessage message =
        POST(
                "/metadata",
                "{\"organisationUnits\": [ {\"id\":\"rXnqqH2Pu6N\",\"name\": \"My Unit"
                    + " 2\",\"shortName\": \"OU2\",\"openingDate\":"
                    + " \"2020-01-01\",\"attributeValues\": [{\"value\":  \"{\\\"type\\\":"
                    + " \\\"Polygon\\\"}\",\"attribute\": {\"id\": \"RRH9IFiZZYN\"}}]}],"
                    + "\"attributes\":[{\"id\":\"RRH9IFiZZYN\",\"valueType\":\"GEOJSON\",\"organisationUnitAttribute\":true,\"name\":\"testgeojson\"}]}")
            .content(HttpStatus.CONFLICT)
            .as(JsonWebMessage.class);
    assertTrue(message.findErrorReport(ErrorCode.E6004).exists());
  }

  /** Import OptionSet with two Options, sort orders are 2 and 3. */
  @Test
  void testImportOptionSetWithOptions() {
    POST(
            "/metadata",
            "{\"optionSets\":\n"
                + "    [{\"name\": \"Device category\",\"id\": \"RHqFlB1Wm4d\",\"version\":"
                + " 2,\"valueType\": \"TEXT\",\"options\":[{\"id\": \"Uh4HvjK6zg3\"},{\"id\":"
                + " \"BQMei56UBl6\"}]}],\n"
                + "\"options\":\n"
                + "    [{\"code\": \"Vaccine freezer\",\"name\": \"Vaccine freezer\",\"id\":"
                + " \"BQMei56UBl6\",\"sortOrder\": 5,\"optionSet\":{\"id\": \"RHqFlB1Wm4d\"}},\n"
                + "    {\"code\": \"Icelined refrigerator\",\"name\": \"Icelined"
                + " refrigerator\",\"id\": \"Uh4HvjK6zg3\",\"optionSet\":{\"id\":"
                + " \"RHqFlB1Wm4d\"}}]}")
        .content(HttpStatus.OK);

    JsonObject response =
        GET("/optionSets/{uid}?fields=options[id,sortOrder]", "RHqFlB1Wm4d").content();

    assertEquals(2, response.getObject("options").size());
    assertEquals(0, response.getNumber("options[0].sortOrder").intValue());
    assertEquals(1, response.getNumber("options[1].sortOrder").intValue());
    assertEquals("Uh4HvjK6zg3", response.getString("options[0].id").string());
    assertEquals("BQMei56UBl6", response.getString("options[1].id").string());
  }

  /** Import OptionSet with two Options, one has sortOrder and the other doesn't */
  @Test
  void testImportOptionSetWithOptionsOneSortOrder() {
    POST(
            "/metadata",
            "{\"optionSets\":\n"
                + "    [{\"name\": \"Device category\",\"id\": \"RHqFlB1Wm4d\",\"version\":"
                + " 2,\"valueType\": \"TEXT\",\"options\":[{\"id\": \"Uh4HvjK6zg3\"},{\"id\":"
                + " \"BQMei56UBl6\"}]}],\n"
                + "\"options\":\n"
                + "    [{\"code\": \"Vaccine freezer\",\"name\": \"Vaccine freezer\",\"id\":"
                + " \"BQMei56UBl6\",\"optionSet\":{\"id\": \"RHqFlB1Wm4d\"}},\n"
                + "    {\"code\": \"Icelined refrigerator\",\"name\": \"Icelined"
                + " refrigerator\",\"id\": \"Uh4HvjK6zg3\",\"sortOrder\": 3,\"optionSet\":{\"id\":"
                + " \"RHqFlB1Wm4d\"}}]}")
        .content(HttpStatus.OK);

    JsonObject response =
        GET("/optionSets/{uid}?fields=options[id,sortOrder]", "RHqFlB1Wm4d").content();

    assertEquals(2, response.getObject("options").size());
    assertNotNull(response.get("options[0].sortOrder"));
    assertNotNull(response.get("options[1].sortOrder"));
  }

  /** Import OptionSet with two Options, both doesn't have sortOrder */
  @Test
  void testImportOptionSetWithOptionsNoSortOrder() {
    POST(
            "/metadata",
            "{\"optionSets\":\n"
                + "    [{\"name\": \"Device category\",\"id\": \"RHqFlB1Wm4d\",\"version\":"
                + " 2,\"valueType\": \"TEXT\",\"options\":[{\"id\": \"BQMei56UBl6\"},{\"id\":"
                + " \"Uh4HvjK6zg3\"}]}],\n"
                + "\"options\":\n"
                + "    [{\"code\": \"Vaccine freezer\",\"name\": \"Vaccine freezer\",\"id\":"
                + " \"BQMei56UBl6\",\"optionSet\":{\"id\": \"RHqFlB1Wm4d\"}},\n"
                + "    {\"code\": \"Icelined refrigerator\",\"name\": \"Icelined"
                + " refrigerator\",\"id\": \"Uh4HvjK6zg3\",\"optionSet\":{\"id\":"
                + " \"RHqFlB1Wm4d\"}}]}")
        .content(HttpStatus.OK);

    JsonObject response =
        GET("/optionSets/{uid}?fields=options[id,sortOrder]", "RHqFlB1Wm4d").content();

    assertEquals(2, response.getObject("options").size());
    assertEquals(0, response.getNumber("options[0].sortOrder").intValue());
    assertEquals("BQMei56UBl6", response.getString("options[0].id").string());
    assertNotNull(response.get("options[1].sortOrder"));
    assertEquals("Uh4HvjK6zg3", response.getString("options[1].id").string());
    assertEquals(1, response.getNumber("options[1].sortOrder").intValue());

    POST(
            "/metadata",
            "{\"optionSets\":\n"
                + "    [{\"name\": \"Device category\",\"id\": \"RHqFlB1Wm4d\",\"version\":"
                + " 2,\"valueType\": \"TEXT\",\"options\":[{\"id\": \"Uh4HvjK6zg3\"},{\"id\":"
                + " \"BQMei56UBl6\"}]}],\n"
                + "\"options\":\n"
                + "    [{\"code\": \"Icelined refrigerator\",\"name\": \"Icelined"
                + " refrigerator\",\"id\": \"Uh4HvjK6zg3\",\"optionSet\":{\"id\":"
                + " \"RHqFlB1Wm4d\"}},\n"
                + "    {\"code\": \"Vaccine freezer\",\"name\": \"Vaccine freezer\",\"id\":"
                + " \"BQMei56UBl6\",\"optionSet\":{\"id\": \"RHqFlB1Wm4d\"}}]}")
        .content(HttpStatus.OK);

    response = GET("/optionSets/{uid}?fields=options[id,sortOrder]", "RHqFlB1Wm4d").content();
    assertEquals("Uh4HvjK6zg3", response.getString("options[0].id").string());
    assertEquals("BQMei56UBl6", response.getString("options[1].id").string());
  }

  /** Import OptionSet with two Options, both have same sortOrder */
  @Test
  void testImportOptionSetWithOptionsDuplicateSortOrder() {
    POST(
            "/metadata",
            "{\"optionSets\":\n"
                + "    [{\"name\": \"Device category\",\"id\": \"RHqFlB1Wm4d\",\"version\":"
                + " 2,\"valueType\": \"TEXT\",\"options\":[{\"id\": \"Uh4HvjK6zg3\"},{\"id\":"
                + " \"BQMei56UBl6\"}]}],\n"
                + "\"options\":\n"
                + "    [{\"code\": \"Vaccine freezer\",\"name\": \"Vaccine freezer\",\"sortOrder\":"
                + " 2,\"id\": \"BQMei56UBl6\",\"optionSet\":{\"id\": \"RHqFlB1Wm4d\"}},\n"
                + "    {\"code\": \"Icelined refrigerator\",\"name\": \"Icelined"
                + " refrigerator\",\"sortOrder\": 2,\"id\": \"Uh4HvjK6zg3\",\"optionSet\":{\"id\":"
                + " \"RHqFlB1Wm4d\"}}]}")
        .content(HttpStatus.OK);

    JsonObject response =
        GET("/optionSets/{uid}?fields=options[id,sortOrder]", "RHqFlB1Wm4d").content();

    assertEquals(2, response.getObject("options").size());
    assertNotNull(response.get("options[0].sortOrder"));
    assertNotNull(response.get("options[1].sortOrder"));
  }

  @Test
  void testImportOptionSetWithNoLinkOptions() {
    POST(
            "/metadata",
            "{\"optionSets\":\n"
                + "    [{\"name\": \"Device category\",\"id\": \"RHqFlB1Wm4d\",\"version\":"
                + " 2,\"valueType\": \"TEXT\"}],\n"
                + "\"options\":\n"
                + "    [{\"code\": \"Vaccine freezer\",\"name\": \"Vaccine freezer\",\"sortOrder\":"
                + " 2,\"id\": \"BQMei56UBl6\",\"optionSet\":{\"id\": \"RHqFlB1Wm4d\"}},\n"
                + "    {\"code\": \"Icelined refrigerator\",\"name\": \"Icelined"
                + " refrigerator\",\"sortOrder\": 3,\"id\": \"Uh4HvjK6zg3\",\"optionSet\":{\"id\":"
                + " \"RHqFlB1Wm4d\"}}]}")
        .content(HttpStatus.OK);

    JsonObject response =
        GET("/optionSets/{uid}?fields=options[id,sortOrder]", "RHqFlB1Wm4d").content();

    assertEquals(2, response.getObject("options").size());
    assertNotNull(response.get("options[0].sortOrder"));
    assertNotNull(response.get("options[1].sortOrder"));
  }

  @Test
  @DisplayName(
      "Should not include null objects in collection Category.categorycombos or"
          + " CategoryCombo.categories after importing")
  void testImportCategoryComboAndCategory() {
    POST("/metadata", Path.of("metadata/category_and_categorycombo.json")).content(HttpStatus.OK);
    JsonMixed response = GET("/categories/{uid}?fields=id,categoryCombos", "IjOK1aXkjVO").content();
    JsonList<JsonObject> catCombos = response.getList("categoryCombos", JsonObject.class);
    assertNotNull(catCombos);
    assertFalse(catCombos.stream().anyMatch(JsonValue::isNull));

    response = GET("/categoryCombos/{uid}?fields=id,categoryCombos", "TIAbMD7ETV6").content();
    JsonList<JsonObject> categories = response.getList("categories", JsonObject.class);
    assertNotNull(categories);
    assertFalse(categories.stream().anyMatch(JsonValue::isNull));
  }

  @Test
  void testImportDashboardWithInvalidLayout_UpdateFlow() {
    JsonImportSummary createReport =
        POST("/metadata", Path.of("dashboard/import_dashboard_with_valid_layout.json"))
            .content(HttpStatus.OK)
            .get("response")
            .as(JsonImportSummary.class);

    assertEquals("OK", createReport.getStatus());
    assertEquals(1, createReport.getStats().getCreated());
    assertEquals(0, createReport.getStats().getIgnored());
    assertEquals(0, createReport.getStats().getUpdated());
    assertEquals(1, createReport.getStats().getTotal());

    JsonImportSummary updateReport =
        POST("/metadata", Path.of("dashboard/import_dashboard_with_invalid_layout.json"))
            .content(HttpStatus.CONFLICT)
            .get("response")
            .as(JsonImportSummary.class);

    assertEquals("ERROR", updateReport.getStatus());
    assertEquals(0, updateReport.getStats().getCreated());
    assertEquals(1, updateReport.getStats().getIgnored());
    assertEquals(0, updateReport.getStats().getUpdated());
    assertEquals(1, updateReport.getStats().getTotal());
  }

  @Test
  void testImportDashboardWithValidLayout_CreateFlow() {
    JsonImportSummary report =
        POST("/metadata", Path.of("dashboard/import_dashboard_with_valid_layout.json"))
            .content(HttpStatus.OK)
            .get("response")
            .as(JsonImportSummary.class);

    assertEquals("OK", report.getStatus());
    assertEquals(1, report.getStats().getCreated());
    assertEquals(0, report.getStats().getIgnored());
    assertEquals(0, report.getStats().getUpdated());
    assertEquals(1, report.getStats().getTotal());
  }

  @Test
  void testImportDashboardWithInvalidLayout_CreateFlow() {
    JsonImportSummary report =
        POST("/metadata", Path.of("dashboard/import_dashboard_with_invalid_layout.json"))
            .content(HttpStatus.CONFLICT)
            .get("response")
            .as(JsonImportSummary.class);

    assertEquals("ERROR", report.getStatus());
    assertEquals(0, report.getStats().getCreated());
    assertEquals(1, report.getStats().getIgnored());
    assertEquals(0, report.getStats().getUpdated());
    assertEquals(1, report.getStats().getTotal());
  }

  @Test
  @DisplayName("Export user metadata with skipSharing option returns expected fields")
  void exportUserWithSkipSharing() {
    // when users are exported including the skipSharing option
    JsonObject user =
        GET("/metadata.json?skipSharing=true&download=true&users=true")
            .content(HttpStatus.OK)
            .getArray("users")
            .getObject(0);

    // then the returned users should have the following fields present
    assertTrue(user.exists());
    assertTrue(user.getString("username").exists());
    assertTrue(user.getString("userRoles").exists());
  }

  @Test
  void testImportWithInvalidCreatedBy() {
    JsonMixed report =
        POST(
                "/metadata",
                "{\"optionSets\":\n"
                    + "    [{\"name\": \"Device category\",\"id\": \"RHqFlB1Wm4d\",\"version\":"
                    + " 2,\"valueType\": \"TEXT\",\"createdBy\": \"invalid\"}]}")
            .content(HttpStatus.OK);

    assertNotNull(report.get("response"));

    JsonMixed optionSet = GET("/optionSets/{uid}", "RHqFlB1Wm4d").content(HttpStatus.OK);
    assertTrue(optionSet.get("createdBy").exists());
  }

  @Test
  void testImportWithInvalidCreatedByAndSkipSharing() {
    JsonMixed report =
        POST(
                "/metadata?skipSharing=true",
                "{\"optionSets\":\n"
                    + "    [{\"name\": \"Device category\",\"id\": \"RHqFlB1Wm4d\",\"version\":"
                    + " 2,\"valueType\": \"TEXT\",\"createdBy\": \"invalid\"}]}")
            .content(HttpStatus.OK);

    assertNotNull(report.get("response"));

    JsonMixed optionSet = GET("/optionSets/{uid}", "RHqFlB1Wm4d").content(HttpStatus.OK);
    assertTrue(optionSet.get("createdBy").exists());
  }

  /**
   * After upgrading Spring 6.1 this test failed. The reason is the DataElementDeletionHandler use a
   * JDBC template to execute the exists query and this query doesn't see the changes made in the
   * main test transaction. In result, deletion event is not vetoed.
   */
  @Disabled
  @DisplayName(
      "Should return error in import report if deleting object is referenced by other object")
  void testDeleteWithException() {
    POST(
            "/metadata",
"""
{'optionSets':
    [{'name': 'Device category','id': 'RHqFlB1Wm4d','version': 2,'valueType': 'TEXT'}]
,'dataElements':
[{'name':'test DataElement with OptionSet', 'shortName':'test DataElement', 'aggregationType':'SUM','domainType':'AGGREGATE','categoryCombo':{'id':'bjDvmb4bfuf'},'valueType':'NUMBER','optionSet':{'id':'RHqFlB1Wm4d'}
}]}""")
        .content(HttpStatus.OK);
    JsonMixed response =
        POST(
                "/metadata?importStrategy=DELETE",
                """
                {'optionSets':
                [{'name': 'Device category','id': 'RHqFlB1Wm4d','version': 2,'valueType': 'TEXT'}]}""")
            .content(HttpStatus.CONFLICT);
    JsonImportSummary report = response.get("response").as(JsonImportSummary.class);
    assertEquals(0, report.getStats().getDeleted());
    assertEquals(1, report.getStats().getIgnored());
    assertEquals(
        "Object could not be deleted because it is associated with another object: DataElement",
        report.findErrorReport(ErrorCode.E4030).getMessage());
  }

  @Test()
  @DisplayName("Should not return error E6305 when PATCH any property of an AggregateDataExchange")
  void testPatchAggregateDataExchange() {
    POST("/metadata/", Path.of("metadata/aggregate_data_exchange.json")).content(HttpStatus.OK);
    PATCH(
            "/aggregateDataExchanges/PnWccbwCJLQ",
            Body(
                "[{'op': 'replace', 'path': '/name', 'value': 'External basic auth data exchange"
                    + " updated'}]"))
        .content(HttpStatus.OK);

    JsonObject object =
        GET("/aggregateDataExchanges/PnWccbwCJLQ").content(HttpStatus.OK).as(JsonObject.class);
    assertEquals("External basic auth data exchange updated", object.getString("name").string());
  }

  @Test
  @DisplayName("Should keep the target access token when PUT an AggregateDataExchange without it")
  void testPutAggregateDataExchangeKeepsAccessToken() {
    POST("/metadata/", Path.of("metadata/aggregate_data_exchange.json")).content(HttpStatus.OK);
    JsonObject exchange =
        GET("/aggregateDataExchanges/VpQ4qVEseyM").content(HttpStatus.OK).as(JsonObject.class);
    assertFalse(exchange.getObject("target").getObject("api").has("accessToken"));

    String body =
        exchange.toJson().replace("\"orgUnitIdScheme\":\"UID\"", "\"orgUnitIdScheme\":\"CODE\"");
    PUT("/aggregateDataExchanges/VpQ4qVEseyM", body).content(HttpStatus.OK);

    AggregateDataExchange updated = manager.get(AggregateDataExchange.class, "VpQ4qVEseyM");
    assertEquals(IdProperty.CODE, updated.getTarget().getRequest().getOrgUnitIdScheme());
    assertTrue(updated.getTarget().getApi().isAccessTokenAuth(), "update removed the token");
  }

  @Test
  @DisplayName("Should require the access token when PUT changes the AggregateDataExchange URL")
  void testPutAggregateDataExchangeWithNewUrlRequiresAccessToken() {
    POST("/metadata/", Path.of("metadata/aggregate_data_exchange.json")).content(HttpStatus.OK);
    String body =
        GET("/aggregateDataExchanges/VpQ4qVEseyM")
            .content(HttpStatus.OK)
            .toJson()
            .replace("https://play.dhis2.org/2.38.1", "https://other.example.org");

    JsonImportSummary report =
        PUT("/aggregateDataExchanges/VpQ4qVEseyM", body)
            .content(HttpStatus.CONFLICT)
            .get("response")
            .as(JsonImportSummary.class);
    assertNotNull(report.findErrorReport(ErrorCode.E6305));

    Api api = manager.get(AggregateDataExchange.class, "VpQ4qVEseyM").getTarget().getApi();
    assertEquals("https://play.dhis2.org/2.38.1", api.getUrl());
    assertTrue(api.isAccessTokenAuth());
  }

  @Test
  @DisplayName("Should keep the target password when PATCH an AggregateDataExchange")
  void testPatchAggregateDataExchangeKeepsPassword() {
    POST("/metadata/", Path.of("metadata/aggregate_data_exchange.json")).content(HttpStatus.OK);
    PATCH(
            "/aggregateDataExchanges/PnWccbwCJLQ",
            Body("[{'op': 'replace', 'path': '/name', 'value': 'Renamed exchange'}]"))
        .content(HttpStatus.OK);

    Api api = manager.get(AggregateDataExchange.class, "PnWccbwCJLQ").getTarget().getApi();
    assertEquals(
        "Renamed exchange", manager.get(AggregateDataExchange.class, "PnWccbwCJLQ").getName());
    assertTrue(api.isBasicAuth(), "update removed the password");
  }

  @Test
  @DisplayName("Should return conflict when source request visualization is not a valid UID")
  void testSourceRequestVisualizationInvalidUid() {
    JsonWebMessage message =
        assertWebMessage(
            HttpStatus.CONFLICT,
            POST(
                "/metadata/",
                "{'aggregateDataExchanges': [{'id': 'iFOyIpQciyk', 'name': 'Test exchange',"
                    + "'source': {'requests': [{'name': 'R1', 'visualization': '1nvalidUid',"
                    + "'dx': ['fbfJHSPpUQD'], 'pe': ['202201'], 'ou': ['ImspTQPwCqd']}]},"
                    + "'target': {'type': 'INTERNAL'}}]}"));
    assertTrue(message.getMessage().contains("1nvalidUid"));
  }

  @Test
  @DisplayName(
      "Should return error E6305 if create a new AggregateDataExchange without authentication"
          + " details")
  void testCreateAggregateDataExchangeWithoutAuthentication() {
    JsonImportSummary report =
        POST("/metadata/", Path.of("metadata/aggregate_data_exchange_no_auth.json"))
            .content(HttpStatus.CONFLICT)
            .get("response")
            .as(JsonImportSummary.class);
    assertEquals(
        "Aggregate data exchange target API must specify either access token or username and"
            + " password",
        report.findErrorReport(ErrorCode.E6305).getMessage());
  }

  @Test
  @DisplayName(
      "Should return error if user doesn't have Data Write permission for given"
          + " AggregateDataExchange")
  void testAggregateDataExchangeFail() {
    POST("/metadata/", Path.of("metadata/aggregate_data_exchange.json")).content(HttpStatus.OK);
    User userA = createAndAddUser("UserA");
    PATCH(
            "/aggregateDataExchanges/iFOyIpQciyk",
            """
            [{"op":"add", "path":"/sharing",
            "value":{"owner": "GOLswS44mh8",
              "public": "rw------",
              "users": {"%s": {"id": "%s", "access": "rw------"}}}}]"""
                .formatted(userA.getUid(), userA.getUid()))
        .content(HttpStatus.OK);
    injectSecurityContext(UserDetails.fromUser(userA));
    JsonTypeReport typeReport =
        POST("/aggregateDataExchanges/iFOyIpQciyk/exchange")
            .content(HttpStatus.CONFLICT)
            .get("response")
            .as(JsonTypeReport.class);
    JsonImportSummary report = typeReport.getImportSummaries().get(0).as(JsonImportSummary.class);
    assertEquals("ERROR", report.getStatus());
    assertEquals(
        "User has no data write access for AggregateDataExchange: Internal data exchange",
        report.getString("description").string());
  }

  @Test
  @DisplayName("Should not insert duplicate translation records when updating object")
  void testUpdateObjectWithTranslation() {
    POST(
            "/metadata",
            "{\"optionSets\":\n"
                + "    [{\"name\": \"Device category\",\"id\": \"RHqFlB1Wm4d\",\"version\":"
                + " 2,\"valueType\": \"TEXT\", \"translations\":[{\n"
                + "      \"locale\": \"en_GB\",\n"
                + "      \"property\": \"NAME\",\n"
                + "      \"value\": \"Device category 1\"\n"
                + "    }]}]}")
        .content(HttpStatus.OK);

    POST(
            "/metadata",
            "{\"optionSets\":\n"
                + "    [{\"name\": \"Device category\",\"id\": \"RHqFlB1Wm4d\",\"version\":"
                + " 2,\"valueType\": \"TEXT\", \"translations\":[{\n"
                + "      \"locale\": \"en_GB\",\n"
                + "      \"property\": \"NAME\",\n"
                + "      \"value\": \"Device category 2\"\n"
                + "    }]}]}")
        .content(HttpStatus.OK);

    JsonObject response = GET("/optionSets/{uid}", "RHqFlB1Wm4d").content();

    assertEquals(1, response.getArray("translations").size());
    assertEquals(
        "Device category 2",
        response.getArray("translations").getObject(0).getString("value").string());
  }

  @Test
  @DisplayName(
      "DataElements with default categoryCombo should be present in payload when defaults are"
          + " INCLUDE by default")
  void metadataWithCatComboFieldsIncludingDefaultsTest() {
    CategoryCombo catComboA = createCategoryCombo('A');
    CategoryCombo catComboB = createCategoryCombo('B');
    CategoryCombo catComboC = createCategoryCombo('C');
    categoryService.addCategoryCombo(catComboA);
    categoryService.addCategoryCombo(catComboB);
    categoryService.addCategoryCombo(catComboC);

    setupDataElementsWithCatCombos(catComboA, catComboB, catComboC);

    JsonArray dataElements =
        GET("/metadata?fields=id,name,categoryCombo[id,name]&dataElements=true")
            .content(HttpStatus.OK)
            .getArray("dataElements");

    assertEquals(
        Set.of(catComboA.getUid(), catComboB.getUid(), catComboC.getUid(), "bjDvmb4bfuf"),
        dataElements.stream()
            .map(jde -> jde.as(JsonDataElement.class))
            .map(JsonDataElement::getCategoryCombo)
            .map(JsonIdentifiableObject::getId)
            .collect(Collectors.toSet()),
        "Returned cat combo IDs equal custom cat combos and default cat combo Ids");
  }

  @Test
  @DisplayName(
      "DataElements in payload should not include the default categoryCombo when EXCLUDE used")
  void metadataExcludingDefaultCatComboTest() {
    CategoryCombo catComboA = createCategoryCombo('A');
    CategoryCombo catComboB = createCategoryCombo('B');
    CategoryCombo catComboC = createCategoryCombo('C');
    categoryService.addCategoryCombo(catComboA);
    categoryService.addCategoryCombo(catComboB);
    categoryService.addCategoryCombo(catComboC);

    setupDataElementsWithCatCombos(catComboA, catComboB, catComboC);

    JsonArray dataElements =
        GET("/metadata?fields=id,name,categoryCombo[id,name]&defaults=EXCLUDE&dataElements=true")
            .content(HttpStatus.OK)
            .getArray("dataElements");

    // get map of data elements with/without cat combo
    Map<Boolean, List<JsonValue>> deWithCatCombo =
        dataElements.stream()
            .collect(
                Collectors.partitioningBy(
                    jv -> {
                      JsonDataElement jsonDataElement = jv.as(JsonDataElement.class);
                      return jsonDataElement.getCategoryCombo() != null;
                    }));

    assertEquals(
        3,
        deWithCatCombo.get(true).size(),
        "There should be 3 dataElements with a cat combo field");

    assertEquals(
        1,
        deWithCatCombo.get(false).size(),
        "There should be 1 dataElement without a cat combo field");

    assertEquals(
        Set.of(catComboA.getUid(), catComboB.getUid(), catComboC.getUid()),
        deWithCatCombo.get(true).stream()
            .map(jde -> jde.as(JsonDataElement.class))
            .map(JsonDataElement::getCategoryCombo)
            .map(JsonIdentifiableObject::getId)
            .collect(Collectors.toSet()),
        "Returned cat combo IDs equal custom cat combos Ids only");
  }

  @Test
  @DisplayName("Importing Map with MapView with pre-existing OrgUnitGroupSetDimensions succeeds")
  void importingMapWithMapViewAndOrgUnitGroupSetDimensionsExistingTest() {
    // Given org unit metadata exists
    JsonImportSummary report1 =
        POST("/metadata", Path.of("metadata/metadata_org_unit_group.json"))
            .content()
            .get("response")
            .as(JsonImportSummary.class);
    assertEquals("OK", report1.getStatus());

    // When importing a Map with MapView that references an existing OrgUnitGroupSetDimension
    JsonImportSummary report2 =
        POST("/metadata", Path.of("metadata/metadata_map_mapview.json"))
            .content()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import is successful and the OrgUnitGroupSetDimension is present when retrieved
    assertEquals("OK", report2.getStatus());

    JsonMixed content = GET("/maps/d7x2WOLhCA8").content(HttpStatus.OK);

    assertEquals(
        "J5jldMd8OHv",
        content
            .getArray("mapViews")
            .getObject(0)
            .getArray("organisationUnitGroupSetDimensions")
            .getObject(0)
            .getObject("organisationUnitGroupSet")
            .getString("id")
            .string());

    assertEquals(
        "uYxK4wmcPqA",
        content
            .getArray("mapViews")
            .getObject(0)
            .getArray("organisationUnitGroupSetDimensions")
            .getObject(0)
            .getArray("organisationUnitGroups")
            .getObject(0)
            .getString("id")
            .string());
  }

  @Test
  @DisplayName("Importing Map with MapView with OrgUnitGroupSetDimensions in same import succeeds")
  void importingMapWithMapViewAndOrgUnitGroupSetDimensionsPayloadTest() {
    // When importing a Map with MapView that references OrgUnitGroupSet data in the same import
    JsonImportSummary report =
        POST(
                "/metadata",
                Path.of("metadata/metadata_map_mapview_with_org_unit_group_dimension.json"))
            .content()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import is successful and the OrgUnitGroupSetDimension is present when retrieved
    assertEquals("OK", report.getStatus());

    JsonMixed content = GET("/maps/A7x2WOLhCA8").content(HttpStatus.OK);

    assertEquals(
        "A5jldMd8OHv",
        content
            .getArray("mapViews")
            .getObject(0)
            .getArray("organisationUnitGroupSetDimensions")
            .getObject(0)
            .getObject("organisationUnitGroupSet")
            .getString("id")
            .string());

    assertEquals(
        "AYxK4wmcPqA",
        content
            .getArray("mapViews")
            .getObject(0)
            .getArray("organisationUnitGroupSetDimensions")
            .getObject(0)
            .getArray("organisationUnitGroups")
            .getObject(0)
            .getString("id")
            .string());
  }

  @Test
  @DisplayName(
      "Importing Map with MapView with CategoryOptionGroupSetDimensions in same import succeeds")
  void importingMapWithMapViewAndCategoryOptionGroupSetDimensionsPayloadTest() {
    // When importing a Map with MapView that references CategoryOptionGroupSet data in the same
    // import (as produced by a metadata dependency export)
    JsonImportSummary report =
        POST(
                "/metadata",
                Path.of("metadata/metadata_map_mapview_with_cat_option_group_set_dimension.json"))
            .content()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import is successful and the CategoryOptionGroupSetDimension is present when
    // retrieved
    assertEquals("OK", report.getStatus());

    JsonMixed content = GET("/maps/C7x2WOLhCA8").content(HttpStatus.OK);

    assertEquals(
        "C5jldMd8OHv",
        content
            .getArray("mapViews")
            .getObject(0)
            .getArray("categoryOptionGroupSetDimensions")
            .getObject(0)
            .getObject("categoryOptionGroupSet")
            .getString("id")
            .string());

    assertEquals(
        "CYxK4wmcPqA",
        content
            .getArray("mapViews")
            .getObject(0)
            .getArray("categoryOptionGroupSetDimensions")
            .getObject(0)
            .getArray("categoryOptionGroups")
            .getObject(0)
            .getString("id")
            .string());
  }

  @Test
  @DisplayName("Partial import (update) with expected CategoryOptionCombos should succeed")
  void partialImportExpectedCocsTest() {
    // Given category metadata exists
    POST("/metadata", CAT_METADATA_IMPORT).content(HttpStatus.OK);

    // When only importing (update) COCs that match the expected COC state
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/partial_cat_model_expected_cocs.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import is successful and the COCs show as updated
    assertEquals("OK", report.getStatus());
    assertEquals(4, report.getStats().getUpdated());

    // And triggering auto generation has no effect on the existing COCs
    POST("/maintenance/categoryOptionComboUpdate/categoryCombo/CatComUida1").content(HttpStatus.OK);

    GET("/categoryOptionCombos/CocUid000a1").content(HttpStatus.OK);
    GET("/categoryOptionCombos/CocUid000a2").content(HttpStatus.OK);
    GET("/categoryOptionCombos/CocUid000a3").content(HttpStatus.OK);
    GET("/categoryOptionCombos/CocUid000a4").content(HttpStatus.OK);
  }

  @Test
  @DisplayName(
      "Updating CategoryOptionCombo ignoreApproval field should succeed when expected CategoryOptionCombos provided")
  void updateCocsIgnoreApprovalTest() {
    // Given category metadata exists
    POST("/metadata", CAT_METADATA_IMPORT).content(HttpStatus.OK);

    // And the ignoreApproval field is 'false'
    assertFalse(
        GET("/categoryOptionCombos/CocUid000a1")
            .content(HttpStatus.OK)
            .as(JsonCategoryOptionCombo.class)
            .getIgnoreApproval());

    // When importing (update) COCs with a new value for the field 'ignoreApproval'
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/update_cocs_ignore_approval.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import is successful and the COCs show as updated
    assertEquals("OK", report.getStatus());
    assertEquals(4, report.getStats().getUpdated());

    // And the new value of true is present
    assertTrue(
        GET("/categoryOptionCombos/CocUid000a1")
            .content(HttpStatus.OK)
            .as(JsonCategoryOptionCombo.class)
            .getIgnoreApproval());
  }

  @Test
  @DisplayName("Updating a CategoryOptionCombo's CategoryCombo should fail")
  void updateCocCcTest() {
    // Given category metadata exists
    POST("/metadata", CAT_METADATA_IMPORT).content(HttpStatus.OK);

    // When updating a COC's CC
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/update_coc_cc.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import fails and the COCs show as ignored
    assertEquals("ERROR", report.getStatus());
    assertEquals(0, report.getStats().getUpdated());
    assertEquals(2, report.getStats().getIgnored());

    JsonTypeReport typeReport = report.getTypeReport(CategoryOptionCombo.class);
    JsonErrorReport errorReport = getFirstErrorReport(typeReport);
    assertNotNull(errorReport, "Expecting an error report in the import report");
    String errorMessage = errorReport.getMessage();
    assertNotNull(errorMessage, "Expecting an error message in the import report");
    assertEquals(
        "Importing 0 CategoryOptionCombos does not match the expected amount of 4 for CategoryCombo CatComUida1",
        errorMessage);
  }

  @Test
  @DisplayName("Updating a CategoryOptionCombo's CategoryOption should fail")
  void updateCocCoTest() {
    // Given category metadata exists
    POST("/metadata", CAT_METADATA_IMPORT).content(HttpStatus.OK);

    // When updating a COC's COs
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/update_coc_co.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import fails and the COCs show as ignored
    assertEquals("ERROR", report.getStatus());
    assertEquals(0, report.getStats().getUpdated());
    assertEquals(5, report.getStats().getIgnored());

    JsonTypeReport typeReport = report.getTypeReport(CategoryOptionCombo.class);
    JsonErrorReport errorReport = getFirstErrorReport(typeReport);
    assertNotNull(errorReport, "Expecting an error report in the import report");
    String errorMessage = errorReport.getMessage();
    assertNotNull(errorMessage, "Expecting an error message in the import report");
    String unexpectedPart = errorMessage.substring(0, errorMessage.indexOf('.'));
    String expectedPart = errorMessage.substring(errorMessage.indexOf('.'));

    assertTrue(
        unexpectedPart.contains("Unexpected CategoryOptionCombo provided with CategoryOptions"));
    assertTrue(unexpectedPart.contains("CatOptUida1"));
    assertTrue(unexpectedPart.contains("CatOptU8888"));
    assertTrue(unexpectedPart.contains("CatComUida1"));

    assertTrue(
        expectedPart.contains("Missing expected CategoryOptionCombos with CategoryOption sets"));
    assertTrue(expectedPart.contains("CatOptUida1"));
    assertTrue(expectedPart.contains("CatOptUida3"));
  }

  @Test
  @DisplayName("Importing (update) expected CategoryOptionCombos should succeed")
  void importExpectedCocsTest() {
    // Given category metadata exists
    POST("/metadata", CAT_METADATA_IMPORT).content(HttpStatus.OK);

    // And 5 COCs now exist
    assertEquals(
        5,
        GET("/categoryOptionCombos?gist=false")
            .content(HttpStatus.OK)
            .getObject("pager")
            .getNumber("total")
            .intValue());

    // When importing (update) COCs (full cat model) that match the expected COC state
    JsonImportSummary report =
        POST("/metadata", CAT_METADATA_IMPORT)
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import is successful and the COCs show as updated
    assertEquals("OK", report.getStatus());
    assertEquals(11, report.getStats().getUpdated());

    // And triggering auto generation has no effect on the existing COCs
    POST("/maintenance/categoryOptionComboUpdate/categoryCombo/CatComUida1").content(HttpStatus.OK);

    GET("/categoryOptionCombos/CocUid000a1").content(HttpStatus.OK);
    GET("/categoryOptionCombos/CocUid000a2").content(HttpStatus.OK);
    GET("/categoryOptionCombos/CocUid000a3").content(HttpStatus.OK);
    GET("/categoryOptionCombos/CocUid000a4").content(HttpStatus.OK);

    // And no extra COCs have been generated unknowingly in the system
    assertEquals(
        5,
        GET("/categoryOptionCombos?gist=false")
            .content(HttpStatus.OK)
            .getObject("pager")
            .getNumber("total")
            .intValue());
  }

  @Test
  @DisplayName("Importing (update) expected number, but invalid CategoryOptionCombos, should fail")
  void importExpectedCocsDifferentTest() {
    // Given category metadata exists
    POST("/metadata", CAT_METADATA_IMPORT).content(HttpStatus.OK);

    // When importing COCs that match expected number, but differ from the expected COC state
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/cat_model_expected_num_but_invalid_cocs.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import fails
    assertEquals("ERROR", report.getStatus());
    assertEquals(0, report.getStats().getUpdated());
    assertEquals(11, report.getStats().getIgnored());

    JsonTypeReport typeReport = report.getTypeReport(CategoryOptionCombo.class);
    JsonErrorReport errorReport = getFirstErrorReport(typeReport);
    assertNotNull(errorReport, "Expecting an error report in the import report");
    String errorMessage = errorReport.getMessage();
    assertNotNull(errorMessage, "Expecting an error message in the import report");
    String unexpectedPart = errorMessage.substring(0, errorMessage.indexOf('.'));
    String expectedPart = errorMessage.substring(errorMessage.indexOf('.'));

    assertTrue(
        unexpectedPart.contains("Unexpected CategoryOptionCombo provided with CategoryOptions"));
    assertTrue(unexpectedPart.contains("CatOptUida1"));
    assertTrue(unexpectedPart.contains("CatOptUida2"));
    assertTrue(unexpectedPart.contains("CatComUida1"));

    assertTrue(
        expectedPart.contains("Missing expected CategoryOptionCombos with CategoryOption sets"));
    assertTrue(expectedPart.contains("CatOptUida1"));
    assertTrue(expectedPart.contains("CatOptUida4"));
  }

  /**
   * This test scenario can be viewed as both (i) importing new duplicate COCs or (ii) updating
   * existing COCs UIDs. The important thing is that the CategoryCombo and CategoryOptions are the
   * same as an existing set of COCs
   */
  @Test
  @DisplayName("Importing existing CategoryOptionCombos with new UIDs should fail")
  void importExistingCocsUpdateUidsFailTest() {
    // Given category metadata exists
    POST("/metadata", CAT_METADATA_IMPORT).content(HttpStatus.OK);

    // When importing COCs that are viewed as duplicates
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/update_existing_cocs_uids.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import fails
    assertEquals("ERROR", report.getStatus());
    assertEquals(0, report.getStats().getUpdated());
    assertEquals(0, report.getStats().getCreated());
    assertEquals(4, report.getStats().getIgnored());

    JsonTypeReport typeReport = report.getTypeReport(CategoryOptionCombo.class);
    JsonErrorReport errorReport = getFirstErrorReport(typeReport);
    assertNotNull(errorReport, "Expecting an error report in the import report");
    String errorMessage = errorReport.getMessage();
    assertNotNull(errorMessage, "Expecting an error message in the import report");
    String invalidCoc = errorMessage.substring(0, errorMessage.indexOf('.'));
    String existingCoc = errorMessage.substring(errorMessage.indexOf('.'));

    assertTrue(
        invalidCoc.contains(
            "Provided CategoryOptionCombo CocUid000a5 cannot be processed (potential duplicate)"));
    assertTrue(existingCoc.contains("CocUid000a1"));
    assertTrue(existingCoc.contains("CatComUida1"));
    assertTrue(existingCoc.contains("CatOptUida1"));
    assertTrue(existingCoc.contains("CatOptUida3"));
  }

  @Test
  @DisplayName("Importing (update) fewer CategoryOptionCombos than expected should fail")
  void importFewerCocsTest() {
    // Given category metadata exists
    POST("/metadata", CAT_METADATA_IMPORT).content(HttpStatus.OK);

    // When importing COCs that do not match the expected COC state (3 supplied, 4 expected)
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/cat_model_fewer_cocs.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import fails and the COCs show as ignored
    assertEquals("ERROR", report.getStatus());
    assertEquals(10, report.getStats().getIgnored());
    JsonTypeReport typeReport = report.getTypeReport(CategoryOptionCombo.class);
    JsonErrorReport errorReport = getFirstErrorReport(typeReport);
    assertEquals(
        "Importing 3 CategoryOptionCombos does not match the expected amount of 4 for CategoryCombo CatComUida1",
        errorReport.getMessage());
  }

  @Test
  @DisplayName("partial importing (update) fewer CategoryOptionCombos than expected should fail")
  void partialImportFewerCocsTest() {
    // Given category metadata exists
    POST("/metadata", CAT_METADATA_IMPORT).content(HttpStatus.OK);

    // When only importing COCs that do not match the expected COC state (3 supplied, 4 expected)
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/partial_cat_model_fewer_cocs.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import fails and the COCs show as ignored
    assertEquals("ERROR", report.getStatus());
    assertEquals(3, report.getStats().getIgnored());
    JsonTypeReport typeReport = report.getTypeReport(CategoryOptionCombo.class);
    JsonErrorReport errorReport = getFirstErrorReport(typeReport);
    assertEquals(
        "Importing 3 CategoryOptionCombos does not match the expected amount of 4 for CategoryCombo CatComUida1",
        errorReport.getMessage());
  }

  @Test
  @DisplayName("Importing (update) more CategoryOptionCombos than expected should fail")
  void importMoreCocsTest() {
    // Given category metadata exists
    POST("/metadata", CAT_METADATA_IMPORT).content(HttpStatus.OK);

    // When importing COCs that do not match the expected COC state (5 supplied, 4 expected)
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/cat_model_more_cocs.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import fails and the COCs show as ignored
    assertEquals("ERROR", report.getStatus());
    assertEquals(12, report.getStats().getIgnored());
    JsonTypeReport typeReport = report.getTypeReport(CategoryOptionCombo.class);
    JsonErrorReport errorReport = getFirstErrorReport(typeReport);
    assertEquals(
        "Importing 5 CategoryOptionCombos does not match the expected amount of 4 for CategoryCombo CatComUida1",
        errorReport.getMessage());
  }

  @Test
  @DisplayName("Importing (create) expected CategoryOptionCombos should succeed")
  void importCreateExpectedCocsTest() {
    // When importing COCs that match the generated COC state
    JsonImportSummary report =
        POST("/metadata", CAT_METADATA_IMPORT)
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import is successful and the COCs show as created (4 cocs + 7 other metadata)
    assertEquals("OK", report.getStatus());
    assertEquals(11, report.getStats().getCreated());

    // And triggering auto generation has no effect on the existing COCs
    POST("/maintenance/categoryOptionComboUpdate/categoryCombo/CatComUida1").content(HttpStatus.OK);

    GET("/categoryOptionCombos/CocUid000a1").content(HttpStatus.OK);
    GET("/categoryOptionCombos/CocUid000a2").content(HttpStatus.OK);
    GET("/categoryOptionCombos/CocUid000a3").content(HttpStatus.OK);
    GET("/categoryOptionCombos/CocUid000a4").content(HttpStatus.OK);
  }

  @Test
  @DisplayName(
      "Importing (create) expected number, but with duplicate CategoryOptionCombo, should fail")
  void importExpectedCocsDifferentCreateTest() {
    // When importing COCs that match expected number, but differ from the generated COC state
    JsonImportSummary report =
        POST(
                "/metadata",
                Path.of("metadata/category/cat_model_expected_num_but_duplicate_cocs.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import fails
    assertEquals("ERROR", report.getStatus());
    assertEquals(0, report.getStats().getUpdated());
    assertEquals(11, report.getStats().getIgnored());

    JsonTypeReport typeReport = report.getTypeReport(CategoryOptionCombo.class);
    JsonErrorReport errorReport = getFirstErrorReport(typeReport);
    assertNotNull(errorReport, "Expecting an error report in the import report");
    String errorMessage = errorReport.getMessage();
    assertNotNull(errorMessage, "Expecting an error message in the import report");
    String unexpectedPart = errorMessage.substring(0, errorMessage.indexOf('.'));
    String expectedPart = errorMessage.substring(errorMessage.indexOf('.'));

    assertTrue(
        unexpectedPart.contains("Unexpected CategoryOptionCombo provided with CategoryOptions"));
    assertTrue(unexpectedPart.contains("CatOptUida1"));
    assertTrue(unexpectedPart.contains("CatOptUida3"));
    assertTrue(unexpectedPart.contains("CatComUida1"));

    assertTrue(
        expectedPart.contains("Missing expected CategoryOptionCombos with CategoryOption sets"));
    assertTrue(expectedPart.contains("CatOptUida2"));
    assertTrue(expectedPart.contains("CatOptUida3"));
  }

  @Test
  @DisplayName("Importing (create) fewer CategoryOptionCombos than expected should fail")
  void importCreateFewerCocsTest() {
    // When importing COCs that do not match the generated COC state (3 supplied, 4 expected)
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/cat_model_fewer_cocs.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import fails and the COCs show as ignored
    assertEquals("ERROR", report.getStatus());
    assertEquals(10, report.getStats().getIgnored());
    assertEquals(0, report.getStats().getCreated());
    JsonTypeReport typeReport = report.getTypeReport(CategoryOptionCombo.class);
    JsonErrorReport errorReport = getFirstErrorReport(typeReport);
    assertEquals(
        "Importing 3 CategoryOptionCombos does not match the expected amount of 4 for CategoryCombo CatComUida1",
        errorReport.getMessage());
  }

  @Test
  @DisplayName("Importing (create) more CategoryOptionCombos than expected should fail")
  void importCreateMoreCocsTest() {
    // When importing COCs that do not match the generated COC state (more supplied)
    JsonImportSummary report =
        POST("/metadata", Path.of("metadata/category/cat_model_more_cocs.json"))
            .contentUnchecked()
            .get("response")
            .as(JsonImportSummary.class);

    // Then the import fails and the COCs show as ignored
    assertEquals("ERROR", report.getStatus());
    assertEquals(12, report.getStats().getIgnored());
    assertEquals(0, report.getStats().getCreated());
    JsonTypeReport typeReport = report.getTypeReport(CategoryOptionCombo.class);
    JsonErrorReport errorReport = getFirstErrorReport(typeReport);
    assertEquals(
        "Importing 5 CategoryOptionCombos does not match the expected amount of 4 for CategoryCombo CatComUida1",
        errorReport.getMessage());
  }

  @Test
  @DisplayName(
      "When removing an Indicator from a DataSet, it should be removed from the DataSet's Sections also")
  void removeDataSetIndicatorTest() {
    // Given a DataSet exists with 2 DataElements, 2 Indicators &
    // 1 Section, which has the same 2 DataElements & 2 Indicators
    POST("/metadata", Path.of("dataset/dataset_with_dataelements_indicators_section.json"))
        .content(HttpStatus.OK);

    JsonDataSet dataSet = GET("/dataSets/dsUid0000x1").content(HttpStatus.OK).as(JsonDataSet.class);
    assertEquals(2, dataSet.getDatSetElements().size());
    assertEquals(2, dataSet.getIndicators().size());
    assertEquals(1, dataSet.getSections().size());
    assertTrue(
        dataSet.getIndicators().stream()
            .map(JsonIdentifiableObject::getId)
            .toList()
            .containsAll(List.of("IndUid000x1", "IndUid000x2")));

    JsonSection section = GET("/sections/SectUid00x1").content(HttpStatus.OK).as(JsonSection.class);
    assertEquals(2, section.getDataElements().size());
    assertEquals(2, section.getIndicators().size());
    assertTrue(
        section.getDataElements().stream()
            .map(JsonIdentifiableObject::getId)
            .toList()
            .containsAll(List.of("DeUid0000x1", "DeUid0000x2")));
    assertTrue(
        section.getIndicators().stream()
            .map(JsonIdentifiableObject::getId)
            .toList()
            .containsAll(List.of("IndUid000x1", "IndUid000x2")));

    // When removing 1 DataElement & 1 Indicator from the DataSet
    POST("/metadata", Path.of("dataset/dataset_remove_dataelement_indicator.json"))
        .content(HttpStatus.OK);

    // Then the DataSet should have only 1 DataElement & 1 Indicator
    JsonDataSet dataSet2 =
        GET("/dataSets/dsUid0000x1").content(HttpStatus.OK).as(JsonDataSet.class);
    assertEquals(1, dataSet2.getDatSetElements().size());
    assertEquals(1, dataSet2.getIndicators().size());
    assertEquals(1, dataSet2.getSections().size());
    assertTrue(
        dataSet2.getIndicators().stream()
            .map(JsonIdentifiableObject::getId)
            .toList()
            .contains("IndUid000x1"));

    // And the Section should also only have 1 DataElement & 1 Indicator
    JsonSection section2 =
        GET("/sections/SectUid00x1").content(HttpStatus.OK).as(JsonSection.class);
    assertEquals(1, section2.getDataElements().size());
    assertEquals(1, section2.getIndicators().size());
    assertTrue(
        section2.getDataElements().stream()
            .map(JsonIdentifiableObject::getId)
            .toList()
            .contains("DeUid0000x1"));
    assertTrue(
        section2.getIndicators().stream()
            .map(JsonIdentifiableObject::getId)
            .toList()
            .contains("IndUid000x1"));
  }

  @Test
  @DisplayName("Imported DataSetElements belong to their DataSet without explicit back-references")
  void importDataSetElementsWithoutBackReferencesTest() {
    DataElement first = createDataElement('A');
    first.setUid("DeUid0000x1");
    DataElement second = createDataElement('B');
    second.setUid("DeUid0000x2");
    manager.save(first);
    manager.save(second);

    String metadata =
        """
        {'dataSets': [{
          'id': 'dsUid0000x1',
          'name': 'test ds 1',
          'shortName': 'test ds 1',
          'periodType': 'Monthly',
          'dataSetElements': [%s]
        }]}
        """;
    String firstElement = "{'dataElement': {'id': 'DeUid0000x1'}}";
    String secondElement = "{'dataElement': {'id': 'DeUid0000x2'}}";

    POST("/metadata", metadata.formatted(firstElement + "," + secondElement))
        .content(HttpStatus.OK);
    startNewRequestSession();

    JsonDataSet dataSet = GET("/dataSets/dsUid0000x1").content(HttpStatus.OK).as(JsonDataSet.class);
    assertEquals(
        Set.of("DeUid0000x1", "DeUid0000x2"),
        dataSet.getDatSetElements().stream()
            .map(element -> element.getDatElement().getId())
            .collect(Collectors.toSet()));

    POST("/metadata", metadata.formatted(firstElement)).content(HttpStatus.OK);
    startNewRequestSession();

    JsonDataSet updated = GET("/dataSets/dsUid0000x1").content(HttpStatus.OK).as(JsonDataSet.class);
    assertEquals(
        List.of("DeUid0000x1"),
        updated.getDatSetElements().stream()
            .map(element -> element.getDatElement().getId())
            .toList());
    assertEquals(
        1L,
        entityManager
            .createQuery("select count(e) from DataSetElement e", Long.class)
            .getSingleResult());
    assertNotNull(manager.get(DataElement.class, "DeUid0000x2"));

    POST("/metadata", metadata.formatted("")).content(HttpStatus.OK);
    startNewRequestSession();

    assertTrue(
        GET("/dataSets/dsUid0000x1")
            .content(HttpStatus.OK)
            .as(JsonDataSet.class)
            .getDatSetElements()
            .isEmpty());
    assertEquals(
        0L,
        entityManager
            .createQuery("select count(e) from DataSetElement e", Long.class)
            .getSingleResult());
    assertNotNull(manager.get(DataElement.class, "DeUid0000x1"));
  }

  @Test
  void testSaveNotificationTemplateWithDeliveryChannels() {
    POST("/metadata", Path.of("program/program_notification_template.json")).content(HttpStatus.OK);
    JsonObject template =
        GET("/programNotificationTemplates/uivYkvFEOss")
            .content(HttpStatus.OK)
            .as(JsonObject.class);
    assertNotNull(template);
    assertEquals(1, template.getArray("deliveryChannels").size());

    // Update the template with an additional delivery channel
    POST("/metadata", Path.of("program/program_notification_template_update.json"))
        .content(HttpStatus.OK);
    template =
        GET("/programNotificationTemplates/uivYkvFEOss")
            .content(HttpStatus.OK)
            .as(JsonObject.class);
    assertNotNull(template);
    assertEquals(2, template.getArray("deliveryChannels").size());
  }

  private void setupDataElementsWithCatCombos(CategoryCombo... categoryCombos) {
    DataElement deA = createDataElement('A', categoryCombos[0]);
    DataElement deB = createDataElement('B', categoryCombos[1]);
    DataElement deC = createDataElement('C', categoryCombos[2]);
    DataElement deZ = createDataElement('Z');
    dataElementService.addDataElement(deA);
    dataElementService.addDataElement(deB);
    dataElementService.addDataElement(deC);
    dataElementService.addDataElement(deZ);
  }

  public static JsonErrorReport getFirstErrorReport(JsonTypeReport typeReport) {
    return typeReport.getObjectReports().stream().findFirst().stream()
        .flatMap(or -> or.getErrorReports().stream())
        .findFirst()
        .orElse(null);
  }
}
