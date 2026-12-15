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
package org.hisp.dhis.validation;

import static org.hisp.dhis.expression.Operator.equal_to;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hibernate.Hibernate;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.id.enhanced.NoopOptimizer;
import org.hibernate.id.enhanced.SequenceStyleGenerator;
import org.hibernate.persister.entity.EntityPersister;
import org.hibernate.type.ManyToOneType;
import org.hisp.dhis.category.CategoryOptionCombo;
import org.hisp.dhis.category.CategoryService;
import org.hisp.dhis.expression.Expression;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.period.MonthlyPeriodType;
import org.hisp.dhis.period.Period;
import org.hisp.dhis.period.PeriodService;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class ValidationResultMappingTest extends PostgresIntegrationTestBase {

  @Autowired private ValidationResultStore validationResultStore;

  @Autowired private ValidationRuleService validationRuleService;

  @Autowired private OrganisationUnitService organisationUnitService;

  @Autowired private PeriodService periodService;

  @Autowired private CategoryService categoryService;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private EntityManagerFactory entityManagerFactory;

  private ValidationRule validationRule;

  private Period period;

  private OrganisationUnit organisationUnit;

  private CategoryOptionCombo attributeOptionCombo;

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
    attributeOptionCombo = categoryService.getDefaultCategoryOptionCombo();
  }

  @Test
  @DisplayName(
      "the id is generated from validationresult_sequence with increment 1 and no pooled optimizer")
  void testIdGeneratorUsesValidationResultSequence() {
    SequenceStyleGenerator generator =
        assertInstanceOf(SequenceStyleGenerator.class, persister().getIdentifierGenerator());

    assertEquals(
        "validationresult_sequence",
        generator.getDatabaseStructure().getPhysicalName().getObjectName().getText());
    assertEquals(1, generator.getDatabaseStructure().getIncrementSize());
    assertInstanceOf(NoopOptimizer.class, generator.getOptimizer());
  }

  @Test
  @DisplayName("a saved result takes its id from validationresult_sequence")
  void testSaveTakesIdFromValidationResultSequence() {
    ValidationResult result = saveResult(1.5, 2.5, 7);

    assertEquals(
        jdbcTemplate.queryForObject("select last_value from validationresult_sequence", Long.class),
        result.getId());
  }

  @Test
  @DisplayName("every mapped property is written to its column and read back")
  void testColumnsRoundTrip() {
    ValidationResult result = saveResult(-1.25, 3.75, 12);
    result.setNotificationSent(true);
    entityManager.flush();

    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "select created, leftsidevalue, rightsidevalue, validationruleid, periodid,"
                + " organisationunitid, attributeoptioncomboid, dayinperiod, notificationsent"
                + " from validationresult where validationresultid = ?",
            result.getId());
    Timestamp created = (Timestamp) row.remove("created");
    assertEquals(result.getCreated().getTime(), created.getTime());
    Map<String, Object> expected = new HashMap<>();
    expected.put("leftsidevalue", -1.25);
    expected.put("rightsidevalue", 3.75);
    expected.put("validationruleid", validationRule.getId());
    expected.put("periodid", period.getId());
    expected.put("organisationunitid", organisationUnit.getId());
    expected.put("attributeoptioncomboid", attributeOptionCombo.getId());
    expected.put("dayinperiod", 12);
    expected.put("notificationsent", true);
    assertEquals(expected, row);

    clearSession();

    ValidationResult reloaded = validationResultStore.get(result.getId());
    assertEquals(created.getTime(), reloaded.getCreated().getTime());
    assertEquals(-1.25, reloaded.getLeftsideValue());
    assertEquals(3.75, reloaded.getRightsideValue());
    assertEquals(validationRule.getUid(), reloaded.getValidationRule().getUid());
    assertEquals("202401", reloaded.getPeriod().getIsoDate());
    assertEquals(organisationUnit.getUid(), reloaded.getOrganisationUnit().getUid());
    assertEquals(attributeOptionCombo.getUid(), reloaded.getAttributeOptionCombo().getUid());
    assertEquals(12, reloaded.getDayInPeriod());
    assertTrue(reloaded.getNotificationSent());
  }

  @Test
  @DisplayName("only created is not-null")
  void testOnlyCreatedIsNotNull() {
    EntityPersister persister = persister();
    String[] names = persister.getPropertyNames();
    boolean[] nullable = persister.getPropertyNullability();

    assertTrue(
        Set.of(names)
            .containsAll(
                Set.of(
                    "created",
                    "leftsideValue",
                    "rightsideValue",
                    "validationRule",
                    "period",
                    "organisationUnit",
                    "attributeOptionCombo",
                    "dayInPeriod",
                    "notificationSent")),
        List.of(names).toString());
    for (int i = 0; i < names.length; i++) {
      assertEquals(!"created".equals(names[i]), nullable[i], names[i]);
    }
  }

  @Test
  @DisplayName("validationRule, period, organisationUnit and attributeOptionCombo are lazy")
  void testManyToOnesAreLazy() {
    EntityPersister persister = persister();

    for (String property :
        List.of("validationRule", "period", "organisationUnit", "attributeOptionCombo")) {
      ManyToOneType type =
          assertInstanceOf(ManyToOneType.class, persister.getPropertyType(property));
      assertFalse(type.isEager(null), property);
    }
  }

  @Test
  @DisplayName("the entity is not second-level cached")
  void testEntityIsNotCached() {
    assertFalse(persister().canWriteToCache());
  }

  @Test
  @DisplayName("an uninitialized proxy equals a plain result with the same values")
  void testProxyEqualsPlainResultWithSameValues() {
    ValidationResult result = saveResult(1.0, 2.0, 3);
    entityManager.flush();
    clearSession();

    ValidationResult proxy = entityManager.getReference(ValidationResult.class, result.getId());
    ValidationResult plain =
        new ValidationResult(
            validationRuleService.getValidationRule(validationRule.getUid()),
            periodService.getPeriod("202401"),
            organisationUnitService.getOrganisationUnit(organisationUnit.getUid()),
            categoryService.getDefaultCategoryOptionCombo(),
            1.0,
            2.0,
            3);

    assertFalse(Hibernate.isInitialized(proxy));
    assertEquals(plain, proxy);
    assertEquals(proxy, plain);
    assertEquals(plain.hashCode(), proxy.hashCode());
  }

  private ValidationResult saveResult(Double left, Double right, int dayInPeriod) {
    ValidationResult result =
        new ValidationResult(
            validationRule,
            period,
            organisationUnit,
            attributeOptionCombo,
            left,
            right,
            dayInPeriod);
    validationResultStore.save(result);
    return result;
  }

  private EntityPersister persister() {
    return entityManagerFactory
        .unwrap(SessionFactoryImplementor.class)
        .getMetamodel()
        .entityPersister(ValidationResult.class);
  }
}
