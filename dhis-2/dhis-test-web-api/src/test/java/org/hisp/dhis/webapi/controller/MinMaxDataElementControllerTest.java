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
import static org.hisp.dhis.http.HttpStatus.CREATED;
import static org.hisp.dhis.http.HttpStatus.NOT_FOUND;
import static org.hisp.dhis.http.HttpStatus.NO_CONTENT;
import static org.hisp.dhis.http.HttpStatus.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.test.webapi.json.domain.JsonMinMaxDataElement;
import org.hisp.dhis.test.webapi.json.domain.JsonProperty;
import org.hisp.dhis.test.webapi.json.domain.JsonSchema;
import org.intellij.lang.annotations.Language;
import org.junit.jupiter.api.Test;

/**
 * Tests the {@link MinMaxDataElementController} using (mocked) REST requests.
 *
 * @author Jan Bernitt
 */
class MinMaxDataElementControllerTest extends AbstractDataValueControllerTest {

  @Test
  void testPostJsonObject() {
    String ou = orgUnitId;
    String de = dataElementId;
    String coc = categoryOptionComboId;
    @Language("json")
    String json =
        """
        {
        "source":{"id":"%s"},
        "dataElement":{"id":"%s"},
        "optionCombo":{"id":"%s"},
        "min":1,
        "max":42
        }
        """;
    assertStatus(CREATED, POST("/minMaxDataElements/", json.formatted(ou, de, coc)));
  }

  @Test
  void testDeleteObject() {
    String ou = orgUnitId;
    String de = dataElementId;
    String coc = categoryOptionComboId;
    @Language("json")
    String value =
        """
        {
            "source":{"id":"%s"},
            "dataElement":{"id":"%s"},
            "optionCombo":{"id":"%s"},
            "min":1,
            "max":42
        }""";
    assertStatus(HttpStatus.CREATED, POST("/minMaxDataElements/", value.formatted(ou, de, coc)));

    @Language("json")
    String key =
        """
        {
            "source":{"id":"%s"},
            "dataElement":{"id":"%s"},
            "optionCombo":{"id":"%s"}
        }""";
    assertStatus(NO_CONTENT, DELETE("/minMaxDataElements/", key.formatted(ou, de, coc)));
  }

  @Test
  void testDeleteObject_NoSuchObject() {
    @Language("json")
    String json =
        """
        {
            "source":{"id":"%s"},
            "dataElement":{"id":"%s"},
            "optionCombo":{"id":"%s"}
        }""";
    assertStatus(
        NOT_FOUND,
        DELETE(
            "/minMaxDataElements/",
            json.formatted(orgUnitId, dataElementId, categoryOptionComboId)));
  }

  @Test
  void testGetObjectList_ServesEveryMappedProperty() {
    postValue(-3, 42, true);

    JsonList<JsonMinMaxDataElement> values =
        GET("/minMaxDataElements")
            .content(OK)
            .getList("minMaxDataElements", JsonMinMaxDataElement.class);

    assertEquals(1, values.size());
    JsonMinMaxDataElement value = values.get(0);
    assertEquals(
        Set.of("min", "max", "generated", "source", "dataElement", "optionCombo"),
        Set.copyOf(value.names()));
    assertEquals(-3, value.getMin());
    assertEquals(42, value.getMax());
    assertTrue(value.getGenerated().booleanValue());
    assertEquals(orgUnitId, value.getSource().getId());
    assertEquals(dataElementId, value.getDataElement().getId());
    assertEquals(categoryOptionComboId, value.getOptionCombo().getId());
  }

  @Test
  void testSchema_AllPropertiesArePersistedAndRequired() {
    JsonSchema schema = GET("/schemas/minMaxDataElement").content(OK).as(JsonSchema.class);
    Map<String, JsonProperty> properties =
        schema.getProperties().stream()
            .collect(Collectors.toMap(JsonProperty::getName, Function.identity()));

    assertEquals(
        Set.of("min", "max", "generated", "source", "dataElement", "optionCombo"),
        properties.keySet());
    properties.forEach(
        (name, property) -> {
          assertTrue(property.isPersisted(), name);
          assertTrue(property.isRequired(), name);
        });
  }

  private void postValue(int min, int max, boolean generated) {
    @Language("json")
    String json =
        """
        {
            "source":{"id":"%s"},
            "dataElement":{"id":"%s"},
            "optionCombo":{"id":"%s"},
            "min":%d,
            "max":%d,
            "generated":%b
        }""";
    assertStatus(
        CREATED,
        POST(
            "/minMaxDataElements/",
            json.formatted(orgUnitId, dataElementId, categoryOptionComboId, min, max, generated)));
  }
}
