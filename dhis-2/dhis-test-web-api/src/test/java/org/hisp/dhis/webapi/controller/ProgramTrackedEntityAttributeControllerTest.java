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
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.persistence.EntityManagerFactory;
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
 * Tests how program tracked entity attributes are imported, exported and updated as embedded
 * objects of their program.
 */
@Transactional
class ProgramTrackedEntityAttributeControllerTest extends PostgresControllerIntegrationTestBase {

  private static final String PROGRAM_UID = "pteaProgAA1";

  private static final String METADATA =
      """
      {
        "trackedEntityAttributes": [
          {"id": "pteaAttrAA1", "name": "Ptea attr A", "shortName": "Ptea attr A short",
           "valueType": "TEXT", "aggregationType": "NONE"},
          {"id": "pteaAttrBB1", "name": "Ptea attr B", "shortName": "Ptea attr B short",
           "valueType": "NUMBER", "aggregationType": "NONE"}
        ],
        "programs": [
          {"id": "pteaProgAA1", "name": "Ptea program", "shortName": "Ptea program short",
           "programType": "WITH_REGISTRATION",
           "programTrackedEntityAttributes": [
             {"id": "pteaElemAA1", "code": "PTEA_A", "trackedEntityAttribute": {"id": "pteaAttrAA1"},
              "displayInList": true, "mandatory": true, "allowFutureDate": true,
              "renderOptionsAsRadio": true, "searchable": true,
              "renderType": {"MOBILE": {"type": "QR_CODE"}}},
             {"id": "pteaElemBB1", "trackedEntityAttribute": {"id": "pteaAttrBB1"}}
           ]}
        ]
      }
      """;

  @Autowired private EntityManagerFactory entityManagerFactory;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  void testSchemaPropertiesPersistedAndRequired() {
    JsonArray properties =
        GET("/schemas/programTrackedEntityAttribute").content(HttpStatus.OK).getArray("properties");

    assertEquals(
        Set.of(
            "access",
            "allowFutureDate",
            "attributeValues",
            "code",
            "created",
            "createdBy",
            "displayInList",
            "displayName",
            "displayShortName",
            "href",
            "id",
            "lastUpdated",
            "lastUpdatedBy",
            "mandatory",
            "name",
            "program",
            "renderOptionsAsRadio",
            "renderType",
            "searchable",
            "sharing",
            "sortOrder",
            "trackedEntityAttribute",
            "translation",
            "user",
            "valueType"),
        propertyNames(properties, false));
    assertEquals(
        Set.of(
            "allowFutureDate",
            "code",
            "created",
            "displayInList",
            "id",
            "lastUpdated",
            "lastUpdatedBy",
            "mandatory",
            "program",
            "renderOptionsAsRadio",
            "renderType",
            "searchable",
            "sortOrder",
            "trackedEntityAttribute"),
        propertyNames(properties, true));
    assertEquals(Set.of("trackedEntityAttribute"), requiredPropertyNames(properties));
    JsonObject code = property(properties, "code");
    assertEquals(50, code.getNumber("length").intValue());
    assertTrue(code.getBoolean("unique").booleanValue());
    JsonObject id = property(properties, "id");
    assertEquals(11, id.getNumber("length").intValue());
    assertTrue(id.getBoolean("unique").booleanValue());
  }

  @Test
  void testImportWritesTheAttributeSettingsAndReimportKeepsOneRowPerAttribute() {
    importMetadata();

    assertEquals(
        Map.ofEntries(
            Map.entry("code", "PTEA_A"),
            Map.entry("program", PROGRAM_UID),
            Map.entry("attribute", "pteaAttrAA1"),
            Map.entry("displayinlist", true),
            Map.entry("mandatory", true),
            Map.entry("allowfuturedate", true),
            Map.entry("renderoptionsasradio", true),
            Map.entry("rendertype", "{\"MOBILE\": {\"type\": \"QR_CODE\"}}"),
            Map.entry("searchable", true),
            Map.entry("sort_order", 1)),
        row("pteaElemAA1"));
    assertEquals(Boolean.FALSE, row("pteaElemBB1").get("mandatory"));

    importMetadata();

    assertEquals(List.of("pteaElemAA1", "pteaElemBB1"), attributeRowUids());
    assertTrue((Boolean) row("pteaElemAA1").get("mandatory"));
    assertEquals(2, row("pteaElemBB1").get("sort_order"));
  }

