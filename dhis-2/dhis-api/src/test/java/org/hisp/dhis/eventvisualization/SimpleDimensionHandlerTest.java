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
package org.hisp.dhis.eventvisualization;

import static java.util.Arrays.asList;
import static java.util.List.of;
import static org.hamcrest.CoreMatchers.containsString;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.sameInstance;
import static org.hisp.dhis.common.DimensionType.ORGANISATION_UNIT;
import static org.hisp.dhis.common.DimensionType.PERIOD;
import static org.hisp.dhis.eventvisualization.Attribute.COLUMN;
import static org.hisp.dhis.eventvisualization.Attribute.FILTER;
import static org.hisp.dhis.eventvisualization.Attribute.ROW;
import static org.hisp.dhis.eventvisualization.SimpleDimension.Type.EVENT_DATE;
import static org.hisp.dhis.eventvisualization.SimpleDimension.Type.INCIDENT_DATE;
import static org.hisp.dhis.eventvisualization.SimpleDimension.Type.OU;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import org.hisp.dhis.common.BaseDimensionalItemObject;
import org.hisp.dhis.common.BaseDimensionalObject;
import org.hisp.dhis.common.DimensionalItemObject;
import org.hisp.dhis.common.DimensionalObject;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for {@link SimpleDimensionHandler}.
 *
 * @author maikel arabori
 */
class SimpleDimensionHandlerTest {

  @Test
  void testGetDimensionalObject() {
    // Given
    final EventVisualization aEventVisualization = stubEventVisualization();
    final String eventDateDimension = EVENT_DATE.getDimension();
    final SimpleDimensionHandler handler = new SimpleDimensionHandler(aEventVisualization);

    // When
    final DimensionalObject dimensionalObject =
        handler.getDimensionalObject(eventDateDimension, COLUMN);

    // Then
    assertThat(dimensionalObject.getUid(), is(equalTo(eventDateDimension)));
    assertThat(dimensionalObject.getDimensionType(), is(equalTo(PERIOD)));
    assertThat(dimensionalObject.getItems(), hasSize(2));
  }

  @Test
  void testGetDimensionalObjectForOrgUnit() {
    // Given
    final EventVisualization aEventVisualization = stubEventVisualization();
    final String orgUnit = OU.getDimension();
    final SimpleDimensionHandler handler = new SimpleDimensionHandler(aEventVisualization);

    // When
    final DimensionalObject dimensionalObject = handler.getDimensionalObject(orgUnit, COLUMN);

    // Then
    assertThat(dimensionalObject.getUid(), is(equalTo(orgUnit)));
    assertNull(dimensionalObject.getCode());
    assertNull(dimensionalObject.getName());
    assertThat(dimensionalObject.getDimensionType(), is(equalTo(ORGANISATION_UNIT)));
  }

  @Test
  void testGetDimensionalObjectWhenDimensionIsNotValid() {
    // Given
    final EventVisualization aEventVisualization = stubEventVisualization();
    final String invalidDimension = "invalidDimension";
    final SimpleDimensionHandler handler = new SimpleDimensionHandler(aEventVisualization);

    // When throws
    final NoSuchElementException thrown =
        assertThrows(
            NoSuchElementException.class,
            () -> handler.getDimensionalObject(invalidDimension, COLUMN));

    // Then
    assertThat(thrown.getMessage(), containsString("Invalid dimension: " + invalidDimension));
  }

  @Test
  void testAssociateDimensions() {
    // Given
    final String eventDateDimension = EVENT_DATE.getDimension();
    final EventVisualization aEventVisualization = stubEventVisualization();
    aEventVisualization.getSimpleDimensions().clear();
    aEventVisualization.getColumns().addAll(of(new BaseDimensionalObject(eventDateDimension)));

    final SimpleDimensionHandler handler = new SimpleDimensionHandler(aEventVisualization);

    // When
    handler.associateDimensions();

    // Then
    assertThat(aEventVisualization.getSimpleDimensions(), hasSize(1));
    assertThat(aEventVisualization.getSimpleDimensions().get(0).getParent(), is(equalTo(COLUMN)));
    assertThat(
        aEventVisualization.getSimpleDimensions().get(0).getDimension(),
        is(equalTo(eventDateDimension)));
  }

  private EventVisualization stubEventVisualization() {
    final EventVisualization eventVisualization = new EventVisualization();

    eventVisualization.setSimpleDimensions(stubSimpleEventDimensions());

    return eventVisualization;
  }

  private List<SimpleDimension> stubSimpleEventDimensions() {
    final List<SimpleDimension> dimensions = new ArrayList<>();
    dimensions.add(stubSimpleEventDimension(EVENT_DATE.getDimension()));
    dimensions.add(stubSimpleEventDimension(INCIDENT_DATE.getDimension()));

    return dimensions;
  }

