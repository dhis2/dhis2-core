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
import static org.junit.jupiter.api.Assertions.assertNull;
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
 * Tests how tracked entity type attributes are imported, exported and updated as embedded objects
 * of their tracked entity type.
 */
@Transactional
class TrackedEntityTypeAttributeControllerTest extends PostgresControllerIntegrationTestBase {

  private static final String TYPE_UID = "tetaTypeAA1";

  private static final String METADATA =
      """
      {
        "trackedEntityAttributes": [
          {"id": "tetaAttrAA1", "name": "Teta attr A", "shortName": "Teta attr A short",
           "valueType": "TEXT", "aggregationType": "NONE"},
          {"id": "tetaAttrBB1", "name": "Teta attr B", "shortName": "Teta attr B short",
           "valueType": "NUMBER", "aggregationType": "NONE"}
        ],
        "trackedEntityTypes": [
          {"id": "tetaTypeAA1", "name": "Teta type", "shortName": "Teta type short",
           "trackedEntityTypeAttributes": [
             {"id": "tetaElemAA1", "code": "TETA_A", "trackedEntityAttribute": {"id": "tetaAttrAA1"},
              "displayInList": true, "mandatory": true, "searchable": true},
             {"id": "tetaElemBB1", "trackedEntityAttribute": {"id": "tetaAttrBB1"}}
           ]}
        ]
      }
      """;

  @Autowired private EntityManagerFactory entityManagerFactory;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** The property set of the schema, as served before the annotation mapping. */
  @Test
  void testSchemaHasTheSamePropertiesAsBefore() {
    JsonArray properties =
        GET("/schemas/trackedEntityTypeAttribute").content(HttpStatus.OK).getArray("properties");

    assertEquals(
        Set.of(
            "access",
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
            "searchable",
            "sharing",
            "trackedEntityAttribute",
            "trackedEntityType",
            "translation",
            "user",
            "valueType"),
        propertyNames(properties, false));
    assertEquals(
        Set.of(
            "code",
            "created",
            "displayInList",
            "id",
            "lastUpdated",
            "lastUpdatedBy",
            "mandatory",
            "searchable",
            "trackedEntityAttribute",
            "trackedEntityType"),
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
        Map.of(
            "code",
            "TETA_A",
            "type",
            TYPE_UID,
            "attribute",
            "tetaAttrAA1",
            "displayinlist",
            true,
            "mandatory",
            true,
            "searchable",
            true,
            "sort_order",
            1),
        row("tetaElemAA1"));

    importMetadata();

    assertEquals(List.of("tetaElemAA1", "tetaElemBB1"), attributeRowUids());
    assertTrue((Boolean) row("tetaElemAA1").get("mandatory"));
    assertEquals(2, row("tetaElemBB1").get("sort_order"));
  }

  @Test
  void testExportedAttributesKeepTheirKeysAndOrder() {
    importMetadata();

    JsonArray attributes = getType().getArray("trackedEntityTypeAttributes");

    assertEquals(
        List.of("tetaElemAA1", "tetaElemBB1"),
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
            "trackedEntityType",
            "trackedEntityAttribute",
            "displayInList",
            "mandatory",
            "searchable"),
        Set.copyOf(attributes.getObject(0).names()));
    JsonObject attributeA = attributes.getObject(0);
    assertEquals("Teta type Teta attr A", attributeA.getString("name").string());
    assertEquals("Teta type Teta attr A", attributeA.getString("displayName").string());
    assertEquals(
        "Teta type short Teta attr A short", attributeA.getString("displayShortName").string());
    assertEquals("TEXT", attributeA.getString("valueType").string());
    assertEquals(TYPE_UID, attributeA.getString("trackedEntityType.id").string());
    assertEquals(
        Set.of("users", "userGroups"), Set.copyOf(attributeA.getObject("sharing").names()));
  }

  @Test
  void testPutOfTheExportedTypeUpdatesItsAttributes() throws JsonProcessingException {
    importMetadata();
    ObjectNode exported = (ObjectNode) new ObjectMapper().readTree(getType().toJson());
    ObjectNode attributeB = (ObjectNode) exported.get("trackedEntityTypeAttributes").get(1);
    assertEquals("tetaElemBB1", attributeB.get("id").asText());
    assertFalse(attributeB.get("displayInList").asBoolean());
    attributeB.put("displayInList", true);
    attributeB.put("mandatory", true);
    attributeB.put("searchable", true);

    assertStatus(HttpStatus.OK, PUT("/trackedEntityTypes/" + TYPE_UID, exported.toString()));

    Map<String, Object> rowB = row("tetaElemBB1");
    assertTrue((Boolean) rowB.get("displayinlist"));
    assertTrue((Boolean) rowB.get("mandatory"));
    assertTrue((Boolean) rowB.get("searchable"));
    assertEquals(List.of("tetaElemAA1", "tetaElemBB1"), attributeRowUids());
  }

  @Test
  void testJsonPatchOfTheTypeKeepsItsAttributes() {
    importMetadata();

    assertStatus(
        HttpStatus.OK,
        PATCH(
            "/trackedEntityTypes/" + TYPE_UID,
            "[{'op':'replace','path':'/description','value':'patched'}]"));

    JsonObject type = getType();
    assertEquals("patched", type.getString("description").string());
    assertEquals(
        List.of("tetaElemAA1", "tetaElemBB1"),
        type.getArray("trackedEntityTypeAttributes").asList(JsonObject.class).stream()
            .map(e -> e.getString("id").string())
            .toList());
    assertTrue((Boolean) row("tetaElemAA1").get("mandatory"));
    assertNull(row("tetaElemBB1").get("mandatory"));
  }

  private void importMetadata() {
    assertEquals(
        "OK",
        POST("/metadata", METADATA).content(HttpStatus.OK).getString("status").string(),
        "metadata import");
    startNewRequestSession();
    entityManagerFactory.getCache().evictAll();
  }

  /** The type as served in a new session, read from the database. */
  private JsonObject getType() {
    startNewRequestSession();
    entityManagerFactory.getCache().evictAll();
    return GET("/trackedEntityTypes/{uid}", TYPE_UID).content(HttpStatus.OK);
  }

  private Map<String, Object> row(String uid) {
    startNewRequestSession();
    return jdbcTemplate.queryForMap(
        "select teta.code, tet.uid as type, tea.uid as attribute, teta.displayinlist,"
            + " teta.mandatory, teta.searchable, teta.sort_order"
            + " from trackedentitytypeattribute teta"
            + " join trackedentitytype tet on tet.trackedentitytypeid = teta.trackedentitytypeid"
            + " join trackedentityattribute tea"
            + " on tea.trackedentityattributeid = teta.trackedentityattributeid"
            + " where teta.uid = ?",
        uid);
  }

  /** Uids of all attribute rows of the type. */
  private List<String> attributeRowUids() {
    startNewRequestSession();
    return jdbcTemplate.queryForList(
        "select teta.uid from trackedentitytypeattribute teta"
            + " join trackedentitytype tet on tet.trackedentitytypeid = teta.trackedentitytypeid"
            + " where tet.uid = ? order by teta.uid",
        String.class,
        TYPE_UID);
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
