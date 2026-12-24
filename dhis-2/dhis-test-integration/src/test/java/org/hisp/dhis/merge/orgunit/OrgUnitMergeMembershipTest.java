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
package org.hisp.dhis.merge.orgunit;

import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;
import static org.hisp.dhis.test.TestBase.createCategoryOption;
import static org.hisp.dhis.test.TestBase.createDataSet;
import static org.hisp.dhis.test.TestBase.createOrganisationUnitGroup;
import static org.hisp.dhis.test.TestBase.createProgram;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.AvailableSettings;
import org.hibernate.stat.Statistics;
import org.hisp.dhis.cacheinvalidation.redis.CacheInvalidationMessagePublisher;
import org.hisp.dhis.cacheinvalidation.redis.CacheInvalidationPreStartupRoutine;
import org.hisp.dhis.category.CategoryOption;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.organisationunit.OrganisationUnitGroup;
import org.hisp.dhis.period.MonthlyPeriodType;
import org.hisp.dhis.period.PeriodService;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.test.config.PostgresTestConfigOverride;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Verifies that an org unit merge moves the memberships of the sources to the target without
 * loading the other members of each org unit group, data set, program and category option, and that
 * the session, the second level cache, the query cache and the other cluster nodes see the result.
 *
 * <p>Deliberately not {@code @Transactional}, so that each merge commits or rolls back its own
 * transaction. Runs with both Hibernate caches and with cache invalidation messages enabled.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@ActiveProfiles("cache-invalidation-test")
@ContextConfiguration(classes = OrgUnitMergeMembershipTest.Config.class)
class OrgUnitMergeMembershipTest extends PostgresIntegrationTestBase {

  static class Config {
    @Bean
    public PostgresTestConfigOverride postgresTestConfigOverride() {
      PostgresTestConfigOverride override = new PostgresTestConfigOverride();
      override.put(AvailableSettings.USE_QUERY_CACHE, "true");
      override.put(AvailableSettings.USE_SECOND_LEVEL_CACHE, "true");
      return override;
    }

    @Bean
    public static SessionRegistry sessionRegistry() {
      return new SessionRegistryImpl();
    }

    @Bean
    public String cacheInvalidationServerId() {
      return "thisServer";
    }

    @Bean
    public CacheInvalidationPreStartupRoutine redisCacheInvalidationPreStartupRoutine() {
      CacheInvalidationPreStartupRoutine routine =
          new CacheInvalidationPreStartupRoutine() {
            private boolean executed;

            /** Startup routines run before each test, but a listener can be added only once. */
            @Override
            public void execute() throws Exception {
              if (!executed) {
                super.execute();
                executed = true;
              }
            }
          };
      routine.setName("redisPreStartupRoutine");
      routine.setRunlevel(20);
      routine.setSkipInTests(false);
      return routine;
    }

    @Primary
    @Bean
    RecordingMessagePublisher messagePublisher() {
      return new RecordingMessagePublisher();
    }
  }

  static class RecordingMessagePublisher implements CacheInvalidationMessagePublisher {
    private final List<String> messages = Collections.synchronizedList(new ArrayList<>());

    private Consumer<String> onPublish = message -> {};

    @Override
    public void publish(String channel, String message) {
      messages.add(message);
      onPublish.accept(message);
    }
  }

  /** The objects that own a set of org units, and how to reach both sides of the association. */
  enum Owner {
    ORG_UNIT_GROUP(
        OrganisationUnitGroup.class,
        "members",
        "groups",
        name -> createOrganisationUnitGroup(name),
        OrganisationUnitGroup::addOrganisationUnit,
        OrganisationUnitGroup::getMembers,
        OrganisationUnit::getGroups),
    DATA_SET(
        DataSet.class,
        "sources",
        "dataSets",
        name -> createDataSet(name),
        DataSet::addOrganisationUnit,
        DataSet::getSources,
        OrganisationUnit::getDataSets),
    PROGRAM(
        Program.class,
        "organisationUnits",
        "programs",
        name -> createProgram(name),
        Program::addOrganisationUnit,
        Program::getOrganisationUnits,
        OrganisationUnit::getPrograms),
    CATEGORY_OPTION(
        CategoryOption.class,
        "organisationUnits",
        "categoryOptions",
        name -> createCategoryOption(name),
        CategoryOption::addOrganisationUnit,
        CategoryOption::getOrganisationUnits,
        OrganisationUnit::getCategoryOptions);

