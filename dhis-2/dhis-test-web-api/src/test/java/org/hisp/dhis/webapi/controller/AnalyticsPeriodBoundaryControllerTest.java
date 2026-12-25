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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManagerFactory;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonArray;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests how analytics period boundaries are imported, exported and updated as embedded objects of
 * their program indicator.
 */
@Transactional
class AnalyticsPeriodBoundaryControllerTest extends PostgresControllerIntegrationTestBase {

  private static final String INDICATOR_UID = "apbIndicat1";

  private static final String METADATA =
      """
      {
        "programs": [
          {"id": "apbProgram1", "name": "Apb program", "shortName": "Apb program",
           "programType": "WITHOUT_REGISTRATION"}
        ],
        "programIndicators": [
          {"id": "apbIndicat1", "name": "Apb indicator", "shortName": "Apb indicator",
           "program": {"id": "apbProgram1"}, "analyticsType": "EVENT", "expression": "1",
           "analyticsPeriodBoundaries": [
             {"id": "apbBoundar1", "code": "APB_START", "boundaryTarget": "EVENT_DATE",
              "analyticsPeriodBoundaryType": "AFTER_START_OF_REPORTING_PERIOD",
              "offsetPeriodType": "Monthly", "offsetPeriods": -2},
             {"id": "apbBoundar2", "boundaryTarget": "EVENT_DATE",
              "analyticsPeriodBoundaryType": "BEFORE_END_OF_REPORTING_PERIOD"}
           ]}
        ]
      }
      """;

  @Autowired private EntityManagerFactory entityManagerFactory;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** The property set of the schema, as served before the annotation mapping. */
  @Test
  void testSchemaHasTheSamePropertiesAsBefore() {
    JsonObject schema = GET("/schemas/analyticsPeriodBoundary").content(HttpStatus.OK);
    JsonArray properties = schema.getArray("properties");

    assertEquals("analyticsPeriodBoundary", schema.getString("name").string());
    assertTrue(schema.getBoolean("embeddedObject").booleanValue());
    assertEquals(
        Set.of(
            "access",
            "analyticsPeriodBoundaryType",
            "attributeValues",
            "boundaryTarget",
            "code",
            "created",
            "createdBy",
            "displayName",
            "href",
            "id",
            "lastUpdated",
            "lastUpdatedBy",
            "name",
            "offsetPeriodType",
            "offsetPeriods",
            "sharing",
            "translation",
            "user"),
        propertyNames(properties, false));
    assertEquals(
        Set.of(
            "analyticsPeriodBoundaryType",
            "boundaryTarget",
            "code",
            "created",
            "id",
            "lastUpdated",
            "lastUpdatedBy",
            "offsetPeriodType",
            "offsetPeriods"),
        propertyNames(properties, true));
    JsonObject code = property(properties, "code");
    assertEquals(50, code.getNumber("length").intValue());
    assertTrue(code.getBoolean("unique").booleanValue());
    JsonObject id = property(properties, "id");
    assertEquals(11, id.getNumber("length").intValue());
    assertTrue(id.getBoolean("unique").booleanValue());
  }

  @Test
  void testImportWritesTheBoundariesAndReimportKeepsOneRowPerBoundary() {
    importMetadata();

    assertEquals(
        Map.of(
            "code",
            "APB_START",
            "indicator",
            INDICATOR_UID,
            "boundarytarget",
            "EVENT_DATE",
            "analyticsperiodboundarytype",
            "AFTER_START_OF_REPORTING_PERIOD",
            "periodtype",
            "Monthly",
            "offsetperiods",
            -2),
        row("apbBoundar1"));

    importMetadata();

    assertEquals(List.of("apbBoundar1", "apbBoundar2"), boundaryRowUids());
    assertEquals(-2, row("apbBoundar1").get("offsetperiods"));
  }

  @Test
  void testExportedBoundaryHasThePreMigrationJsonFields() {
    importMetadata();

    Map<String, JsonObject> boundaries = boundariesByUid(getIndicator());

    assertEquals(Set.of("apbBoundar1", "apbBoundar2"), boundaries.keySet());
    JsonObject start = boundaries.get("apbBoundar1");
    assertEquals(
        Set.of(
            "id",
            "code",
            "created",
            "lastUpdated",
            "translations",
            "sharing",
            "access",
            "attributeValues",
            "boundaryTarget",
            "analyticsPeriodBoundaryType",
            "offsetPeriodType",
            "offsetPeriods"),
        Set.copyOf(start.names()));
    assertEquals("APB_START", start.getString("code").string());
    assertEquals("Monthly", start.getString("offsetPeriodType").string());
    assertEquals(-2, start.getNumber("offsetPeriods").intValue());
    assertEquals(Set.of("users", "userGroups"), Set.copyOf(start.getObject("sharing").names()));
  }

