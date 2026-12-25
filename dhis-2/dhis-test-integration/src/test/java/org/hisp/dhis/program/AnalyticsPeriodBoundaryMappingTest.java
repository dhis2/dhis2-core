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
package org.hisp.dhis.program;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManagerFactory;
import java.sql.Timestamp;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.hibernate.Hibernate;
import org.hibernate.cache.spi.access.AccessType;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.id.enhanced.NoopOptimizer;
import org.hibernate.id.enhanced.SequenceStyleGenerator;
import org.hibernate.persister.entity.EntityPersister;
import org.hibernate.type.ManyToOneType;
import org.hisp.dhis.period.MonthlyPeriodType;
import org.hisp.dhis.period.PeriodService;
import org.hisp.dhis.period.PeriodType;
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
class AnalyticsPeriodBoundaryMappingTest extends PostgresIntegrationTestBase {

  @Autowired private ProgramStore programStore;

  @Autowired private ProgramIndicatorStore programIndicatorStore;

  @Autowired private PeriodService periodService;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private EntityManagerFactory entityManagerFactory;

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
    ProgramIndicator indicator = saveProgramIndicator('A');
    PeriodType monthly = periodService.reloadPeriodType(new MonthlyPeriodType());
    User user = getAdminUser();
    Date created = new Date(1_600_000_000_000L);
    Date lastUpdated = new Date(1_700_000_000_000L);
    AnalyticsPeriodBoundary boundary =
        new AnalyticsPeriodBoundary(
            "PS_EVENTDATE:apbStageAA1",
            AnalyticsPeriodBoundaryType.AFTER_END_OF_REPORTING_PERIOD,
            monthly,
            -3);
    boundary.setUid("apbRoundTr1");
    boundary.setCode("APB_ROUND_TRIP");
    boundary.setCreated(created);
    boundary.setLastUpdated(lastUpdated);
    boundary.setLastUpdatedBy(user);
    boundary.setProgramIndicator(indicator);
    entityManager.persist(boundary);
    entityManager.flush();

    Map<String, Object> row =
        jdbcTemplate.queryForMap(
            "select uid, code, created, lastupdated, lastupdatedby, boundarytarget,"
                + " analyticsperiodboundarytype, offsetperiods, offsetperiodtypeid,"
                + " programindicatorid from periodboundary where periodboundaryid = ?",
            boundary.getId());
    assertEquals(
        Map.ofEntries(
            Map.entry("uid", "apbRoundTr1"),
            Map.entry("code", "APB_ROUND_TRIP"),
            Map.entry("created", new Timestamp(created.getTime())),
            Map.entry("lastupdated", new Timestamp(lastUpdated.getTime())),
            Map.entry("lastupdatedby", user.getId()),
            Map.entry("boundarytarget", "PS_EVENTDATE:apbStageAA1"),
            Map.entry("analyticsperiodboundarytype", "AFTER_END_OF_REPORTING_PERIOD"),
            Map.entry("offsetperiods", -3),
            Map.entry("offsetperiodtypeid", monthly.getId()),
            Map.entry("programindicatorid", indicator.getId())),
        row);

    clearSessionAndSecondLevelCache();