    private final Class<? extends IdentifiableObject> type;
    private final String property;
    private final String inverseProperty;
    private final Function<Character, IdentifiableObject> factory;
    private final BiConsumer<IdentifiableObject, OrganisationUnit> add;
    private final Function<IdentifiableObject, Set<OrganisationUnit>> orgUnits;
    private final Function<OrganisationUnit, Set<? extends IdentifiableObject>> owners;

    <T extends IdentifiableObject> Owner(
        Class<T> type,
        String property,
        String inverseProperty,
        Function<Character, T> factory,
        BiConsumer<T, OrganisationUnit> add,
        Function<T, Set<OrganisationUnit>> orgUnits,
        Function<OrganisationUnit, Set<T>> owners) {
      this.type = type;
      this.property = property;
      this.inverseProperty = inverseProperty;
      this.factory = factory::apply;
      this.add = (owner, unit) -> add.accept(type.cast(owner), unit);
      this.orgUnits = owner -> orgUnits.apply(type.cast(owner));
      this.owners = owners::apply;
    }

    String role() {
      return type.getName() + "." + property;
    }
  }

  @Autowired private OrgUnitMergeService service;

  @Autowired private IdentifiableObjectManager manager;

  @Autowired private PeriodService periodService;

  @Autowired private TransactionTemplate transactionTemplate;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private RecordingMessagePublisher messagePublisher;

  private SessionFactory sessionFactory;

  private OrganisationUnit sourceA;

  private OrganisationUnit sourceB;

  private OrganisationUnit sourceWithoutOwner;

  private OrganisationUnit target;

  private OrganisationUnit other;

  @BeforeEach
  void setUp() {
    sessionFactory = entityManager.unwrap(Session.class).getSessionFactory();
    sourceA = saveOrgUnit("sourceA");
    sourceB = saveOrgUnit("sourceB");
    sourceWithoutOwner = saveOrgUnit("sourceWithoutOwner");
    target = saveOrgUnit("target");
    other = saveOrgUnit("other");
  }

  static Stream<Arguments> ownersAndDeleteSources() {
    return Stream.of(Owner.values())
        .flatMap(owner -> Stream.of(false, true).map(delete -> Arguments.of(owner, delete)));
  }

  @ParameterizedTest(name = "{0}, deleteSources={1}")
  @MethodSource("ownersAndDeleteSources")
  @DisplayName("The number of org units a merge loads does not depend on the unrelated members")
  void testMergeDoesNotLoadUnrelatedMembers(Owner type, boolean deleteSources)
      throws ConflictException {
    long small = orgUnitsLoadedByMerge(type, 'A', 2, deleteSources);
    long large = orgUnitsLoadedByMerge(type, 'B', 40, deleteSources);

    assertEquals(small, large);
  }

  /**
   * Merges two org units, one of them with an owner that has the given number of other members, and
   * returns the number of org units read from the database.
   */
  private long orgUnitsLoadedByMerge(
      Owner type, char name, int unrelatedMembers, boolean deleteSources) throws ConflictException {
    OrganisationUnit source1 = saveOrgUnit("load" + name + "source1");
    OrganisationUnit source2 = saveOrgUnit("load" + name + "source2");
    OrganisationUnit mergeTarget = saveOrgUnit("load" + name + "target");
    List<OrganisationUnit> members = new ArrayList<>(List.of(source1));
    for (int i = 0; i < unrelatedMembers; i++) {
      members.add(saveOrgUnit("load" + name + i));
    }
    saveOwner(type, name, members.toArray(OrganisationUnit[]::new));
    entityManager.clear();
    sessionFactory.getCache().evictAllRegions();
    Statistics statistics = sessionFactory.getStatistics();
    statistics.setStatisticsEnabled(true);
    statistics.clear();

    service.merge(query(mergeTarget, deleteSources, source1, source2));

    return statistics.getEntityStatistics(OrganisationUnit.class.getName()).getLoadCount();
  }