  @Test
  void testExportedAttributesKeepTheirKeysAndOrder() {
    importMetadata();

    JsonArray attributes = getProgram().getArray("programTrackedEntityAttributes");

    assertEquals(
        List.of("pteaElemAA1", "pteaElemBB1"),
        attributes.asList(JsonObject.class).stream().map(e -> e.getString("id").string()).toList());
    assertEquals(
        Set.of(
            "id",
            "code",
            "name",
            "displayName",
            "displayShortName",
            "valueType",
            "created",
            "lastUpdated",
            "translations",
            "sharing",
            "access",
            "attributeValues",
            "program",
            "trackedEntityAttribute",
            "displayInList",
            "sortOrder",
            "mandatory",
            "allowFutureDate",
            "renderOptionsAsRadio",
            "renderType",
            "searchable"),
        Set.copyOf(attributes.getObject(0).names()));
    JsonObject attributeA = attributes.getObject(0);
    assertEquals("Ptea program Ptea attr A", attributeA.getString("name").string());
    assertEquals("Ptea program Ptea attr A", attributeA.getString("displayName").string());
    assertEquals(
        "Ptea program short Ptea attr A short", attributeA.getString("displayShortName").string());
    assertEquals("TEXT", attributeA.getString("valueType").string());
    assertEquals(PROGRAM_UID, attributeA.getString("program.id").string());
    assertEquals("QR_CODE", attributeA.getString("renderType.MOBILE.type").string());
    assertEquals(
        Set.of("users", "userGroups"), Set.copyOf(attributeA.getObject("sharing").names()));
    assertFalse(attributes.getObject(1).getBoolean("mandatory").booleanValue());
  }

  @Test
  void testPutOfTheExportedProgramUpdatesItsAttributes() throws JsonProcessingException {
    importMetadata();
    ObjectNode exported = (ObjectNode) new ObjectMapper().readTree(getProgram().toJson());
    ObjectNode attributeB = (ObjectNode) exported.get("programTrackedEntityAttributes").get(1);
    assertEquals("pteaElemBB1", attributeB.get("id").asText());
    assertFalse(attributeB.get("searchable").asBoolean());
    attributeB.put("displayInList", true);
    attributeB.put("allowFutureDate", true);
    attributeB.put("searchable", true);
    attributeB.putObject("renderType").putObject("DESKTOP").put("type", "SLIDER");

    assertStatus(HttpStatus.OK, PUT("/programs/" + PROGRAM_UID, exported.toString()));

    Map<String, Object> rowB = row("pteaElemBB1");
    assertTrue((Boolean) rowB.get("displayinlist"));
    assertTrue((Boolean) rowB.get("allowfuturedate"));
    assertTrue((Boolean) rowB.get("searchable"));
    assertEquals("{\"DESKTOP\": {\"type\": \"SLIDER\"}}", rowB.get("rendertype"));
    assertEquals(Boolean.FALSE, rowB.get("mandatory"));
    assertEquals(2, rowB.get("sort_order"));
    assertEquals(1, row("pteaElemAA1").get("sort_order"));
    assertEquals(List.of("pteaElemAA1", "pteaElemBB1"), attributeRowUids());
  }

  @Test
  void testJsonPatchOfTheProgramKeepsItsAttributes() {
    importMetadata();

    assertStatus(
        HttpStatus.OK,
        PATCH(
            "/programs/" + PROGRAM_UID,
            "[{'op':'replace','path':'/description','value':'patched'}]"));

    JsonObject program = getProgram();
    assertEquals("patched", program.getString("description").string());
    assertEquals(
        List.of("pteaElemAA1", "pteaElemBB1"),
        program.getArray("programTrackedEntityAttributes").asList(JsonObject.class).stream()
            .map(e -> e.getString("id").string())
            .toList());
    assertTrue((Boolean) row("pteaElemAA1").get("mandatory"));
    assertEquals("{\"MOBILE\": {\"type\": \"QR_CODE\"}}", row("pteaElemAA1").get("rendertype"));
  }

  private void importMetadata() {
    assertEquals(
        "OK",
        POST("/metadata", METADATA).content(HttpStatus.OK).getString("status").string(),
        "metadata import");
    startNewRequestSession();
    entityManagerFactory.getCache().evictAll();
  }

  /** The program as served in a new session, read from the database. */
  private JsonObject getProgram() {
    startNewRequestSession();
    entityManagerFactory.getCache().evictAll();
    return GET("/programs/{uid}", PROGRAM_UID).content(HttpStatus.OK);
  }

  private Map<String, Object> row(String uid) {
    startNewRequestSession();
    return jdbcTemplate.queryForMap(
        "select ptea.code, p.uid as program, tea.uid as attribute, ptea.displayinlist,"
            + " ptea.mandatory, ptea.allowfuturedate, ptea.renderoptionsasradio,"
            + " ptea.rendertype::text as rendertype, ptea.searchable, ptea.sort_order"
            + " from program_attributes ptea"
            + " join program p on p.programid = ptea.programid"
            + " join trackedentityattribute tea"
            + " on tea.trackedentityattributeid = ptea.trackedentityattributeid"
            + " where ptea.uid = ?",
        uid);
  }

  /** Uids of all attribute rows of the program. */
  private List<String> attributeRowUids() {
    startNewRequestSession();
    return jdbcTemplate.queryForList(
        "select ptea.uid from program_attributes ptea"
            + " join program p on p.programid = ptea.programid"
            + " where p.uid = ? order by ptea.uid",
        String.class,
        PROGRAM_UID);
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

  private static Set<String> requiredPropertyNames(JsonArray properties) {
    return properties.asList(JsonObject.class).stream()
        .filter(p -> p.getBoolean("required").booleanValue())
        .map(p -> p.getString("name").string())
        .collect(Collectors.toSet());
  }
}
