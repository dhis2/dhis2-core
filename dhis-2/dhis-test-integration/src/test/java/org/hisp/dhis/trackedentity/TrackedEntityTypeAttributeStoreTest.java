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
package org.hisp.dhis.trackedentity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.common.collect.Lists;
import jakarta.persistence.EntityManagerFactory;
import java.sql.Timestamp;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.id.enhanced.NoopOptimizer;
import org.hibernate.id.enhanced.SequenceStyleGenerator;
import org.hibernate.persister.entity.EntityPersister;
import org.hibernate.type.ManyToOneType;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.hisp.dhis.user.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestInstance.Lifecycle;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@TestInstance(Lifecycle.PER_CLASS)
@Transactional
class TrackedEntityTypeAttributeStoreTest extends PostgresIntegrationTestBase {

  @Autowired private TrackedEntityTypeStore entityTypeStore;

  @Autowired private TrackedEntityAttributeStore attributeStore;

  @Autowired private TrackedEntityTypeAttributeStore entityTypeAttributeStore;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private EntityManagerFactory entityManagerFactory;

  @Test
  void testGetAttributesByTrackedEntityTypes() {
    TrackedEntityType entityTypeA = createTrackedEntityType('A');
    TrackedEntityType entityTypeB = createTrackedEntityType('B');
    TrackedEntityType entityTypeC = createTrackedEntityType('C');
    entityTypeStore.save(entityTypeA);
    entityTypeStore.save(entityTypeB);
    entityTypeStore.save(entityTypeC);
    TrackedEntityAttribute attributeA = createTrackedEntityAttribute('A');
    attributeStore.save(attributeA);
    TrackedEntityTypeAttribute typeAttributeA = new TrackedEntityTypeAttribute();
    typeAttributeA.setTrackedEntityType(entityTypeA);
    typeAttributeA.setTrackedEntityAttribute(attributeA);
    TrackedEntityTypeAttribute typeAttributeB = new TrackedEntityTypeAttribute();
    typeAttributeB.setTrackedEntityType(entityTypeB);
    typeAttributeB.setTrackedEntityAttribute(attributeA);
    TrackedEntityTypeAttribute typeAttributeC = new TrackedEntityTypeAttribute();
    typeAttributeC.setTrackedEntityType(entityTypeA);
    typeAttributeC.setTrackedEntityAttribute(attributeA);
    entityTypeAttributeStore.save(typeAttributeA);
    entityTypeAttributeStore.save(typeAttributeB);
    entityTypeAttributeStore.save(typeAttributeC);
    assertEquals(1, entityTypeAttributeStore.getAttributes(Lists.newArrayList(entityTypeA)).size());
    assertEquals(1, entityTypeAttributeStore.getAttributes(Lists.newArrayList(entityTypeB)).size());
    assertEquals(0, entityTypeAttributeStore.getAttributes(Lists.newArrayList(entityTypeC)).size());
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
    TrackedEntityType type = createTrackedEntityType('D');
    entityTypeStore.save(type);
    TrackedEntityAttribute attribute = createTrackedEntityAttribute('D');
    attributeStore.save(attribute);
    User user = getAdminUser();
    Date created = new Date(1_600_000_000_000L);
    Date lastUpdated = new Date(1_700_000_000_000L);
    TrackedEntityTypeAttribute typeAttribute =
        new TrackedEntityTypeAttribute(type, attribute, true, true);
    typeAttribute.setUid("tetaRoundT1");
    typeAttribute.setCode("TETA_ROUND_TRIP");
    typeAttribute.setCreated(created);
    typeAttribute.setLastUpdated(lastUpdated);
    typeAttribute.setLastUpdatedBy(user);
    typeAttribute.setSearchable(true);
    entityManager.persist(typeAttribute);
    entityManager.flush();

    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "select uid, code, created, lastupdated, lastupdatedby, trackedentitytypeid,"
                + " trackedentityattributeid, displayinlist, mandatory, searchable"
                + " from trackedentitytypeattribute where trackedentitytypeattributeid = ?",
            typeAttribute.getId());
    assertEquals(
        Map.ofEntries(
            Map.entry("uid", "tetaRoundT1"),
            Map.entry("code", "TETA_ROUND_TRIP"),
            Map.entry("created", new Timestamp(created.getTime())),
            Map.entry("lastupdated", new Timestamp(lastUpdated.getTime())),
            Map.entry("lastupdatedby", user.getId()),
            Map.entry("trackedentitytypeid", type.getId()),
            Map.entry("trackedentityattributeid", attribute.getId()),
            Map.entry("displayinlist", true),
            Map.entry("mandatory", true),
            Map.entry("searchable", true)),
        row);

    clearSessionAndSecondLevelCache();

