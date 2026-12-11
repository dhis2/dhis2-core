/*
 * Copyright (c) 2004-2023, University of Oslo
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
package org.hisp.dhis.analytics.orgunit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.List;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.common.Grid;
import org.hisp.dhis.common.GridHeader;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.system.grid.ListGrid;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class OrgUnitHelperTest {
  @Test
  void getActiveOrganisationUnits_returns_only_active_units() {
    // Given
    List<OrganisationUnit> rqOrgUnit = new ArrayList<>();

    rqOrgUnit.add(new OrganisationUnit("name1"));
    rqOrgUnit.add(new OrganisationUnit("name2"));
    rqOrgUnit.add(new OrganisationUnit("name3"));

    rqOrgUnit.get(0).setUid(CodeGenerator.generateUid());
    rqOrgUnit.get(1).setUid(CodeGenerator.generateUid());
    String target = CodeGenerator.generateUid();
    rqOrgUnit.get(2).setUid(target);

    GridHeader gridHeader = new GridHeader("ou");

    Grid grid = new ListGrid();
    grid.addHeader(gridHeader);
    grid.addRow().addColumn(List.of(target));

    // When
    List<OrganisationUnit> rsOrgUnits = OrgUnitHelper.getActiveOrganisationUnits(grid, rqOrgUnit);

    // Then
    assertEquals(1, rsOrgUnits.size());
  }

  @Test
  void getActiveOrganisationUnits_returns_same_units() {
    // Given
    List<OrganisationUnit> rqOrgUnit = new ArrayList<>();

    rqOrgUnit.add(new OrganisationUnit("name1"));
    rqOrgUnit.add(new OrganisationUnit("name2"));
    rqOrgUnit.add(new OrganisationUnit("name3"));

    rqOrgUnit.get(0).setUid(CodeGenerator.generateUid());
    rqOrgUnit.get(1).setUid(CodeGenerator.generateUid());
    String target = CodeGenerator.generateUid();
    rqOrgUnit.get(2).setUid(target);

    GridHeader gridHeader = new GridHeader("ou");

    Grid grid = new ListGrid();
    grid.addHeader(gridHeader);

    // When
    List<OrganisationUnit> rsOrgUnits = OrgUnitHelper.getActiveOrganisationUnits(grid, rqOrgUnit);

    // Then
    assertEquals(3, rsOrgUnits.size());
  }

  @Test
  void getActiveOrganisationUnits_returns_distinct_units_in_grid_in_requested_order() {
    // Given
    OrganisationUnit ouA = createOrgUnit("A");
    OrganisationUnit ouB = createOrgUnit("B");
    OrganisationUnit ouC = createOrgUnit("C");
    OrganisationUnit ouD = createOrgUnit("D");
    List<OrganisationUnit> rqOrgUnits = List.of(ouD, ouA, ouB, ouC, ouD);

    Grid grid = new ListGrid();
    grid.addHeader(new GridHeader("dx"));
    grid.addHeader(new GridHeader("ou"));
    grid.addHeader(new GridHeader("value"));
    grid.addRow().addValuesAsList(List.of("deA", ouB.getUid(), 1d));
    grid.addRow().addValuesAsList(List.of("deB", ouD.getUid(), 2d));
    grid.addRow().addValuesAsList(List.of("deA", ouD.getUid(), 3d));
    grid.addRow().addValuesAsList(List.of("deB", CodeGenerator.generateUid(), 4d));

    // When
    List<OrganisationUnit> rsOrgUnits = OrgUnitHelper.getActiveOrganisationUnits(grid, rqOrgUnits);

    // Then
    assertEquals(List.of(ouD, ouB), rsOrgUnits);
  }

  @Test
  void getActiveOrganisationUnits_uses_given_column_name() {
    // Given
    OrganisationUnit ouA = createOrgUnit("A");
    OrganisationUnit ouB = createOrgUnit("B");

    Grid grid = new ListGrid();
    grid.addHeader(new GridHeader("ou"));
    grid.addHeader(new GridHeader("stageA.ou"));
    grid.addRow().addValuesAsList(List.of(ouA.getUid(), ouB.getUid()));

    // When
    List<OrganisationUnit> rsOrgUnits =
        OrgUnitHelper.getActiveOrganisationUnits(grid, List.of(ouA, ouB), "stageA.ou");

    // Then
    assertEquals(List.of(ouB), rsOrgUnits);
  }

  private static OrganisationUnit createOrgUnit(String name) {
    OrganisationUnit orgUnit = new OrganisationUnit(name);
    orgUnit.setUid(CodeGenerator.generateUid());
    return orgUnit;
  }

  @Test
  void getActiveOrganisationUnits_returns_null_when_called_with_null_param() {
    // Given, When, Then
    assertNull(OrgUnitHelper.getActiveOrganisationUnits(null, null));
    assertNull(OrgUnitHelper.getActiveOrganisationUnits(new ListGrid(), null));
  }
}
