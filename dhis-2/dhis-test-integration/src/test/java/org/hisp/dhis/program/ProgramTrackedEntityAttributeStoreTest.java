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
package org.hisp.dhis.program;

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
import org.hibernate.Hibernate;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.id.enhanced.NoopOptimizer;
import org.hibernate.id.enhanced.SequenceStyleGenerator;
import org.hibernate.persister.entity.EntityPersister;
import org.hibernate.type.CustomType;
import org.hibernate.type.ManyToOneType;
import org.hisp.dhis.hibernate.jsonb.type.JsonDeviceRenderTypeMap;
import org.hisp.dhis.render.DeviceRenderTypeMap;
import org.hisp.dhis.render.RenderDevice;
import org.hisp.dhis.render.type.ValueTypeRenderingObject;
import org.hisp.dhis.render.type.ValueTypeRenderingType;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.hisp.dhis.trackedentity.TrackedEntityAttribute;
import org.hisp.dhis.trackedentity.TrackedEntityAttributeStore;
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
class ProgramTrackedEntityAttributeStoreTest extends PostgresIntegrationTestBase {

  @Autowired private ProgramStore programStore;

  @Autowired private TrackedEntityAttributeStore attributeStore;

  @Autowired private ProgramTrackedEntityAttributeStore teaStore;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private EntityManagerFactory entityManagerFactory;

  @Test
  void testGetAttributesByPrograms() {
    Program programA = createProgram('A');
    Program programB = createProgram('B');
    Program programC = createProgram('C');
    programStore.save(programB);
    programStore.save(programA);
    programStore.save(programC);
    TrackedEntityAttribute attributeA = createTrackedEntityAttribute('A');
    attributeStore.save(attributeA);
    ProgramTrackedEntityAttribute tea = createProgramTrackedEntityAttribute(programA, attributeA);
    ProgramTrackedEntityAttribute teb = createProgramTrackedEntityAttribute(programC, attributeA);
    teaStore.save(tea);
    teaStore.save(teb);
    assertEquals(1, teaStore.getAttributes(Lists.newArrayList(programA)).size());
    assertEquals(0, teaStore.getAttributes(Lists.newArrayList(programB)).size());
  }

  @Test
  void testGetByProgramAndAttribute() {
    Program program = createProgram('G');
    programStore.save(program);
    TrackedEntityAttribute attributeA = createTrackedEntityAttribute('G');
    TrackedEntityAttribute attributeB = createTrackedEntityAttribute('H');
    attributeStore.save(attributeA);
    attributeStore.save(attributeB);
    ProgramTrackedEntityAttribute programAttribute =
        createProgramTrackedEntityAttribute(program, attributeA);
    teaStore.save(programAttribute);

    assertEquals(programAttribute, teaStore.get(program, attributeA));
    assertNull(teaStore.get(program, attributeB));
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
    Program program = createProgram('D');
    programStore.save(program);
    TrackedEntityAttribute attribute = createTrackedEntityAttribute('D');
    attributeStore.save(attribute);
    User user = getAdminUser();
    Date created = new Date(1_600_000_000_000L);
    Date lastUpdated = new Date(1_700_000_000_000L);
    ProgramTrackedEntityAttribute programAttribute =
        new ProgramTrackedEntityAttribute(program, attribute, true, true, true);
    programAttribute.setUid("pteaRoundT1");
    programAttribute.setCode("PTEA_ROUND_TRIP");
    programAttribute.setCreated(created);
    programAttribute.setLastUpdated(lastUpdated);
    programAttribute.setLastUpdatedBy(user);
    programAttribute.setSortOrder(7);
    programAttribute.setRenderOptionsAsRadio(true);
    programAttribute.setRenderType(
        renderType(RenderDevice.MOBILE, ValueTypeRenderingType.VERTICAL_RADIOBUTTONS));
    programAttribute.setSearchable(true);
    entityManager.persist(programAttribute);
    entityManager.flush();

    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "select uid, code, created, lastupdated, lastupdatedby, programid,"
                + " trackedentityattributeid, displayinlist, mandatory, sort_order,"
                + " allowfuturedate, renderoptionsasradio, rendertype::text as rendertype,"
                + " searchable from program_attributes where programtrackedentityattributeid = ?",
            programAttribute.getId());
    assertEquals(
        Map.ofEntries(
            Map.entry("uid", "pteaRoundT1"),
            Map.entry("code", "PTEA_ROUND_TRIP"),
            Map.entry("created", new Timestamp(created.getTime())),
            Map.entry("lastupdated", new Timestamp(lastUpdated.getTime())),
            Map.entry("lastupdatedby", user.getId()),
            Map.entry("programid", program.getId()),
            Map.entry("trackedentityattributeid", attribute.getId()),
            Map.entry("displayinlist", true),
            Map.entry("mandatory", true),
            Map.entry("sort_order", 7),
            Map.entry("allowfuturedate", true),
            Map.entry("renderoptionsasradio", true),
            Map.entry("rendertype", "{\"MOBILE\": {\"type\": \"VERTICAL_RADIOBUTTONS\"}}"),
            Map.entry("searchable", true)),
        row);