    AnalyticsPeriodBoundary reloaded =
        entityManager.find(AnalyticsPeriodBoundary.class, boundary.getId());
    assertEquals("apbRoundTr1", reloaded.getUid());
    assertEquals("APB_ROUND_TRIP", reloaded.getCode());
    assertEquals(created.getTime(), reloaded.getCreated().getTime());
    assertEquals(lastUpdated.getTime(), reloaded.getLastUpdated().getTime());
    assertEquals(user.getUid(), reloaded.getLastUpdatedBy().getUid());
    assertEquals("PS_EVENTDATE:apbStageAA1", reloaded.getBoundaryTarget());
    assertEquals(
        AnalyticsPeriodBoundaryType.AFTER_END_OF_REPORTING_PERIOD,
        reloaded.getAnalyticsPeriodBoundaryType());
    assertEquals(-3, reloaded.getOffsetPeriods());
    assertEquals(monthly.getId(), reloaded.getOffsetPeriodType().getId());
    assertEquals(indicator.getUid(), reloaded.getProgramIndicator().getUid());
  }

  @Test
  @DisplayName("uid, created and lastUpdated are mapped not-null, the other properties not")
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
            "boundaryTarget",
            "analyticsPeriodBoundaryType",
            "offsetPeriodType",
            "offsetPeriods",
            "programIndicator"),
        Set.of(persister.getPropertyNames()));
    for (String property : List.of("uid", "created", "lastUpdated")) {
      assertFalse(nullable[propertyIndex(persister, property)], property);
    }
    for (String property :
        List.of(
            "code",
            "lastUpdatedBy",
            "boundaryTarget",
            "analyticsPeriodBoundaryType",
            "offsetPeriodType",
            "offsetPeriods",
            "programIndicator")) {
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
  @DisplayName("offsetPeriodType, programIndicator and lastUpdatedBy are loaded lazily")
  void testManyToOnesAreLazy() {
    EntityPersister persister = persister();

    for (String property : List.of("offsetPeriodType", "programIndicator", "lastUpdatedBy")) {
      ManyToOneType type =
          assertInstanceOf(ManyToOneType.class, persister.getPropertyType(property));
      assertFalse(type.isEager(null), property);
    }
  }

  @Test
  @DisplayName("the entity is second-level cached read-write")
  void testEntityIsCachedReadWrite() {
    assertEquals(AccessType.READ_WRITE, persister().getCacheAccessStrategy().getAccessType());
  }

  @Test
  @DisplayName(
      "a program indicator saves its boundaries by cascade, links them by programindicatorid and"
          + " deletes a removed one")
  void testProgramIndicatorOwnsItsBoundaries() {
    ProgramIndicator indicator = saveProgramIndicator('B');
    List<Long> boundaryIds = boundaryIds(indicator);
    assertEquals(2, boundaryIds.size());

    clearSessionAndSecondLevelCache();

    ProgramIndicator loaded = programIndicatorStore.get(indicator.getId());
    assertEquals(2, loaded.getAnalyticsPeriodBoundaries().size());
    AnalyticsPeriodBoundary removed =
        loaded.getAnalyticsPeriodBoundaries().stream()
            .filter(b -> b.getOffsetPeriodType() == null)
            .findFirst()
            .orElseThrow();
    loaded.getAnalyticsPeriodBoundaries().remove(removed);
    programIndicatorStore.update(loaded);
    entityManager.flush();

    assertEquals(
        boundaryIds.stream().filter(id -> id != removed.getId()).toList(), boundaryIds(indicator));
    assertEquals(
        0,
        jdbcTemplate.queryForObject(
            "select count(*) from periodboundary where periodboundaryid = ?",
            Integer.class,
            removed.getId()));
  }

  @Test
  @DisplayName("an uninitialized proxy equals a plain boundary with the same settings")
  void testProxyEqualsPlainBoundaryWithSameSettings() {
    PeriodType monthly = periodService.reloadPeriodType(new MonthlyPeriodType());
    AnalyticsPeriodBoundary boundary =
        new AnalyticsPeriodBoundary(
            AnalyticsPeriodBoundary.EVENT_DATE,
            AnalyticsPeriodBoundaryType.AFTER_START_OF_REPORTING_PERIOD,
            monthly,
            2);
    boundary.setAutoFields();
    entityManager.persist(boundary);
    entityManager.flush();
    clearSessionAndSecondLevelCache();

    AnalyticsPeriodBoundary proxy =
        entityManager.getReference(AnalyticsPeriodBoundary.class, boundary.getId());
    AnalyticsPeriodBoundary plain =
        new AnalyticsPeriodBoundary(
            AnalyticsPeriodBoundary.EVENT_DATE,
            AnalyticsPeriodBoundaryType.AFTER_START_OF_REPORTING_PERIOD,
            entityManager.getReference(PeriodType.class, monthly.getId()),
            2);

    assertFalse(Hibernate.isInitialized(proxy));
    assertEquals(plain, proxy);
    assertEquals(proxy, plain);
    assertEquals(plain.hashCode(), proxy.hashCode());
  }

  /** A program indicator with an event date boundary pair, one with a monthly offset. */
  private ProgramIndicator saveProgramIndicator(char uniqueCharacter) {
    Program program = createProgram(uniqueCharacter);
    programStore.save(program);
    ProgramIndicator indicator =
        createProgramIndicator(
            uniqueCharacter,
            AnalyticsType.EVENT,
            program,
            "1",
            null,
            periodService.reloadPeriodType(new MonthlyPeriodType()),
            -1);
    programIndicatorStore.save(indicator);
    entityManager.flush();
    return indicator;
  }

  private List<Long> boundaryIds(ProgramIndicator indicator) {
    return jdbcTemplate.queryForList(
        "select periodboundaryid from periodboundary where programindicatorid = ?"
            + " order by periodboundaryid",
        Long.class,
        indicator.getId());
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
        .entityPersister(AnalyticsPeriodBoundary.class);
  }

  private static int propertyIndex(EntityPersister persister, String property) {
    return persister.getEntityMetamodel().getPropertyIndex(property);
  }
}