  @Test
  void testPutOfTheExportedIndicatorUpdatesItsBoundaries() throws JsonProcessingException {
    importMetadata();
    ObjectNode exported = (ObjectNode) new ObjectMapper().readTree(getIndicator().toJson());
    for (var boundary : exported.get("analyticsPeriodBoundaries")) {
      if ("apbBoundar2".equals(boundary.get("id").asText())) {
        ((ObjectNode) boundary)
            .put("analyticsPeriodBoundaryType", "BEFORE_START_OF_REPORTING_PERIOD");
        ((ObjectNode) boundary).put("offsetPeriodType", "Weekly");
        ((ObjectNode) boundary).put("offsetPeriods", 4);
      }
    }

    assertStatus(HttpStatus.OK, PUT("/programIndicators/" + INDICATOR_UID, exported.toString()));

    Map<String, Object> rowB = row("apbBoundar2");
    assertEquals("BEFORE_START_OF_REPORTING_PERIOD", rowB.get("analyticsperiodboundarytype"));
    assertEquals("Weekly", rowB.get("periodtype"));
    assertEquals(4, rowB.get("offsetperiods"));
    assertEquals(-2, row("apbBoundar1").get("offsetperiods"));
    assertEquals(List.of("apbBoundar1", "apbBoundar2"), boundaryRowUids());
  }

  @Test
  void testJsonPatchOfTheIndicatorKeepsItsBoundaries() {
    importMetadata();

    assertStatus(
        HttpStatus.OK,
        PATCH(
            "/programIndicators/" + INDICATOR_UID,
            "[{'op':'replace','path':'/description','value':'patched'}]"));

    JsonObject indicator = getIndicator();
    assertEquals("patched", indicator.getString("description").string());
    assertEquals(Set.of("apbBoundar1", "apbBoundar2"), boundariesByUid(indicator).keySet());
    assertEquals(List.of("apbBoundar1", "apbBoundar2"), boundaryRowUids());
    assertEquals(-2, row("apbBoundar1").get("offsetperiods"));
  }

  private void importMetadata() {
    assertEquals(
        "OK",
        POST("/metadata", METADATA).content(HttpStatus.OK).getString("status").string(),
        "metadata import");
    startNewSessionWithoutSecondLevelCache();
  }

  /** The indicator as served in a new session, read from the database. */
  private JsonObject getIndicator() {
    startNewSessionWithoutSecondLevelCache();
    return GET("/programIndicators/{uid}", INDICATOR_UID).content(HttpStatus.OK);
  }

  /** Later reads must hit the database, not the session or the second-level cache. */
  private void startNewSessionWithoutSecondLevelCache() {
    startNewRequestSession();
    entityManagerFactory.getCache().evictAll();
  }

  private static Map<String, JsonObject> boundariesByUid(JsonObject indicator) {
    Map<String, JsonObject> boundaries = new HashMap<>();
    for (JsonObject boundary :
        indicator.getArray("analyticsPeriodBoundaries").asList(JsonObject.class)) {
      boundaries.put(boundary.getString("id").string(), boundary);
    }
    return boundaries;
  }

  private Map<String, Object> row(String uid) {
    startNewRequestSession();
    return jdbcTemplate.queryForMap(
        "select pb.code, pi.uid as indicator, pb.boundarytarget, pb.analyticsperiodboundarytype,"
            + " pt.name as periodtype, pb.offsetperiods"
            + " from periodboundary pb"
            + " join programindicator pi on pi.programindicatorid = pb.programindicatorid"
            + " left join periodtype pt on pt.periodtypeid = pb.offsetperiodtypeid"
            + " where pb.uid = ?",
        uid);
  }

  /** Uids of all boundary rows of the indicator. */
  private List<String> boundaryRowUids() {
    startNewRequestSession();
    return jdbcTemplate.queryForList(
        "select pb.uid from periodboundary pb"
            + " join programindicator pi on pi.programindicatorid = pb.programindicatorid"
            + " where pi.uid = ? order by pb.uid",
        String.class,
        INDICATOR_UID);
  }

  private static Set<String> propertyNames(JsonArray properties, boolean persistedOnly) {
    return properties.asList(JsonObject.class).stream()
        .filter(p -> !persistedOnly || p.getBoolean("persisted").booleanValue())
        .map(p -> p.getString("name").string())
        .collect(Collectors.toSet());
  }

  private static JsonObject property(JsonArray properties, String name) {
    return properties.asList(JsonObject.class).stream()
        .filter(p -> name.equals(p.getString("name").string()))
        .findFirst()
        .orElseThrow();
  }
}