  @ParameterizedTest(name = "{0}, deleteSources={1}")
  @MethodSource("ownersAndDeleteSources")
  @DisplayName("A merge replaces the sources with the target and keeps all other members")
  void testMergeMovesMembershipsToTarget(Owner type, boolean deleteSources)
      throws ConflictException {
    IdentifiableObject withBothSources = saveOwner(type, 'A', sourceA, sourceB, other);
    IdentifiableObject withTarget = saveOwner(type, 'B', sourceA, target, other);
    IdentifiableObject withoutSource = saveOwner(type, 'C', target, other);
    entityManager.clear();
    Statistics statistics = sessionFactory.getStatistics();
    statistics.setStatisticsEnabled(true);
    statistics.clear();
    // Fills the second level cache and the query cache with the state before the merge
    assertEquals(Set.of(withoutSource.getUid()), ownersWithTwoMembersByQuery(type));
    assertEquals(1, statistics.getQueryCachePutCount());
    Map<String, Set<String>> before = membersByOwner(type);
    assertEquals(Set.of("sourceA", "sourceB", "other"), before.get(withBothSources.getUid()));
    Map<String, Long> lastUpdated = lastUpdatedByOwner(type);
    statistics.clear();

    service.merge(query(target, deleteSources, sourceA, sourceB, sourceWithoutOwner));

    assertEquals(
        0,
        statistics.getEntityStatistics(type.type.getName()).getUpdateCount(),
        "the merge does not update the owners themselves");
    assertTrue(
        sessionFactory.getCache().containsCollection(type.role(), withoutSource.getId()),
        "the members of an owner that the merge does not change stay cached");
    entityManager.clear();
    Map<String, Set<String>> expected =
        Map.of(
            withBothSources.getUid(), Set.of("target", "other"),
            withTarget.getUid(), Set.of("target", "other"),
            withoutSource.getUid(), Set.of("target", "other"));
    assertEquals(expected, membersByOwner(type));
    assertEquals(expected.keySet(), ownersWithTwoMembersByQuery(type));
    assertEquals(lastUpdated, lastUpdatedByOwner(type));
    assertEquals(expected.keySet(), ownersOf(type, target));
    assertEquals(expected.keySet(), ownersOf(type, other));
    for (OrganisationUnit source : List.of(sourceA, sourceB, sourceWithoutOwner)) {
      if (deleteSources) {
        assertNull(manager.get(OrganisationUnit.class, source.getUid()));
      } else {
        assertEquals(Set.of(), ownersOf(type, source));
      }
    }
    sessionFactory.getCache().evictAllRegions();
    entityManager.clear();
    assertEquals(expected, membersByOwner(type), "the database has the same members as the cache");
  }

  @ParameterizedTest(name = "{0}, deleteSources={1}")
  @MethodSource("ownersAndDeleteSources")
  @DisplayName("A merge in a session that has the members loaded updates them and the database")
  void testMergeWithMembersLoadedInSession(Owner type, boolean deleteSources) {
    IdentifiableObject loaded = saveOwner(type, 'A', sourceA, sourceB, other);
    IdentifiableObject notLoaded = saveOwner(type, 'B', sourceB, target, other);
    entityManager.clear();
    // Fills the second level cache, which must not serve the old members after the merge
    membersByOwner(type);
    entityManager.clear();

    transactionTemplate.executeWithoutResult(
        status -> {
          IdentifiableObject owner = manager.get(type.type, loaded.getUid());
          assertEquals(3, type.orgUnits.apply(owner).size());

          merge(query(target, deleteSources, sourceA, sourceB));

          assertEquals(Set.of("target", "other"), names(type.orgUnits.apply(owner)));
          assertEquals(
              Set.of("target", "other"),
              names(type.orgUnits.apply(manager.get(type.type, notLoaded.getUid()))));
          assertEquals(
              Set.of(loaded.getUid(), notLoaded.getUid()),
              uids(type.owners.apply(manager.get(OrganisationUnit.class, target.getUid()))));
        });

    entityManager.clear();
    assertEquals(
        Map.of(
            loaded.getUid(), Set.of("target", "other"),
            notLoaded.getUid(), Set.of("target", "other")),
        membersByOwner(type));
  }

