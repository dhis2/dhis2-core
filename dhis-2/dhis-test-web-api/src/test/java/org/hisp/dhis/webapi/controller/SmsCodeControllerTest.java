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

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonArray;
import org.hisp.dhis.jsontree.JsonMixed;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

/**
 * Guards the metadata import, merge and Jackson path of SMS codes, which are embedded in {@code
 * smsCommands}.
 */
@Transactional
class SmsCodeControllerTest extends PostgresControllerIntegrationTestBase {

  private static final String COMMAND_UID = "SmsCodeCmd1";

  private static final String DATA_ELEMENT_CODE =
      "{'code':'de','dataElement':{'id':'DataElmA001'},'formula':'+2','compulsory':true}";

  private static final String ATTRIBUTE_CODE =
      "{'code':'tea','trackedEntityAttribute':{'id':'TrkEntAttr1'}}";

  @Test
  void shouldImportCodesWithTheirReferencesAndDefaultOptionCombo() {
    importMetadata(command(DATA_ELEMENT_CODE, ATTRIBUTE_CODE));

    Map<String, JsonObject> codes = codes();
    assertEquals(Set.of("de", "tea"), codes.keySet());
    JsonObject dataElementCode = codes.get("de");
    assertEquals("DataElmA001", dataElementCode.getObject("dataElement").getString("id").string());
    assertEquals("+2", dataElementCode.getString("formula").string());
    assertTrue(dataElementCode.getBoolean("compulsory").booleanValue());
    String defaultOptionCombo = defaultOptionComboUid();
    assertEquals(
        defaultOptionCombo, dataElementCode.getObject("optionId").getString("id").string());
    JsonObject attributeCode = codes.get("tea");
    assertEquals(
        "TrkEntAttr1", attributeCode.getObject("trackedEntityAttribute").getString("id").string());
    assertFalse(attributeCode.getBoolean("compulsory").booleanValue());
    assertEquals(defaultOptionCombo, attributeCode.getObject("optionId").getString("id").string());
  }

  @Test
  void shouldReplaceCodesOnReimport() {
    importMetadata(command(DATA_ELEMENT_CODE, ATTRIBUTE_CODE));
    importMetadata(command("{'code':'new','dataElement':{'id':'DataElmA001'}}"));

    assertEquals(Set.of("new"), codes().keySet());
  }

  @Test
  void shouldUpdateCodeWhenExportedCommandWithChangedCodeIsPut() {
    importMetadata(command(DATA_ELEMENT_CODE));
    startNewRequestSession();
    JsonObject exported = GET("/smsCommands/" + COMMAND_UID).content(HttpStatus.OK);
    JsonObject changed =
        JsonMixed.of(
                exported
                    .getArray("smsCodes")
                    .getObject(0)
                    .get("formula")
                    .node()
                    .replaceWith("\"+3\""))
            .asObject();

    assertStatus(HttpStatus.OK, PUT("/smsCommands/" + COMMAND_UID, changed.toJson()));

    JsonObject code = codes().get("de");
    assertEquals("+3", code.getString("formula").string());
    assertEquals("DataElmA001", code.getObject("dataElement").getString("id").string());
  }

  @Test
  void shouldExportCodeProperties() {
    importMetadata(command(DATA_ELEMENT_CODE));
    startNewRequestSession();

    JsonObject code =
        GET("/smsCommands/" + COMMAND_UID).content(HttpStatus.OK).getArray("smsCodes").getObject(0);

    assertEquals(
        Set.of("code", "dataElement", "optionId", "formula", "compulsory"),
        Set.copyOf(code.names()));
  }

  /** The smsCode property of smsCommand is unchanged by the mapping of the element. */
  @Test
  void shouldDescribeCommandCodesSchemaProperty() {
    JsonObject property = commandSchemaProperty("smsCode");

    assertEquals("codes", property.getString("fieldName").string());
    assertEquals("smsCodes", property.getString("collectionName").string());
    assertEquals(
        "org.hisp.dhis.sms.command.code.SMSCode", property.getString("itemKlass").string());
    assertEquals("COMPLEX", property.getString("itemPropertyType").string());
    assertEquals("all", property.getString("cascade").string());
    assertEquals(
        "org.hisp.dhis.sms.command.SMSCommand.codes", property.getString("owningRole").string());
    assertTrue(property.getBoolean("persisted").booleanValue());
    assertTrue(property.getBoolean("owner").booleanValue());
    assertTrue(property.getBoolean("manyToMany").booleanValue());
    assertFalse(property.getBoolean("embeddedObject").booleanValue());
  }

  /** The code is embedded in smsCommand only; it has no schema of its own. */
  @Test
  void shouldHaveNoOwnSchema() {
    assertStatus(HttpStatus.NOT_FOUND, GET("/schemas/smsCode"));
  }

  private static String command(String... codes) {
    return """
        {'dataElements':[{
          'id':'DataElmA001','name':'Data element A','shortName':'Data element A',
          'valueType':'INTEGER','domainType':'AGGREGATE','aggregationType':'SUM'
        }],
        'trackedEntityAttributes':[{
          'id':'TrkEntAttr1','name':'Attribute A','shortName':'Attribute A',
          'valueType':'TEXT','aggregationType':'NONE'
        }],
        'smsCommands':[{
          'id':'%s','name':'Command A','parserType':'KEY_VALUE_PARSER','smsCodes':[%s]
        }]}
        """
        .formatted(COMMAND_UID, String.join(",", codes));
  }

  private Map<String, JsonObject> codes() {
    startNewRequestSession();
    JsonArray codes =
        GET("/smsCommands/" + COMMAND_UID + "?fields=smsCodes[*]")
            .content(HttpStatus.OK)
            .getArray("smsCodes");
    Map<String, JsonObject> result = new HashMap<>();
    for (JsonObject code : codes.asList(JsonObject.class)) {
      result.put(code.getString("code").string(), code);
    }
    return result;
  }

  private String defaultOptionComboUid() {
    return GET("/categoryOptionCombos?filter=name:eq:default&fields=id")
        .content(HttpStatus.OK)
        .getArray("categoryOptionCombos")
        .getObject(0)
        .getString("id")
        .string();
  }

  private JsonObject commandSchemaProperty(String name) {
    return GET("/schemas/smsCommand")
        .content(HttpStatus.OK)
        .getArray("properties")
        .asList(JsonObject.class)
        .stream()
        .filter(property -> name.equals(property.getString("name").string()))
        .findFirst()
        .orElseThrow();
  }

  private void importMetadata(String metadata) {
    HttpResponse response = POST("/metadata", metadata);
    assertEquals(HttpStatus.OK, response.status(), () -> response.contentUnchecked().toJson());
    assertEquals("OK", response.content().getString("status").string());
  }
}