  private SimpleDimension stubSimpleEventDimension(final String dimension) {
    final SimpleDimension simpleDimension = new SimpleDimension(COLUMN, dimension);

    simpleDimension.setValues(asList("value1", "value2"));

    return simpleDimension;
  }

  @Test
  void testIsolateOrgUnitItemsPerProgramStage() {
    // Given
    OrganisationUnit ouA = new OrganisationUnit("A");
    ouA.setUid("ouAaaaaaaaa");
    OrganisationUnit ouB = new OrganisationUnit("B");
    ouB.setUid("ouBbbbbbbbb");

    // "LEVEL-lvlUid" is how a level can be stored (ie: metadata import, PATCH, older versions).
    EventVisualization eventVisualization = new EventVisualization();
    eventVisualization.setSimpleDimensions(
        new ArrayList<>(
            List.of(
                new SimpleDimension(
                    COLUMN, "ou", "prgA", "stageA", List.of(ouA.getUid(), "LEVEL-lvlUid")),
                new SimpleDimension(COLUMN, "ou", "prgA", "stageB", List.of(ouB.getUid())),
                new SimpleDimension(ROW, "ou", "prgA", "stageA", List.of(ouB.getUid())))));

    // Shared list, as built from the persisted org units and levels.
    DimensionalObject shared =
        new BaseDimensionalObject(
            "prgA.stageA.ou",
            ORGANISATION_UNIT,
            List.of(ouA, ouB, new BaseDimensionalItemObject("LEVEL-2")));

    SimpleDimensionHandler handler = new SimpleDimensionHandler(eventVisualization);

    // When
    DimensionalObject stageAColumn = handler.isolateOrgUnitItems(shared, "prgA.stageA.ou", COLUMN);
    DimensionalObject stageBColumn = handler.isolateOrgUnitItems(shared, "prgA.stageB.ou", COLUMN);
    DimensionalObject stageARow = handler.isolateOrgUnitItems(shared, "prgA.stageA.ou", ROW);

    // Then
    assertThat(stageAColumn.getProgram().getUid(), is(equalTo("prgA")));
    assertThat(stageAColumn.getProgramStage().getUid(), is(equalTo("stageA")));
    assertThat(
        stageAColumn.getItems().stream().map(DimensionalItemObject::getUid).toList(),
        is(equalTo(List.of(ouA.getUid(), "LEVEL-lvlUid"))));
    assertThat(stageAColumn.getItems().get(0), is(sameInstance(ouA)));

    assertThat(stageBColumn.getProgramStage().getUid(), is(equalTo("stageB")));
    assertThat(stageBColumn.getItems(), is(equalTo(List.of(ouB))));

    assertThat(stageARow.getItems(), is(equalTo(List.of(ouB))));
  }

  @Test
  void testIsolateOrgUnitItemsDropsUnknownOrgUnitUid() {
    // Given
    EventVisualization eventVisualization = new EventVisualization();
    eventVisualization.setSimpleDimensions(
        new ArrayList<>(
            List.of(
                new SimpleDimension(
                    FILTER, "ou", "prgA", "stageA", List.of("deletedOuUi", "USER_ORGUNIT")))));

    DimensionalObject shared =
        new BaseDimensionalObject(
            "prgA.stageA.ou",
            ORGANISATION_UNIT,
            List.of(
                new BaseDimensionalItemObject("USER_ORGUNIT", "USER_ORGUNIT", "User org unit")));

    // When
    DimensionalObject isolated =
        new SimpleDimensionHandler(eventVisualization)
            .isolateOrgUnitItems(shared, "prgA.stageA.ou", FILTER);

    // Then
    assertThat(isolated.getItems(), hasSize(1));
    assertThat(isolated.getItems().get(0).getUid(), is(equalTo("USER_ORGUNIT")));
    assertThat(isolated.getItems().get(0).getName(), is(equalTo("User org unit")));
  }

  @Test
  void testIsolateOrgUnitItemsWithoutMatchingSimpleDimension() {
    // Given
    EventVisualization eventVisualization = new EventVisualization();
    DimensionalObject shared =
        new BaseDimensionalObject(
            "ou", ORGANISATION_UNIT, List.of(new BaseDimensionalItemObject("LEVEL-2")));

    // When
    DimensionalObject result =
        new SimpleDimensionHandler(eventVisualization).isolateOrgUnitItems(shared, "ou", COLUMN);

    // Then
    assertThat(result, is(sameInstance(shared)));
  }
}