  @ParameterizedTest
  @EnumSource(Owner.class)
  @DisplayName("A merge into a target that is saved but not yet flushed keeps the memberships")
  void testMergeIntoUnflushedTarget(Owner type) {
    IdentifiableObject owner = saveOwner(type, 'A', sourceA, sourceB, other);
    entityManager.clear();

    transactionTemplate.executeWithoutResult(
        status -> {
          OrgUnitMergeRequest.Builder request =
              new OrgUnitMergeRequest.Builder()
                  .addSource(manager.get(OrganisationUnit.class, sourceA.getUid()))
                  .addSource(manager.get(OrganisationUnit.class, sourceB.getUid()));
          // Last, as the queries for the sources would flush it
          OrganisationUnit newTarget = createOrganisationUnit("newTarget");
          manager.save(newTarget);
          merge(request.withTarget(newTarget).build());
        });

    entityManager.clear();
    assertEquals(Map.of(owner.getUid(), Set.of("newTarget", "other")), membersByOwner(type));
  }

  @ParameterizedTest(name = "{0}, deleteSources={1}")
  @MethodSource("ownersAndDeleteSources")
  @DisplayName("A merge that is rolled back leaves the memberships and the caches as they were")
  void testRollback(Owner type, boolean deleteSources) {
    IdentifiableObject owner = saveOwner(type, 'A', sourceA, sourceB, other);
    entityManager.clear();

    transactionTemplate.executeWithoutResult(
        status -> {
          merge(query(target, deleteSources, sourceA, sourceB));
          entityManager.flush();
          entityManager.clear();
          // Reads the uncommitted members, which must not stay in the second level cache
          assertEquals(Map.of(owner.getUid(), Set.of("target", "other")), membersByOwner(type));
          status.setRollbackOnly();
        });

    entityManager.clear();
    assertEquals(
        Map.of(owner.getUid(), Set.of("sourceA", "sourceB", "other")), membersByOwner(type));
    assertEquals(Set.of(), ownersOf(type, target));
    assertEquals(Set.of(owner.getUid()), ownersOf(type, sourceA));
  }

  /** The owner sets in read-write cache regions, which isolate concurrent transactions. */
  @ParameterizedTest
  @EnumSource(
      value = Owner.class,
      names = {"DATA_SET", "PROGRAM"})
  @DisplayName("Other sessions cache neither uncommitted nor outdated members")
  void testConcurrentSessions(Owner type) {
    IdentifiableObject owner = saveOwner(type, 'A', sourceA, sourceB, other);
    Set<String> before = Set.of("sourceA", "sourceB", "other");
    Set<String> after = Set.of("target", "other");
    entityManager.clear();
    sessionFactory.getCache().evictAllRegions();

    try (Session snapshot = sessionFactory.openSession()) {
      // Sees the database as it was before the merge, also after the merge has committed
      snapshot.doWork(c -> c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ));
      snapshot.beginTransaction();
      snapshot.createNativeQuery("select 1 from organisationunit").list();

      transactionTemplate.executeWithoutResult(
          status -> {
            merge(query(target, false, sourceA, sourceB));
            entityManager.flush();
            entityManager.clear();
            assertEquals(Map.of(owner.getUid(), after), membersByOwner(type));
            assertEquals(before, membersInNewSession(type, owner), "sees uncommitted members");
          });

      assertEquals(before, members(snapshot, type, owner));
      snapshot.getTransaction().commit();
    }

