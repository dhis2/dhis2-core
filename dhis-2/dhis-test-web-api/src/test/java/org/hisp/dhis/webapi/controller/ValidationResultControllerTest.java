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

import static org.hisp.dhis.expression.Operator.equal_to;
import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.hisp.dhis.http.HttpStatus.NOT_FOUND;
import static org.hisp.dhis.http.HttpStatus.NO_CONTENT;
import static org.hisp.dhis.http.HttpStatus.OK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.expression.Expression;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.period.MonthlyPeriodType;
import org.hisp.dhis.period.Period;
import org.hisp.dhis.period.PeriodService;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonProperty;
import org.hisp.dhis.test.webapi.json.domain.JsonSchema;
import org.hisp.dhis.validation.ValidationResult;
import org.hisp.dhis.validation.ValidationResultStore;
import org.hisp.dhis.validation.ValidationRule;
import org.hisp.dhis.validation.ValidationRuleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests the {@link org.hisp.dhis.webapi.controller.validation.ValidationResultController} using
 * (mocked) REST requests.
 */
@Transactional
class ValidationResultControllerTest extends H2ControllerIntegrationTestBase {

  private static final Set<String> MAPPED_PROPERTIES =
      Set.of(
          "created",
          "leftsideValue",
          "rightsideValue",
          "validationRule",
          "period",
          "organisationUnit",
          "attributeOptionCombo",
          "dayInPeriod",
          "notificationSent");

  private static final Set<String> ASSOCIATIONS =
      Set.of("validationRule", "period", "organisationUnit", "attributeOptionCombo");

  @Autowired private ValidationResultStore validationResultStore;

  @Autowired private ValidationRuleService validationRuleService;

  @Autowired private OrganisationUnitService organisationUnitService;

  @Autowired private PeriodService periodService;

  @Autowired private CategoryService categoryService;

  private ValidationRule validationRule;

  private Period period;

  private OrganisationUnit organisationUnit;

  @BeforeEach
  void setUp() {
    validationRule =
        createValidationRule(
            'A',
            equal_to,
            new Expression("1", "left"),
            new Expression("2", "right"),
            new MonthlyPeriodType());
    validationRuleService.saveValidationRule(validationRule);
    period = createPeriod("202401");
    periodService.addPeriod(period);
    organisationUnit = createOrganisationUnit('A');
    organisationUnitService.addOrganisationUnit(organisationUnit);
  }

  @Test
  void testGetObjectList_ServesEveryMappedProperty() {
    ValidationResult result = saveResult(4, true);

    JsonList<JsonObject> results =
        GET("/validationResults?fields=*")
            .content(OK)
            .getList("validationResults", JsonObject.class);

    assertEquals(1, results.size());
    JsonObject json = results.get(0);
    assertTrue(Set.copyOf(json.names()).containsAll(MAPPED_PROPERTIES), json.names().toString());
    assertEquals(result.getId(), json.getNumber("id").longValue());
    assertEquals(1.5, json.getNumber("leftsideValue").doubleValue());
    assertEquals(-2.5, json.getNumber("rightsideValue").doubleValue());
    assertEquals(
        validationRule.getUid(), json.getObject("validationRule").getString("id").string());
    assertEquals("202401", json.getObject("period").getString("id").string());
    assertEquals(
        organisationUnit.getUid(), json.getObject("organisationUnit").getString("id").string());
    assertEquals(
        categoryService.getDefaultCategoryOptionCombo().getUid(),
        json.getObject("attributeOptionCombo").getString("id").string());
    assertEquals(4, json.getNumber("dayInPeriod").intValue());
    assertTrue(json.getBoolean("notificationSent").booleanValue());
    assertTrue(json.getString("created").exists());
  }

  @Test
  void testGetObjectList_OwnerAndPersistedPresetsServeEveryMappedProperty() {
    saveResult(4, true);

    for (String preset : List.of(":owner", ":persisted")) {
      JsonObject json =
          GET("/validationResults?fields=" + preset)
              .content(OK)
              .getList("validationResults", JsonObject.class)
              .get(0);

      assertEquals(MAPPED_PROPERTIES, Set.copyOf(json.names()), preset);
    }
  }

  @Test
  void testGetObject_ServesTheResultWithIdentifiableReferences() {
    ValidationResult result = saveResult(4, false);

    JsonObject json = GET("/validationResults/{id}", result.getId()).content(OK);

    Set<String> expected = new HashSet<>(MAPPED_PROPERTIES);
    expected.add("id");
    assertEquals(expected, Set.copyOf(json.names()));
    assertEquals("202401", json.getObject("period").getString("id").string());
    assertEquals(
        validationRule.getUid(), json.getObject("validationRule").getString("id").string());
    assertEquals(
        validationRule.getName(), json.getObject("validationRule").getString("name").string());
    assertEquals(
        organisationUnit.getUid(), json.getObject("organisationUnit").getString("id").string());
    assertFalse(json.getBoolean("notificationSent").booleanValue());
  }

  @Test
  void testDeleteObject() {
    ValidationResult result = saveResult(4, false);

    assertStatus(NO_CONTENT, DELETE("/validationResults/" + result.getId()));

    assertStatus(NOT_FOUND, GET("/validationResults/{id}", result.getId()));
  }

  @Test
  void testDeleteValidationResults_ByNotificationSent() {
    saveResult(1, true);
    ValidationResult unsent = saveResult(2, false);

    assertStatus(NO_CONTENT, DELETE("/validationResults?notificationSent=true"));
    dbmsManager.clearSession();

    JsonList<JsonObject> results =
        GET("/validationResults?fields=id")
            .content(OK)
            .getList("validationResults", JsonObject.class);
    assertEquals(
        List.of(unsent.getId()),
        results.stream().map(json -> json.getNumber("id").longValue()).toList());
  }

  @Test
  void testSchema_MappedPropertiesArePersistedAndAssociationsAreManyToOne() {
    JsonSchema schema = GET("/schemas/validationResult").content(OK).as(JsonSchema.class);
    Map<String, JsonProperty> properties =
        schema.getProperties().stream()
            .collect(Collectors.toMap(JsonProperty::getName, Function.identity()));

    assertTrue(properties.keySet().containsAll(MAPPED_PROPERTIES), properties.keySet().toString());
    for (String name : MAPPED_PROPERTIES) {
      JsonProperty property = properties.get(name);
      assertTrue(property.isPersisted(), name);
      assertEquals("created".equals(name), property.isRequired(), name);
      assertEquals(ASSOCIATIONS.contains(name), property.isManyToOne(), name);
    }
    assertTrue(properties.get("dayInPeriod").isSortable());
  }

  private ValidationResult saveResult(int dayInPeriod, boolean notificationSent) {
    ValidationResult result =
        new ValidationResult(
            validationRule,
            period,
            organisationUnit,
            categoryService.getDefaultCategoryOptionCombo(),
            1.5,
            -2.5,
            dayInPeriod);
    result.setNotificationSent(notificationSent);
    validationResultStore.save(result);
    return result;
  }
}