    TrackedEntityTypeAttribute reloaded =
        entityManager.find(TrackedEntityTypeAttribute.class, typeAttribute.getId());
    assertEquals("tetaRoundT1", reloaded.getUid());
    assertEquals("TETA_ROUND_TRIP", reloaded.getCode());
    assertEquals(created.getTime(), reloaded.getCreated().getTime());
    assertEquals(lastUpdated.getTime(), reloaded.getLastUpdated().getTime());
    assertEquals(user.getUid(), reloaded.getLastUpdatedBy().getUid());
    assertEquals(type.getUid(), reloaded.getTrackedEntityType().getUid());
    assertEquals(attribute.getUid(), reloaded.getTrackedEntityAttribute().getUid());
    assertTrue(reloaded.isDisplayInList());
    assertTrue(reloaded.isMandatory());
    assertTrue(reloaded.isSearchable());
  }

  @Test
  @DisplayName(
      "uid, created, lastUpdated and trackedEntityAttribute are mapped not-null, the other"
          + " properties not")
  void testNullability() {
    EntityPersister persister = persister();
    boolean[] nullable = persister.getPropertyNullability();

    assertEquals(
        Set.of(
            "uid",
            "code",
            "created",
            "lastUpdated",
            "lastUpdatedBy",
            "trackedEntityType",
            "trackedEntityAttribute",
            "displayInList",
            "mandatory",
            "searchable"),
        Set.of(persister.getPropertyNames()));
    for (String property : List.of("uid", "created", "lastUpdated", "trackedEntityAttribute")) {
      assertFalse(nullable[propertyIndex(persister, property)], property);
    }
    for (String property :
        List.of(
            "code",
            "lastUpdatedBy",
            "trackedEntityType",
            "displayInList",
            "mandatory",
            "searchable")) {
      assertTrue(nullable[propertyIndex(persister, property)], property);
    }
  }

  @Test
  @DisplayName("created is not updatable, lastUpdated is")
  void testCreatedIsNotUpdatable() {
    EntityPersister persister = persister();
    boolean[] updatable = persister.getPropertyUpdateability();

    assertFalse(updatable[propertyIndex(persister, "created")]);
    assertTrue(updatable[propertyIndex(persister, "lastUpdated")]);
  }

  @Test
  @DisplayName("trackedEntityType, trackedEntityAttribute and lastUpdatedBy are loaded lazily")
  void testManyToOnesAreLazy() {
    EntityPersister persister = persister();

    for (String property :
        List.of("trackedEntityType", "trackedEntityAttribute", "lastUpdatedBy")) {
      ManyToOneType type =
          assertInstanceOf(ManyToOneType.class, persister.getPropertyType(property));
      assertFalse(type.isEager(null), property);
    }
  }

  @Test
  @DisplayName("the entity is not second-level cached")
  void testEntityIsNotCached() {
    EntityPersister persister = persister();

    assertFalse(persister.canReadFromCache());
    assertNull(persister.getCacheAccessStrategy());
  }

  @Test
  @DisplayName(
      "a tracked entity type saves its attributes by cascade, loads them in list order and"
          + " deletes a removed one")
  void testTrackedEntityTypeOwnsAttributesInListOrder() {
    TrackedEntityType type = createTrackedEntityType('E');
    TrackedEntityAttribute attributeA = createTrackedEntityAttribute('E');
    TrackedEntityAttribute attributeB = createTrackedEntityAttribute('F');
    attributeStore.save(attributeA);
    attributeStore.save(attributeB);
    TrackedEntityTypeAttribute first = new TrackedEntityTypeAttribute(type, attributeB);
    TrackedEntityTypeAttribute second = new TrackedEntityTypeAttribute(type, attributeA);
    type.getTrackedEntityTypeAttributes().add(first);
    type.getTrackedEntityTypeAttributes().add(second);
    entityTypeStore.save(type);
    entityManager.flush();

    assertEquals(
        List.of(
            Map.of("trackedentityattributeid", attributeB.getId(), "sort_order", 1),
            Map.of("trackedentityattributeid", attributeA.getId(), "sort_order", 2)),
        jdbcTemplate.queryForList(
            "select trackedentityattributeid, sort_order from trackedentitytypeattribute"
                + " where trackedentitytypeid = ? order by sort_order",
            type.getId()));

    clearSessionAndSecondLevelCache();

    TrackedEntityType loaded = entityTypeStore.get(type.getId());
    assertEquals(
        List.of(attributeB.getUid(), attributeA.getUid()),
        loaded.getTrackedEntityTypeAttributes().stream()
            .map(a -> a.getTrackedEntityAttribute().getUid())
            .toList());
    loaded.getTrackedEntityTypeAttributes().remove(0);
    entityTypeStore.update(loaded);
    entityManager.flush();

    assertEquals(
        List.of(Map.of("trackedentityattributeid", attributeA.getId(), "sort_order", 1)),
        jdbcTemplate.queryForList(
            "select trackedentityattributeid, sort_order from trackedentitytypeattribute"
                + " where trackedentitytypeid = ?",
            type.getId()));
    assertEquals(
        0,
        jdbcTemplate.queryForObject(
            "select count(*) from trackedentitytypeattribute where trackedentitytypeattributeid = ?",
            Integer.class,
            first.getId()));
  }

  /** Reloads must hit the database, not the second-level cache. */
  private void clearSessionAndSecondLevelCache() {
    clearSession();
    entityManagerFactory.getCache().evictAll();
  }

  private EntityPersister persister() {
    return entityManagerFactory
        .unwrap(SessionFactoryImplementor.class)
        .getMetamodel()
        .entityPersister(TrackedEntityTypeAttribute.class);
  }

  private static int propertyIndex(EntityPersister persister, String property) {
    return persister.getEntityMetamodel().getPropertyIndex(property);
  }
}