    clearSessionAndSecondLevelCache();

    ProgramTrackedEntityAttribute reloaded =
        entityManager.find(ProgramTrackedEntityAttribute.class, programAttribute.getId());
    assertEquals("pteaRoundT1", reloaded.getUid());
    assertEquals("PTEA_ROUND_TRIP", reloaded.getCode());
    assertEquals(created.getTime(), reloaded.getCreated().getTime());
    assertEquals(lastUpdated.getTime(), reloaded.getLastUpdated().getTime());
    assertEquals(user.getUid(), reloaded.getLastUpdatedBy().getUid());
    assertEquals(program.getUid(), reloaded.getProgram().getUid());
    assertEquals(attribute.getUid(), reloaded.getAttribute().getUid());
    assertTrue(reloaded.isDisplayInList());
    assertTrue(reloaded.isMandatory());
    assertEquals(7, reloaded.getSortOrder());
    assertTrue(reloaded.getAllowFutureDate());
    assertTrue(reloaded.getRenderOptionsAsRadio());
    assertEquals(
        ValueTypeRenderingType.VERTICAL_RADIOBUTTONS,
        reloaded.getRenderType().get(RenderDevice.MOBILE).getType());
    assertTrue(reloaded.isSearchable());
  }

  @Test
  @DisplayName("an unset mandatory flag is stored as false, a NULL column is read as false")
  void testUnsetMandatoryIsStoredAsFalse() {
    Program program = createProgram('E');
    programStore.save(program);
    TrackedEntityAttribute attribute = createTrackedEntityAttribute('E');
    attributeStore.save(attribute);
    ProgramTrackedEntityAttribute programAttribute =
        createProgramTrackedEntityAttribute(program, attribute);
    programAttribute.setMandatory(null);
    entityManager.persist(programAttribute);
    entityManager.flush();

    assertEquals(Boolean.FALSE, mandatoryColumn(programAttribute));

    jdbcTemplate.update(
        "update program_attributes set mandatory = null where programtrackedentityattributeid = ?",
        programAttribute.getId());
    clearSessionAndSecondLevelCache();

    ProgramTrackedEntityAttribute reloaded =
        entityManager.find(ProgramTrackedEntityAttribute.class, programAttribute.getId());
    assertFalse(reloaded.isMandatory());
  }

  @Test
  @DisplayName("renderType is bound with the jbValueRenderType JSON type")
  void testRenderTypeUsesValueRenderType() {
    CustomType type = assertInstanceOf(CustomType.class, persister().getPropertyType("renderType"));

    assertInstanceOf(JsonDeviceRenderTypeMap.class, type.getUserType());
    assertEquals(DeviceRenderTypeMap.class, type.getReturnedClass());
  }

  @Test
  @DisplayName(
      "uid, created, lastUpdated and attribute are mapped not-null, the other properties not")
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
            "program",
            "attribute",
            "displayInList",
            "mandatory",
            "sortOrder",
            "allowFutureDate",
            "renderOptionsAsRadio",
            "renderType",
            "searchable"),
        Set.of(persister.getPropertyNames()));
    for (String property : List.of("uid", "created", "lastUpdated", "attribute")) {
      assertFalse(nullable[propertyIndex(persister, property)], property);
    }
    for (String property :
        List.of(
            "code",
            "lastUpdatedBy",
            "program",
            "displayInList",
            "mandatory",
            "sortOrder",
            "allowFutureDate",
            "renderOptionsAsRadio",
            "renderType",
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
  @DisplayName("program, attribute and lastUpdatedBy are loaded lazily")
  void testManyToOnesAreLazy() {
    EntityPersister persister = persister();

    for (String property : List.of("program", "attribute", "lastUpdatedBy")) {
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
  @DisplayName("an uninitialized proxy equals the loaded attribute with the same identity")
  void testProxyEqualsLoadedAttribute() {
    Program program = createProgram('F');
    programStore.save(program);
    TrackedEntityAttribute attribute = createTrackedEntityAttribute('F');
    attributeStore.save(attribute);
    ProgramTrackedEntityAttribute programAttribute =
        createProgramTrackedEntityAttribute(program, attribute);
    programAttribute.setCode("PTEA_PROXY");
    teaStore.save(programAttribute);
    entityManager.flush();
    clearSessionAndSecondLevelCache();

    ProgramTrackedEntityAttribute proxy =
        entityManager.getReference(ProgramTrackedEntityAttribute.class, programAttribute.getId());
    assertFalse(Hibernate.isInitialized(proxy));

    assertEquals(proxy, programAttribute);
    assertEquals(programAttribute, proxy);
    assertEquals(programAttribute.hashCode(), proxy.hashCode());
  }

  @Test
  @DisplayName(
      "a program saves its attributes by cascade, loads them in list order and deletes a removed"
          + " one")
  void testProgramOwnsAttributesInListOrder() {
    Program program = createProgram('I');
    TrackedEntityAttribute attributeA = createTrackedEntityAttribute('I');
    TrackedEntityAttribute attributeB = createTrackedEntityAttribute('J');
    attributeStore.save(attributeA);
    attributeStore.save(attributeB);
    ProgramTrackedEntityAttribute first = createProgramTrackedEntityAttribute(program, attributeB);
    ProgramTrackedEntityAttribute second = createProgramTrackedEntityAttribute(program, attributeA);
    program.getProgramAttributes().add(first);
    program.getProgramAttributes().add(second);
    programStore.save(program);
    entityManager.flush();

    assertEquals(
        List.of(
            Map.of("trackedentityattributeid", attributeB.getId(), "sort_order", 1),
            Map.of("trackedentityattributeid", attributeA.getId(), "sort_order", 2)),
        jdbcTemplate.queryForList(
            "select trackedentityattributeid, sort_order from program_attributes"
                + " where programid = ? order by sort_order",
            program.getId()));

    clearSessionAndSecondLevelCache();

    Program loaded = programStore.get(program.getId());
    assertEquals(
        List.of(attributeB.getUid(), attributeA.getUid()),
        loaded.getProgramAttributes().stream().map(a -> a.getAttribute().getUid()).toList());
    loaded.getProgramAttributes().remove(0);
    programStore.update(loaded);
    entityManager.flush();

    assertEquals(
        List.of(Map.of("trackedentityattributeid", attributeA.getId(), "sort_order", 1)),
        jdbcTemplate.queryForList(
            "select trackedentityattributeid, sort_order from program_attributes"
                + " where programid = ?",
            program.getId()));
    assertEquals(
        0,
        jdbcTemplate.queryForObject(
            "select count(*) from program_attributes where programtrackedentityattributeid = ?",
            Integer.class,
            first.getId()));
  }

  private Boolean mandatoryColumn(ProgramTrackedEntityAttribute programAttribute) {
    return jdbcTemplate.queryForObject(
        "select mandatory from program_attributes where programtrackedentityattributeid = ?",
        Boolean.class,
        programAttribute.getId());
  }

  private static DeviceRenderTypeMap<ValueTypeRenderingObject> renderType(
      RenderDevice device, ValueTypeRenderingType type) {
    DeviceRenderTypeMap<ValueTypeRenderingObject> renderType = new DeviceRenderTypeMap<>();
    renderType.put(device, new ValueTypeRenderingObject(type));
    return renderType;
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
        .entityPersister(ProgramTrackedEntityAttribute.class);
  }

  private static int propertyIndex(EntityPersister persister, String property) {
    return persister.getEntityMetamodel().getPropertyIndex(property);
  }
}
