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
package org.hisp.dhis.query.planner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.hisp.dhis.dataelement.DataElement;
import org.hisp.dhis.dataelement.DataElementGroup;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.query.Filter;
import org.hisp.dhis.query.Filters;
import org.hisp.dhis.query.InMemoryQueryEngine;
import org.hisp.dhis.query.Junction;
import org.hisp.dhis.query.Order;
import org.hisp.dhis.query.Query;
import org.hisp.dhis.query.operators.MatchMode;
import org.hisp.dhis.schema.Property;
import org.hisp.dhis.schema.Schema;
import org.hisp.dhis.schema.SchemaService;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.user.UserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * Unit tests for {@link DefaultQueryPlanner}.
 *
 * @author Viet Nguyen
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class DefaultQueryPlannerTest {

  @Mock private SchemaService schemaService;

  private DefaultQueryPlanner queryPlanner;

  @BeforeEach
  void setUp() {
    queryPlanner = new DefaultQueryPlanner(schemaService, new RootCollectionFilters(schemaService));
  }

  @ParameterizedTest
  @EnumSource(Junction.Type.class)
  void testDisplayNameFilterResultsInDatabaseQuery(Junction.Type junction) {
    // Given: A query with a filter on displayName (a translatable property)
    Query<DataElement> query = Query.of(DataElement.class, junction);
    query.add(Filters.like("displayName", "Health", MatchMode.ANYWHERE));
    query.setMaxResults(2);

    // displayName is computed; its persisted name and translations support this SQL predicate.
    Schema schema = mockSchema();
    Property displayNameProperty = mockTranslatableProperty("displayName", "NAME");
    when(schema.getProperty("displayName")).thenReturn(displayNameProperty);
    when(schema.hasPersistedProperty("name")).thenReturn(true);
    when(schema.hasPersistedProperty("id")).thenReturn(true);

    PropertyPath displayNamePath = new PropertyPath(displayNameProperty, false);
    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);
    when(schemaService.getPropertyPath(DataElement.class, "displayName"))
        .thenReturn(displayNamePath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    // Then: The filter should be in the database query, not the memory query
    assertEquals(1, plan.dbQuery().getFilters().size(), "displayName filter should be in DB query");
    assertEquals(
        0,
        plan.memoryQuery().getFilters().size(),
        "displayName filter should NOT be in memory query");
    assertTrue(plan.memoryQuery().isEmpty(), "Memory query should be empty");
    assertEquals(2, plan.dbQuery().getMaxResults());
  }

  @Test
  void testDisplayDescriptionFilterRemainsInMemory() {
    // Given: A query with a filter on displayDescription (a translatable property)
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.like("displayDescription", "program", MatchMode.ANYWHERE));

    // No SQL filtering semantics are declared for displayDescription.
    Schema schema = mockSchema();
    Property displayDescriptionProperty =
        mockTranslatableProperty("displayDescription", "DESCRIPTION");
    when(schema.getProperty("displayDescription")).thenReturn(displayDescriptionProperty);
    when(schema.hasPersistedProperty("name")).thenReturn(true);
    when(schema.hasPersistedProperty("id")).thenReturn(true);

    PropertyPath displayDescriptionPath = new PropertyPath(displayDescriptionProperty, false);
    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);
    when(schemaService.getPropertyPath(DataElement.class, "displayDescription"))
        .thenReturn(displayDescriptionPath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    assertTrue(plan.dbQuery().getFilters().isEmpty());
    assertEquals(1, plan.memoryQuery().getFilters().size());
    assertTrue(plan.dbQuery().isSkipPaging());
  }

  @Test
  void testDisplayShortNameFilterRemainsInMemory() {
    // Given: A query with a filter on displayShortName (a translatable property)
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.like("displayShortName", "ANC", MatchMode.ANYWHERE));

    // No SQL filtering semantics are declared for displayShortName.
    Schema schema = mockSchema();
    Property displayShortNameProperty = mockTranslatableProperty("displayShortName", "SHORT_NAME");
    when(schema.getProperty("displayShortName")).thenReturn(displayShortNameProperty);
    when(schema.hasPersistedProperty("name")).thenReturn(true);
    when(schema.hasPersistedProperty("id")).thenReturn(true);

    PropertyPath displayShortNamePath = new PropertyPath(displayShortNameProperty, false);
    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);
    when(schemaService.getPropertyPath(DataElement.class, "displayShortName"))
        .thenReturn(displayShortNamePath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    assertTrue(plan.dbQuery().getFilters().isEmpty());
    assertEquals(1, plan.memoryQuery().getFilters().size());
    assertTrue(plan.dbQuery().isSkipPaging());
  }

  @Test
  void testDisplayNameOrderingResultsInDatabaseOrdering() {
    // Given: A query with ordering on displayName
    Query<DataElement> query = Query.of(DataElement.class);
    query.addOrder(Order.asc("displayName"));

    // Mock schema
    Schema schema = mockSchema();
    Property displayNameProperty = mockTranslatableProperty("displayName", "NAME");
    when(schema.getProperty("displayName")).thenReturn(displayNameProperty);
    when(schema.hasPersistedProperty("name")).thenReturn(true);
    when(schema.hasPersistedProperty("id")).thenReturn(true);

    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    // Then: Ordering should be in the database query
    assertEquals(
        1, plan.dbQuery().getOrders().size(), "displayName ordering should be in DB query");
    assertEquals(
        0,
        plan.memoryQuery().getOrders().size(),
        "displayName ordering should NOT be in memory query");
  }

  @Test
  void testMixedPersistedAndNonPersistedFilters() {
    // A supported displayName filter can run in SQL, but the other filter still disables paging.
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.like("displayName", "Health", MatchMode.ANYWHERE));
    query.add(Filters.eq("customProperty", "value")); // Non-persisted property

    // Mock schema
    Schema schema = mockSchema();
    Property displayNameProperty = mockTranslatableProperty("displayName", "NAME");
    Property customProperty = mockNonPersistedProperty("customProperty");

    when(schema.getProperty("displayName")).thenReturn(displayNameProperty);
    when(schema.getProperty("customProperty")).thenReturn(customProperty);
    when(schema.hasPersistedProperty("name")).thenReturn(true);
    when(schema.hasPersistedProperty("id")).thenReturn(true);

    PropertyPath displayNamePath = new PropertyPath(displayNameProperty, false);
    PropertyPath customPropertyPath = new PropertyPath(customProperty, false);

    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);
    when(schemaService.getPropertyPath(DataElement.class, "displayName"))
        .thenReturn(displayNamePath);
    when(schemaService.getPropertyPath(DataElement.class, "customProperty"))
        .thenReturn(customPropertyPath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    // Then: displayName filter in DB query, customProperty filter in memory query
    assertEquals(1, plan.dbQuery().getFilters().size(), "DB query should have 1 filter");
    assertEquals(1, plan.memoryQuery().getFilters().size(), "Memory query should have 1 filter");
    assertFalse(plan.memoryQuery().isEmpty(), "Memory query should NOT be empty");
    assertTrue(plan.dbQuery().isSkipPaging());
  }

  @Test
  void testNonPersistedPropertyFilterResultsInMemoryQuery() {
    // Given: A query with a non-persisted property
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.eq("nonPersistedProperty", "value"));

    // Mock schema
    Schema schema = mockSchema();
    Property nonPersistedProperty = mockNonPersistedProperty("nonPersistedProperty");
    when(schema.getProperty("nonPersistedProperty")).thenReturn(nonPersistedProperty);
    when(schema.hasPersistedProperty("name")).thenReturn(true);
    when(schema.hasPersistedProperty("id")).thenReturn(true);

    PropertyPath nonPersistedPath = new PropertyPath(nonPersistedProperty, false);
    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);
    when(schemaService.getPropertyPath(DataElement.class, "nonPersistedProperty"))
        .thenReturn(nonPersistedPath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    // Then: Filter should be in memory query, not DB query
    assertEquals(0, plan.dbQuery().getFilters().size(), "DB query should have no filters");
    assertEquals(1, plan.memoryQuery().getFilters().size(), "Memory query should have 1 filter");
    assertFalse(plan.memoryQuery().isEmpty(), "Memory query should NOT be empty");
  }

  @Test
  void testUnsupportedDisplayNameOperatorsRemainInMemory() {
    Schema schema = mockSchema();
    Property displayName = mockTranslatableProperty("displayName", "NAME");
    when(schema.getProperty("displayName")).thenReturn(displayName);
    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);
    when(schemaService.getPropertyPath(DataElement.class, "displayName"))
        .thenReturn(new PropertyPath(displayName, false));
    Query<DataElement> query =
        Query.of(DataElement.class)
            .add(Filters.eq("displayName", "Health"))
            .add(Filters.token("displayName", "Health", MatchMode.START))
            .add(Filters.notLike("displayName", "Health", MatchMode.ANYWHERE));
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);
    assertTrue(plan.dbQuery().getFilters().isEmpty());
    assertEquals(query.getFilters(), plan.memoryQuery().getFilters());
    assertTrue(plan.dbQuery().isSkipPaging());
  }

  @Test
  void testNestedDisplayNameRemainsInMemory() {
    Schema schema = mockSchema();
    Property displayName = mockTranslatableProperty("displayName", "NAME");
    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);
    when(schemaService.getPropertyPath(DataElement.class, "parent.displayName"))
        .thenReturn(new PropertyPath(displayName, false, new String[] {"parent"}));
    Query<DataElement> query =
        Query.of(DataElement.class)
            .add(Filters.ilike("parent.displayName", "Health", MatchMode.ANYWHERE));
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);
    assertTrue(plan.dbQuery().getFilters().isEmpty());
    assertEquals(query.getFilters(), plan.memoryQuery().getFilters());
    assertTrue(plan.dbQuery().isSkipPaging());
  }

  @Test
  void testMixedOrRetainsAllFiltersInMemory() {
    Schema schema = mockSchema();
    Property displayName = mockTranslatableProperty("displayName", "NAME");
    Property displayShortName = mockTranslatableProperty("displayShortName", "SHORT_NAME");
    when(schema.getProperty("displayName")).thenReturn(displayName);
    when(schema.getProperty("displayShortName")).thenReturn(displayShortName);
    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);
    when(schemaService.getPropertyPath(DataElement.class, "displayName"))
        .thenReturn(new PropertyPath(displayName, false));
    when(schemaService.getPropertyPath(DataElement.class, "displayShortName"))
        .thenReturn(new PropertyPath(displayShortName, false));
    Query<DataElement> query =
        Query.of(DataElement.class, Junction.Type.OR)
            .add(Filters.ilike("displayName", "Health", MatchMode.ANYWHERE))
            .add(Filters.eq("displayShortName", "ANC"))
            .setMaxResults(2);
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);
    assertTrue(plan.dbQuery().getFilters().isEmpty());
    assertEquals(query.getFilters(), plan.memoryQuery().getFilters());
    assertTrue(plan.dbQuery().isSkipPaging());
  }

  static Stream<Arguments> filtersCombinedWithDisplayName() {
    return Stream.of(
        arguments(Filters.like("displayName", "A_B", MatchMode.ANYWHERE), true),
        arguments(Filters.eq("id", "A_B"), true),
        arguments(Filters.in("id", List.of("A_B")), true),
        arguments(Filters.eq("code", "A_B"), true),
        arguments(Filters.in("code", List.of("A_B")), true),
        arguments(Filters.ne("code", "AB"), false),
        arguments(Filters.notIn("code", List.of("AB")), false),
        arguments(Filters.like("code", "A_B", MatchMode.ANYWHERE), false),
        arguments(Filters.ilike("code", "AB", MatchMode.ANYWHERE), false),
        arguments(Filters.notLike("code", "AB", MatchMode.ANYWHERE), false),
        arguments(Filters.isNull("code"), false),
        arguments(Filters.eq("value", 3.14), false),
        arguments(Filters.eq("translations", 0), false),
        arguments(Filters.query("AB"), false));
  }

  /**
   * An OR with displayName runs in SQL only when the other filters match the same objects in SQL
   * and in memory.
   */
  @ParameterizedTest
  @MethodSource("filtersCombinedWithDisplayName")
  void testDisplayNameOrOtherFilter(Filter other, boolean inDatabase) {
    Property displayName = mockTranslatableProperty("displayName", "NAME");
    Schema schema = mockSchema();
    when(schema.getProperty("displayName")).thenReturn(displayName);
    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);
    for (String path : List.of("id", "code", "value")) {
      when(schemaService.getPropertyPath(DataElement.class, path))
          .thenReturn(new PropertyPath(mockSimplePersistedProperty(path), true));
    }
    when(schemaService.getPropertyPath(DataElement.class, "translations"))
        .thenReturn(new PropertyPath(mockCollectionProperty("translations"), true));

    Query<DataElement> query =
        Query.of(DataElement.class, Junction.Type.OR)
            .add(Filters.ilike("displayName", "Health", MatchMode.ANYWHERE))
            .add(other);
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    Query<DataElement> used = inDatabase ? plan.dbQuery() : plan.memoryQuery();
    Query<DataElement> unused = inDatabase ? plan.memoryQuery() : plan.dbQuery();
    assertEquals(query.getFilters(), used.getFilters());
    assertTrue(unused.getFilters().isEmpty());
    assertEquals(!inDatabase, plan.dbQuery().isSkipPaging());
  }

  static Stream<Arguments> ordersOfPagedDisplayNameSearch() {
    return Stream.of(
        arguments(List.of(), List.of(Order.asc("id"))),
        arguments(List.of(Order.asc("name")), List.of(Order.asc("name"), Order.asc("id"))),
        arguments(List.of(Order.iasc("id")), List.of(Order.iasc("id"), Order.asc("id"))),
        arguments(List.of(Order.desc("id")), List.of(Order.desc("id"))));
  }

  /** Pages of a displayName search need a unique order, as each page is a separate SQL query. */
  @ParameterizedTest
  @MethodSource("ordersOfPagedDisplayNameSearch")
  void testPagedDisplayNameSearchHasUniqueOrder(List<Order> orders, List<Order> expected) {
    Property displayName = mockTranslatableProperty("displayName", "NAME");
    Schema schema = mockSchema();
    when(schema.getProperty("displayName")).thenReturn(displayName);
    when(schema.getProperty("id")).thenReturn(mockSimplePersistedProperty("id"));
    when(schema.hasPersistedProperty("id")).thenReturn(true);
    when(schemaService.getSchema(DataElement.class)).thenReturn(schema);

    Query<DataElement> query =
        Query.of(DataElement.class)
            .add(Filters.ilike("displayName", "Health", MatchMode.ANYWHERE))
            .addOrders(orders)
            .setMaxResults(5);

    assertEquals(expected, queryPlanner.planQuery(query).dbQuery().getOrders());
  }

  /**
   * The database applies the filter and the memory stage only sorts. Sorting must keep every object
   * that the database returned, under either junction.
   */
  @ParameterizedTest
  @EnumSource(Junction.Type.class)
  void testMemoryOrderingKeepsObjectsFilteredInDatabase(Junction.Type junction) throws Exception {
    Property displayName = mockTranslatableProperty("displayName", "NAME");
    Property leaf = mockNonPersistedProperty("leaf");
    leaf.setGetterMethod(OrganisationUnit.class.getMethod("isLeaf"));
    Schema schema = mockSchema();
    when(schema.getProperty("displayName")).thenReturn(displayName);
    when(schema.getProperty("leaf")).thenReturn(leaf);
    when(schemaService.getSchema(OrganisationUnit.class)).thenReturn(schema);
    when(schemaService.getPropertyPath(OrganisationUnit.class, "displayName"))
        .thenReturn(new PropertyPath(displayName, false));

    Query<OrganisationUnit> query =
        Query.of(OrganisationUnit.class, junction)
            .add(Filters.ilike("displayName", "Clinic", MatchMode.ANYWHERE))
            .addOrder(Order.desc("leaf"))
            .setCurrentUserDetails(mock(UserDetails.class));
    QueryPlan<OrganisationUnit> plan = queryPlanner.planQuery(query);

    assertEquals(query.getFilters(), plan.dbQuery().getFilters());
    assertTrue(plan.dbQuery().getOrders().isEmpty());
    assertTrue(plan.dbQuery().isSkipPaging());
    assertTrue(plan.memoryQuery().getFilters().isEmpty());
    assertEquals(query.getOrders(), plan.memoryQuery().getOrders());

    OrganisationUnit parent = new OrganisationUnit("Clinic parent");
    OrganisationUnit child = new OrganisationUnit("Clinic child");
    parent.setChildren(Set.of(child));
    InMemoryQueryEngine memoryEngine =
        new InMemoryQueryEngine(schemaService, mock(AclService.class));
    Query<OrganisationUnit> memoryQuery = plan.memoryQuery().setObjects(List.of(parent, child));

    assertEquals(List.of(child, parent), memoryEngine.query(memoryQuery));
    assertEquals(2, memoryEngine.count(memoryQuery));
  }

  // -------------------------------------------------------------------------
  // Tests for multiple nested/aliased path filters
  // These tests verify that multiple filters on many-to-one relationships
  // are correctly planned for database vs in-memory execution.
  // -------------------------------------------------------------------------

  /**
   * Tests that multiple filters on the SAME many-to-one path (e.g., parent.id AND parent.name) go
   * to the database query.
   */
  @Test
  void testMultipleFiltersOnSameManyToOnePathGoToDb() {
    // Given: Two filters on the same nested path (parent.id and parent.name)
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.eq("parent.id", "abc123"));
    query.add(Filters.like("parent.name", "Alpha", MatchMode.ANYWHERE));

    // Mock schema for DataElement with parent relationship
    Schema dataElementSchema = mockSchema();
    when(dataElementSchema.hasPersistedProperty("name")).thenReturn(true);
    when(dataElementSchema.hasPersistedProperty("id")).thenReturn(true);

    Property parentProperty = mockManyToOneRelationshipProperty("parent", DataElement.class);
    when(dataElementSchema.getProperty("parent")).thenReturn(parentProperty);

    // Mock parent schema
    Schema parentSchema = mock(Schema.class);
    Property idProperty = mockSimplePersistedProperty("id");
    Property nameProperty = mockSimplePersistedProperty("name");
    when(parentSchema.getProperty("id")).thenReturn(idProperty);
    when(parentSchema.getProperty("name")).thenReturn(nameProperty);

    when(schemaService.getSchema(DataElement.class)).thenReturn(dataElementSchema);

    // PropertyPath for "parent.id"
    PropertyPath parentIdPath = new PropertyPath(idProperty, true, new String[] {"parent"});
    when(schemaService.getPropertyPath(DataElement.class, "parent.id")).thenReturn(parentIdPath);

    // PropertyPath for "parent.name"
    PropertyPath parentNamePath = new PropertyPath(nameProperty, true, new String[] {"parent"});
    when(schemaService.getPropertyPath(DataElement.class, "parent.name"))
        .thenReturn(parentNamePath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    // Then: Both filters should be in the database query
    assertEquals(
        2, plan.dbQuery().getFilters().size(), "Both parent.id and parent.name should be in DB");
    assertTrue(plan.memoryQuery().isEmpty(), "Memory query should be empty");
  }

  /**
   * Tests that multiple filters on DIFFERENT many-to-one paths (e.g., parent.id AND createdBy.id)
   * fall back to in-memory filtering to avoid potential JPA join issues.
   *
   * <p>This is a conservative approach: when there are multiple distinct root aliases (like
   * "parent" and "createdBy"), all aliased filters are moved to in-memory to avoid potential issues
   * with multiple implicit JPA joins.
   */
  @Test
  void testMultipleFiltersOnDifferentManyToOnePathsFallBackToInMemory() {
    // Given: Two filters on different nested paths (different root aliases)
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.eq("parent.id", "abc123"));
    query.add(Filters.eq("createdBy.id", "xyz789"));

    // Mock schema for DataElement
    Schema dataElementSchema = mockSchema();
    when(dataElementSchema.hasPersistedProperty("name")).thenReturn(true);
    when(dataElementSchema.hasPersistedProperty("id")).thenReturn(true);

    Property parentProperty = mockManyToOneRelationshipProperty("parent", DataElement.class);
    Property createdByProperty = mockManyToOneRelationshipProperty("createdBy", Object.class);
    when(dataElementSchema.getProperty("parent")).thenReturn(parentProperty);
    when(dataElementSchema.getProperty("createdBy")).thenReturn(createdByProperty);

    // Mock id property
    Property idProperty = mockSimplePersistedProperty("id");

    when(schemaService.getSchema(DataElement.class)).thenReturn(dataElementSchema);

    // PropertyPath for "parent.id"
    PropertyPath parentIdPath = new PropertyPath(idProperty, true, new String[] {"parent"});
    when(schemaService.getPropertyPath(DataElement.class, "parent.id")).thenReturn(parentIdPath);

    // PropertyPath for "createdBy.id"
    PropertyPath createdByIdPath = new PropertyPath(idProperty, true, new String[] {"createdBy"});
    when(schemaService.getPropertyPath(DataElement.class, "createdBy.id"))
        .thenReturn(createdByIdPath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    // Then: Both filters should be in the in-memory query (conservative approach)
    assertEquals(
        0,
        plan.dbQuery().getFilters().size(),
        "Aliased filters with different roots should NOT be in DB");
    assertEquals(
        2,
        plan.memoryQuery().getFilters().size(),
        "Both parent.id and createdBy.id should be in memory");
    assertFalse(plan.memoryQuery().isEmpty(), "Memory query should NOT be empty");
  }

  /**
   * Tests that deep nested path (parent.parent.id - grandparent) goes to database query when all
   * levels are many-to-one.
   */
  @Test
  void testDeepNestedManyToOnePathGoesToDb() {
    // Given: A filter on deep nested path (parent.parent.id)
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.eq("parent.parent.id", "grandparent123"));

    // Mock schema
    Schema dataElementSchema = mockSchema();
    when(dataElementSchema.hasPersistedProperty("name")).thenReturn(true);
    when(dataElementSchema.hasPersistedProperty("id")).thenReturn(true);

    Property parentProperty = mockManyToOneRelationshipProperty("parent", DataElement.class);
    when(dataElementSchema.getProperty("parent")).thenReturn(parentProperty);

    Property idProperty = mockSimplePersistedProperty("id");

    when(schemaService.getSchema(DataElement.class)).thenReturn(dataElementSchema);

    // PropertyPath for "parent.parent.id"
    PropertyPath deepPath = new PropertyPath(idProperty, true, new String[] {"parent", "parent"});
    when(schemaService.getPropertyPath(DataElement.class, "parent.parent.id")).thenReturn(deepPath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    // Then: Filter should be in the database query
    assertEquals(1, plan.dbQuery().getFilters().size(), "Deep nested path should be in DB");
    assertTrue(plan.memoryQuery().isEmpty(), "Memory query should be empty");
  }

  /** Tests that collection id paths (e.g., dataElementGroups.id) are planned for DB filtering. */
  @Test
  void testCollectionIdPathPlannedToDb() {
    // Given: A filter on collection path
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.eq("dataElementGroups.id", "group123"));

    // Mock schema
    Schema dataElementSchema = mockSchema();
    when(dataElementSchema.hasPersistedProperty("name")).thenReturn(true);
    when(dataElementSchema.hasPersistedProperty("id")).thenReturn(true);

    Property collectionProperty = mockCollectionProperty("dataElementGroups");
    when(dataElementSchema.getProperty("dataElementGroups")).thenReturn(collectionProperty);

    Property idProperty = mockSimplePersistedProperty("id");

    when(schemaService.getSchema(DataElement.class)).thenReturn(dataElementSchema);

    // PropertyPath for collection path - marked as collection
    PropertyPath collectionPath =
        new PropertyPath(idProperty, true, new String[] {"dataElementGroups"});
    when(schemaService.getPropertyPath(DataElement.class, "dataElementGroups.id"))
        .thenReturn(collectionPath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    // Then: Planner keeps this filter in DB query; DB engine handles SQL predicate composition
    assertEquals(1, plan.dbQuery().getFilters().size(), "Collection id path should be in DB");
    assertEquals(
        0, plan.dbQuery().getPredicateSuppliers().size(), "Planner should not add JPA predicates");
    assertTrue(plan.memoryQuery().isEmpty(), "Memory query should be empty");
  }

  /** Tests that non-id simple collection paths are planned for DB filtering. */
  @Test
  void testCollectionNonIdPathPlannedToDb() {
    QueryPlan<DataElement> plan =
        planCollectionFilter(Filters.eq("dataElementGroups.name", "Group A"), String.class);

    assertEquals(1, plan.dbQuery().getFilters().size(), "Collection non-id path should be in DB");
    assertTrue(plan.memoryQuery().isEmpty(), "Memory query should be empty");
  }

  /** Tests that like on a text property of a collection path is planned for DB filtering. */
  @Test
  void testCollectionPathLikePlannedToDb() {
    QueryPlan<DataElement> plan =
        planCollectionFilter(
            Filters.like("dataElementGroups.name", "abc", MatchMode.ANYWHERE), String.class);

    assertEquals(1, plan.dbQuery().getFilters().size(), "Collection like should be in DB");
    assertTrue(plan.memoryQuery().isEmpty(), "Memory query should be empty");
    assertFalse(plan.dbQuery().isSkipPaging(), "DB query should page");
  }

  /** Tests that like on a non-text collection property stays in memory. */
  @Test
  void testCollectionPathLikeOnNonTextPropertyFallsBackToInMemory() {
    QueryPlan<DataElement> plan =
        planCollectionFilter(
            Filters.like("dataElementGroups.name", "abc", MatchMode.ANYWHERE), Integer.class);

    assertEquals(0, plan.dbQuery().getFilters().size(), "Non-text like should not be in DB");
    assertEquals(1, plan.memoryQuery().getFilters().size(), "Non-text like should be in memory");
  }

  static Stream<Filter> negatedCollectionFilters() {
    return Stream.of(
        Filters.notIn("dataElementGroups.name", List.of("a")),
        Filters.ne("dataElementGroups.name", "a"),
        Filters.notLike("dataElementGroups.name", "a", MatchMode.ANYWHERE));
  }

  /** Tests that negated collection filters stay in memory (EXISTS would invert them). */
  @ParameterizedTest
  @MethodSource("negatedCollectionFilters")
  void testCollectionPathNegatedOperatorsFallBackToInMemory(Filter filter) {
    QueryPlan<DataElement> plan = planCollectionFilter(filter, String.class);

    assertEquals(0, plan.dbQuery().getFilters().size(), filter + " should not be in DB");
    assertEquals(1, plan.memoryQuery().getFilters().size(), filter + " should be in memory");
  }

  /**
   * Tests that a collection-valued terminal (like {@code userRoles.authorities}, a set of strings
   * the schema marks as simple) stays in memory, as EXISTS cannot match its elements.
   */
  @Test
  void testCollectionValuedTerminalFallsBackToInMemory() {
    QueryPlan<DataElement> plan =
        planCollectionFilter(
            Filters.in("dataElementGroups.name", List.of("a")), String.class, true);

    assertEquals(0, plan.dbQuery().getFilters().size(), "Collection terminal should not be in DB");
    assertEquals(
        1, plan.memoryQuery().getFilters().size(), "Collection terminal should be in memory");
  }

  /**
   * Tests that a collection EXISTS filter does not count as a root alias: it is a self-contained
   * subquery, so it must not push another aliased filter (here {@code parent.id}) to memory.
   */
  @Test
  void testCollectionFilterDoesNotPushOtherAliasedFilterToMemory() {
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.like("dataElementGroups.name", "abc", MatchMode.ANYWHERE));
    query.add(Filters.eq("parent.id", "abc123"));

    Schema dataElementSchema = mockSchema();
    when(dataElementSchema.hasPersistedProperty("name")).thenReturn(true);
    when(dataElementSchema.hasPersistedProperty("id")).thenReturn(true);
    when(dataElementSchema.getProperty("dataElementGroups"))
        .thenReturn(mockCollectionProperty("dataElementGroups"));
    when(dataElementSchema.getProperty("parent"))
        .thenReturn(mockManyToOneRelationshipProperty("parent", DataElement.class));
    when(schemaService.getSchema(DataElement.class)).thenReturn(dataElementSchema);

    Property nameProperty = mockSimplePersistedProperty("name");
    nameProperty.setKlass(String.class);
    when(schemaService.getPropertyPath(DataElement.class, "dataElementGroups.name"))
        .thenReturn(new PropertyPath(nameProperty, true, new String[] {"dataElementGroups"}));
    when(schemaService.getPropertyPath(DataElement.class, "parent.id"))
        .thenReturn(
            new PropertyPath(mockSimplePersistedProperty("id"), true, new String[] {"parent"}));

    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    assertEquals(2, plan.dbQuery().getFilters().size(), "Both filters should be in DB");
    assertTrue(plan.memoryQuery().isEmpty(), "Memory query should be empty");
  }

  /**
   * Tests that a path through two collections ({@code dataElementGroups.groupSets.id}) stays in
   * memory: only {@code collection.property} directly on the root is matched with EXISTS.
   */
  @Test
  void testCollectionThroughCollectionPathFallsBackToInMemory() {
    Schema groupSchema = mockSchema();
    when(groupSchema.getProperty("groupSets")).thenReturn(mockCollectionProperty("groupSets"));
    when(schemaService.getSchema(DataElementGroup.class)).thenReturn(groupSchema);

    QueryPlan<DataElement> plan =
        planMultiHopIdFilter(
            "dataElementGroups.groupSets.id",
            mockCollectionProperty("dataElementGroups"),
            "dataElementGroups",
            "groupSets");

    assertEquals(0, plan.dbQuery().getFilters().size(), "Multi-hop path should not be in DB");
    assertEquals(1, plan.memoryQuery().getFilters().size(), "Multi-hop path should be in memory");
  }

  /**
   * Tests that a collection reached through a reference ({@code parent.dataElementGroups.id}) stays
   * in memory: the collection must be directly on the root type.
   */
  @Test
  void testCollectionThroughReferencePathFallsBackToInMemory() {
    Schema parentSchema = mockSchema();
    when(parentSchema.getProperty("dataElementGroups"))
        .thenReturn(mockCollectionProperty("dataElementGroups"));
    when(schemaService.getSchema(DataElementGroup.class)).thenReturn(parentSchema);

    QueryPlan<DataElement> plan =
        planMultiHopIdFilter(
            "parent.dataElementGroups.id",
            mockManyToOneRelationshipProperty("parent", DataElementGroup.class),
            "parent",
            "dataElementGroups");

    assertEquals(0, plan.dbQuery().getFilters().size(), "Multi-hop path should not be in DB");
    assertEquals(1, plan.memoryQuery().getFilters().size(), "Multi-hop path should be in memory");
  }

  private QueryPlan<DataElement> planMultiHopIdFilter(
      String filterPath, Property firstHop, String... aliases) {
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.eq(filterPath, "abc123"));

    Schema dataElementSchema = mockSchema();
    when(dataElementSchema.getProperty(firstHop.getName())).thenReturn(firstHop);
    when(schemaService.getSchema(DataElement.class)).thenReturn(dataElementSchema);

    when(schemaService.getPropertyPath(DataElement.class, filterPath))
        .thenReturn(new PropertyPath(mockSimplePersistedProperty("id"), true, aliases));

    return queryPlanner.planQuery(query);
  }

  private QueryPlan<DataElement> planCollectionFilter(Filter filter, Class<?> terminalType) {
    return planCollectionFilter(filter, terminalType, false);
  }

  private QueryPlan<DataElement> planCollectionFilter(
      Filter filter, Class<?> terminalType, boolean terminalIsCollection) {
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(filter);

    Schema dataElementSchema = mockSchema();
    when(dataElementSchema.hasPersistedProperty("name")).thenReturn(true);
    when(dataElementSchema.hasPersistedProperty("id")).thenReturn(true);

    Property collectionProperty = mockCollectionProperty("dataElementGroups");
    when(dataElementSchema.getProperty("dataElementGroups")).thenReturn(collectionProperty);

    Property nameProperty = mockSimplePersistedProperty("name");
    nameProperty.setKlass(terminalType);
    nameProperty.setCollection(terminalIsCollection);

    when(schemaService.getSchema(DataElement.class)).thenReturn(dataElementSchema);

    PropertyPath collectionNamePath =
        new PropertyPath(nameProperty, true, new String[] {"dataElementGroups"});
    when(schemaService.getPropertyPath(DataElement.class, filter.getPath()))
        .thenReturn(collectionNamePath);

    return queryPlanner.planQuery(query);
  }

  /**
   * Tests mixing simple filter with single nested many-to-one filter (e.g., id:eq:X AND
   * parent.id:eq:Y), under either junction. Both should go to DB because there's only one distinct
   * root alias.
   */
  @ParameterizedTest
  @EnumSource(Junction.Type.class)
  void testMixingSimpleAndSingleNestedFilterGoToDb(Junction.Type junction) {
    // Given: A simple filter and a single nested filter (one root alias)
    Query<DataElement> query = Query.of(DataElement.class, junction);
    query.add(Filters.eq("id", "element123"));
    query.add(Filters.eq("parent.id", "parent123"));

    // Mock schema
    Schema dataElementSchema = mockSchema();
    when(dataElementSchema.hasPersistedProperty("name")).thenReturn(true);
    when(dataElementSchema.hasPersistedProperty("id")).thenReturn(true);

    Property idProperty = mockSimplePersistedProperty("id");
    when(dataElementSchema.getProperty("id")).thenReturn(idProperty);

    Property parentProperty = mockManyToOneRelationshipProperty("parent", DataElement.class);
    when(dataElementSchema.getProperty("parent")).thenReturn(parentProperty);

    when(schemaService.getSchema(DataElement.class)).thenReturn(dataElementSchema);

    // PropertyPath for "id" (no alias)
    PropertyPath simpleIdPath = new PropertyPath(idProperty, true);
    when(schemaService.getPropertyPath(DataElement.class, "id")).thenReturn(simpleIdPath);

    // PropertyPath for "parent.id"
    PropertyPath parentIdPath = new PropertyPath(idProperty, true, new String[] {"parent"});
    when(schemaService.getPropertyPath(DataElement.class, "parent.id")).thenReturn(parentIdPath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    // Then: Both filters should be in the database query
    // (simple filter has no alias, and there's only one distinct root alias "parent")
    assertEquals(2, plan.dbQuery().getFilters().size(), "Both id and parent.id should be in DB");
    assertTrue(plan.memoryQuery().isEmpty(), "Memory query should be empty");
  }

  /**
   * Tests mixing simple filter with multiple nested filters on different roots. Simple filter goes
   * to DB, but nested filters with different roots fall back to in-memory.
   */
  @Test
  void testMixingSimpleAndMultipleNestedFiltersWithDifferentRoots() {
    // Given: A simple filter and two nested filters with different root aliases
    Query<DataElement> query = Query.of(DataElement.class);
    query.add(Filters.eq("id", "element123"));
    query.add(Filters.eq("parent.id", "parent123"));
    query.add(Filters.eq("createdBy.id", "user123"));

    // Mock schema
    Schema dataElementSchema = mockSchema();
    when(dataElementSchema.hasPersistedProperty("name")).thenReturn(true);
    when(dataElementSchema.hasPersistedProperty("id")).thenReturn(true);

    Property idProperty = mockSimplePersistedProperty("id");
    when(dataElementSchema.getProperty("id")).thenReturn(idProperty);

    Property parentProperty = mockManyToOneRelationshipProperty("parent", DataElement.class);
    when(dataElementSchema.getProperty("parent")).thenReturn(parentProperty);

    Property createdByProperty = mockManyToOneRelationshipProperty("createdBy", Object.class);
    when(dataElementSchema.getProperty("createdBy")).thenReturn(createdByProperty);

    when(schemaService.getSchema(DataElement.class)).thenReturn(dataElementSchema);

    // PropertyPath for "id" (no alias)
    PropertyPath simpleIdPath = new PropertyPath(idProperty, true);
    when(schemaService.getPropertyPath(DataElement.class, "id")).thenReturn(simpleIdPath);

    // PropertyPath for "parent.id"
    PropertyPath parentIdPath = new PropertyPath(idProperty, true, new String[] {"parent"});
    when(schemaService.getPropertyPath(DataElement.class, "parent.id")).thenReturn(parentIdPath);

    // PropertyPath for "createdBy.id"
    PropertyPath createdByIdPath = new PropertyPath(idProperty, true, new String[] {"createdBy"});
    when(schemaService.getPropertyPath(DataElement.class, "createdBy.id"))
        .thenReturn(createdByIdPath);

    // When: Query plan is created
    QueryPlan<DataElement> plan = queryPlanner.planQuery(query);

    // Then: Simple filter goes to DB, but nested filters with different roots go to in-memory
    assertEquals(1, plan.dbQuery().getFilters().size(), "Only simple id filter should be in DB");
    assertEquals(
        2,
        plan.memoryQuery().getFilters().size(),
        "Nested filters with different roots should be in memory");
    assertFalse(plan.memoryQuery().isEmpty(), "Memory query should NOT be empty");
  }

  // Helper methods to create mock objects

  private Schema mockSchema() {
    Schema schema = mock(Schema.class);
    when(schema.hasPersistedProperty(any())).thenReturn(false);
    when(schema.getProperty("name")).thenReturn(mockTranslatableProperty("name", "NAME"));
    when(schema.hasPersistedProperty("translations")).thenReturn(true);
    return schema;
  }

  private Property mockTranslatableProperty(String name, String translationKey) {
    Property property = new Property();
    property.setName(name);
    property.setFieldName(name);
    property.setPersisted(!name.startsWith("display"));
    property.setSimple(true);
    property.setTranslatable(true);
    property.setTranslationKey(translationKey);
    return property;
  }

  private Property mockNonPersistedProperty(String name) {
    Property property = new Property();
    property.setName(name);
    property.setFieldName(name);
    property.setPersisted(false);
    property.setSimple(true);
    property.setTranslatable(false);
    return property;
  }

  private Property mockSimplePersistedProperty(String name) {
    Property property = new Property();
    property.setName(name);
    property.setFieldName(name);
    property.setPersisted(true);
    property.setSimple(true);
    property.setTranslatable(false);
    return property;
  }

  private Property mockManyToOneRelationshipProperty(String name, Class<?> klass) {
    Property property = new Property();
    property.setName(name);
    property.setFieldName(name);
    property.setPersisted(true);
    property.setSimple(false);
    property.setCollection(false);
    property.setKlass(klass);
    return property;
  }

  private Property mockCollectionProperty(String name) {
    Property property = new Property();
    property.setName(name);
    property.setFieldName(name);
    property.setPersisted(true);
    property.setSimple(false);
    property.setCollection(true);
    property.setItemKlass(DataElementGroup.class);
    return property;
  }
}