    assertEquals(after, membersInNewSession(type, owner), "sees outdated members");
  }

  private Set<String> membersInNewSession(Owner type, IdentifiableObject owner) {
    try (Session session = sessionFactory.openSession()) {
      return members(session, type, owner);
    }
  }

  private static Set<String> members(Session session, Owner type, IdentifiableObject owner) {
    return names(type.orgUnits.apply(session.get(type.type, owner.getId())));
  }

  @Test
  @DisplayName("A merge of a source with more owners than fit in one statement changes all of them")
  void testMergeWithManyOwners() throws ConflictException {
    int owners = 10_001;
    jdbcTemplate.update(
        """
        insert into orgunitgroup (orgunitgroupid, uid, name, shortname, created, lastupdated)
        select -i, 'g' || lpad(i::text, 10, '0'), 'group' || i, 'group' || i, now(), now()
        from generate_series(1, ?) i""",
        owners);
    jdbcTemplate.update(
        """
        insert into orgunitgroupmembers (orgunitgroupid, organisationunitid)
        select orgunitgroupid, ? from orgunitgroup where orgunitgroupid < 0""",
        sourceA.getId());
    entityManager.clear();
    sessionFactory.getCache().evictAllRegions();

    service.merge(query(target, false, sourceA, sourceB));

    assertEquals(
        List.of(Map.of("organisationunitid", target.getId(), "count", (long) owners)),
        jdbcTemplate.queryForList(
            "select organisationunitid, count(*) from orgunitgroupmembers group by 1"));
  }

  @ParameterizedTest(name = "{0}, deleteSources={1}")
  @MethodSource("ownersAndDeleteSources")
  @DisplayName(
      "A merge tells the other cluster nodes after the commit to evict both sides of each change")
  void testMergePublishesCacheInvalidationMessages(Owner type, boolean deleteSources)
      throws ConflictException {
    IdentifiableObject sizeUnchanged = saveOwner(type, 'A', sourceA, other);
    IdentifiableObject sizeChanged = saveOwner(type, 'B', sourceA, sourceB, other);
    saveOwner(type, 'C', target, other);
    entityManager.clear();
    messagePublisher.messages.clear();
    // What another node reads from the database when it gets the last message for a collection
    Map<String, Set<String>> visibleMembers = new HashMap<>();
    messagePublisher.onPublish =
        message -> visibleMembers.put(message, membersInNewSession(type, sizeUnchanged));

    try {
      service.merge(query(target, deleteSources, sourceA, sourceB));
    } finally {
      messagePublisher.onPublish = message -> {};
    }

    visibleMembers.keySet().removeIf(message -> !message.startsWith("thisServer:collection:"));
    String ownerPrefix = "thisServer:collection:" + type.type.getName() + ":" + type.role() + ":";
    String orgUnit = OrganisationUnit.class.getName();
    String inversePrefix =
        "thisServer:collection:" + orgUnit + ":" + orgUnit + "." + type.inverseProperty + ":";
    assertEquals(
        Stream.of(
                ownerPrefix + sizeUnchanged.getId(),
                ownerPrefix + sizeChanged.getId(),
                inversePrefix + sourceA.getId(),
                inversePrefix + sourceB.getId(),
                inversePrefix + target.getId())
            .collect(toMap(message -> message, message -> Set.of("target", "other"))),
        visibleMembers);
  }

  @ParameterizedTest(name = "{0}, deleteSources={1}")
  @MethodSource("ownersAndDeleteSources")
  @DisplayName("A merge that is rolled back publishes no messages for the members of the owners")
  void testRollbackPublishesNoOwnerMessages(Owner type, boolean deleteSources) {
    saveOwner(type, 'A', sourceA, sourceB, other);
    entityManager.clear();
    messagePublisher.messages.clear();

    transactionTemplate.executeWithoutResult(
        status -> {
          merge(query(target, deleteSources, sourceA, sourceB));
          entityManager.flush();
          status.setRollbackOnly();
        });

    assertEquals(Set.of(), collectionMessages(type.type.getName() + ":" + type.role()));
  }

  /** The IDs of the owners in the messages published for a collection. */
  private Set<Long> collectionMessages(String role) {
    String prefix = "thisServer:collection:" + role + ":";
    return messagePublisher.messages.stream()
        .filter(message -> message.startsWith(prefix))
        .map(message -> Long.valueOf(message.substring(prefix.length())))
        .collect(toSet());
  }

  private OrganisationUnit saveOrgUnit(String name) {
    OrganisationUnit unit = createOrganisationUnit(name);
    manager.save(unit);
    return unit;
  }

  private IdentifiableObject saveOwner(Owner type, char name, OrganisationUnit... orgUnits) {
    IdentifiableObject owner = type.factory.apply(name);
    if (owner instanceof DataSet dataSet) {
      dataSet.setPeriodType(periodService.getPeriodTypeByClass(MonthlyPeriodType.class));
    }
    for (OrganisationUnit unit : orgUnits) {
      type.add.accept(owner, unit);
    }
    manager.save(owner);
    return owner;
  }

  private static OrgUnitMergeQuery query(
      OrganisationUnit target, boolean deleteSources, OrganisationUnit... sources) {
    OrgUnitMergeQuery query = new OrgUnitMergeQuery();
    query.setSources(Stream.of(sources).map(OrganisationUnit::getUid).toList());
    query.setTarget(target.getUid());
    query.setDeleteSources(deleteSources);
    return query;
  }

  private void merge(OrgUnitMergeQuery query) {
    try {
      service.merge(query);
    } catch (ConflictException ex) {
      throw new AssertionError(ex);
    }
  }

  private void merge(OrgUnitMergeRequest request) {
    try {
      service.merge(request);
    } catch (ConflictException ex) {
      throw new AssertionError(ex);
    }
  }

  /** The names of the org units of each owner, by owner UID. */
  private Map<String, Set<String>> membersByOwner(Owner type) {
    return inTransaction(
        () ->
            owners(type).stream()
                .collect(
                    toMap(IdentifiableObject::getUid, owner -> names(type.orgUnits.apply(owner)))));
  }

  private Map<String, Long> lastUpdatedByOwner(Owner type) {
    return inTransaction(
        () ->
            owners(type).stream()
                .collect(
                    toMap(IdentifiableObject::getUid, owner -> owner.getLastUpdated().getTime())));
  }

  /** The owners created by the test, without the default category option. */
  private List<? extends IdentifiableObject> owners(Owner type) {
    return manager.getAll(type.type).stream().filter(o -> !"default".equals(o.getName())).toList();
  }

  /** The UIDs of the owners of an org unit, read from the inverse side of the association. */
  private Set<String> ownersOf(Owner type, OrganisationUnit unit) {
    return inTransaction(
        () -> {
          OrganisationUnit persisted = manager.get(OrganisationUnit.class, unit.getUid());
          assertNotNull(persisted);
          return uids(type.owners.apply(persisted));
        });
  }

  /**
   * The UIDs of the owners with exactly two org units, read with a cacheable query that depends on
   * the join table but not on the org unit table.
   */
  private Set<String> ownersWithTwoMembersByQuery(Owner type) {
    return inTransaction(
        () ->
            entityManager
                .unwrap(Session.class)
                .createQuery(
                    "select o.uid from %s o where size(o.%s) = 2"
                        .formatted(type.type.getSimpleName(), type.property),
                    String.class)
                .setCacheable(true)
                .list()
                .stream()
                .collect(toSet()));
  }

  private <R> R inTransaction(Supplier<R> read) {
    return transactionTemplate.execute(status -> read.get());
  }

  private static Set<String> names(Set<OrganisationUnit> units) {
    return units.stream().map(IdentifiableObject::getName).collect(toSet());
  }

  private static Set<String> uids(Set<? extends IdentifiableObject> objects) {
    return objects.stream().map(IdentifiableObject::getUid).collect(toSet());
  }
}
