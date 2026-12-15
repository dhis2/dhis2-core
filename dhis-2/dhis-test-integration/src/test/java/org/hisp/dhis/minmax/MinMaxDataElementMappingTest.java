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
package org.hisp.dhis.minmax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManagerFactory;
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
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataelement.DataElementService;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitService;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@TestInstance(Lifecycle.PER_CLASS)
@Transactional
class MinMaxDataElementMappingTest extends PostgresIntegrationTestBase {

  @Autowired private MinMaxDataElementStore minMaxDataElementStore;

  @Autowired private DataElementService dataElementService;

  @Autowired private OrganisationUnitService organisationUnitService;

  @Autowired private CategoryService categoryService;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private EntityManagerFactory entityManagerFactory;

  private OrganisationUnit parent;

  private OrganisationUnit child;

  private DataElement dataElementA;

  private DataElement dataElementB;

  private CategoryOptionCombo defaultOptionCombo;

  @BeforeEach
  void setUp() {
    parent = createOrganisationUnit('A');
    organisationUnitService.addOrganisationUnit(parent);
    child = createOrganisationUnit('B', parent);
    organisationUnitService.addOrganisationUnit(child);
    dataElementA = createDataElement('A');
    dataElementB = createDataElement('B');
    dataElementService.addDataElement(dataElementA);
    dataElementService.addDataElement(dataElementB);
    defaultOptionCombo = categoryService.getDefaultCategoryOptionCombo();
  }

  @Test
  @DisplayName(
      "the id is generated from hibernate_sequence with increment 1 and no pooled optimizer")
  void testIdGeneratorUsesHibernateSequence() {
    SequenceStyleGenerator generator =
        assertInstanceOf(SequenceStyleGenerator.class, persister().getIdentifierGenerator());

    assertEquals(
        "hibernate_sequence",
        generator.getDatabaseStructure().getPhysicalName().getObjectName().getText());
    assertEquals(1, generator.getDatabaseStructure().getIncrementSize());
    assertInstanceOf(NoopOptimizer.class, generator.getOptimizer());
  }

  @Test
  @DisplayName("every mapped property is written to its column and read back")
  void testColumnsRoundTrip() {
    MinMaxDataElement value =
        new MinMaxDataElement(dataElementA, child, defaultOptionCombo, -7, 42, true);
    minMaxDataElementStore.save(value);
    entityManager.flush();

    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "select dataelementid, sourceid, categoryoptioncomboid, minimumvalue, maximumvalue,"
                + " generatedvalue from minmaxdataelement where minmaxdataelementid = ?",
            value.getId());
    assertEquals(
        Map.of(
            "dataelementid",
            dataElementA.getId(),
            "sourceid",
            child.getId(),
            "categoryoptioncomboid",
            defaultOptionCombo.getId(),
            "minimumvalue",
            -7,
            "maximumvalue",
            42,
            "generatedvalue",
            true),
        row);

    clearSession();

    MinMaxDataElement reloaded = minMaxDataElementStore.get(value.getId());
    assertEquals(dataElementA.getUid(), reloaded.getDataElement().getUid());
    assertEquals(child.getUid(), reloaded.getSource().getUid());
    assertEquals(defaultOptionCombo.getUid(), reloaded.getOptionCombo().getUid());
    assertEquals(-7, reloaded.getMin());
    assertEquals(42, reloaded.getMax());
    assertTrue(reloaded.isGenerated());
  }

  @Test
  @DisplayName("all six mapped properties are not-null")
  void testAllPropertiesAreNotNull() {
    EntityPersister persister = persister();
    boolean[] nullable = persister.getPropertyNullability();

    assertEquals(
        Set.of("dataElement", "source", "optionCombo", "min", "max", "generated"),
        Set.of(persister.getPropertyNames()));
    for (String property : persister.getPropertyNames()) {
      assertFalse(nullable[propertyIndex(persister, property)], property);
    }
  }

  @Test
  @DisplayName("dataElement, source and optionCombo are loaded lazily")
  void testManyToOnesAreLazy() {
    EntityPersister persister = persister();

    for (String property : List.of("dataElement", "source", "optionCombo")) {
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
  @DisplayName("the HQL deletes by data element, option combo, org unit and org unit subtree")
  void testHqlDeletes() {
    saveValue(dataElementA, parent);
    saveValue(dataElementA, child);
    saveValue(dataElementB, parent);
    saveValue(dataElementB, child);

    minMaxDataElementStore.delete(List.of(dataElementB), parent);
    assertEquals(List.of("A:A", "A:B"), storedRows());

    minMaxDataElementStore.delete(child);
    assertEquals(List.of("A:A"), storedRows());

    saveValue(dataElementB, child);
    minMaxDataElementStore.delete(dataElementA);
    assertEquals(List.of("B:B"), storedRows());

    minMaxDataElementStore.delete(defaultOptionCombo);
    assertEquals(List.of(), storedRows());
  }

  @Test
  @DisplayName("an uninitialized proxy equals a plain value with the same key")
  void testProxyEqualsPlainValueWithSameKey() {
    MinMaxDataElement value = saveValue(dataElementA, child);
    clearSession();

    MinMaxDataElement proxy = entityManager.getReference(MinMaxDataElement.class, value.getId());
    MinMaxDataElement plain =
        new MinMaxDataElement(
            dataElementService.getDataElement(dataElementA.getUid()),
            organisationUnitService.getOrganisationUnit(child.getUid()),
            categoryService.getDefaultCategoryOptionCombo(),
            1,
            2);

    assertFalse(Hibernate.isInitialized(proxy));
    assertEquals(plain, proxy);
    assertEquals(proxy, plain);
    assertEquals(plain.hashCode(), proxy.hashCode());
  }

  private MinMaxDataElement saveValue(DataElement dataElement, OrganisationUnit source) {
    MinMaxDataElement value =
        new MinMaxDataElement(dataElement, source, defaultOptionCombo, 0, 100);
    minMaxDataElementStore.save(value);
    entityManager.flush();
    return value;
  }

  /** The stored rows as "{data element code suffix}:{org unit code suffix}", sorted. */
  private List<String> storedRows() {
    entityManager.flush();
    return jdbcTemplate.queryForList(
        "select right(de.code, 1) || ':' || right(ou.code, 1) from minmaxdataelement m"
            + " join dataelement de on de.dataelementid = m.dataelementid"
            + " join organisationunit ou on ou.organisationunitid = m.sourceid"
            + " order by 1",
        String.class);
  }

  private EntityPersister persister() {
    return entityManagerFactory
        .unwrap(SessionFactoryImplementor.class)
        .getMetamodel()
        .entityPersister(MinMaxDataElement.class);
  }

  private static int propertyIndex(EntityPersister persister, String property) {
    return persister.getEntityMetamodel().getPropertyIndex(property);
  }
}
