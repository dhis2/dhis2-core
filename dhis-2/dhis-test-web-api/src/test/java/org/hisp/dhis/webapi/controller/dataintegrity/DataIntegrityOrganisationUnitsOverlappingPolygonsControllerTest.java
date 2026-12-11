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
package org.hisp.dhis.webapi.controller.dataintegrity;

import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.test.webapi.json.domain.JsonDataIntegrityDetails.JsonDataIntegrityIssue;
import org.junit.jupiter.api.Test;

/**
 * Checks for organisation units whose polygons overlap the polygon of another organisation unit at
 * the same hierarchy level. {@see
 * dhis-2/dhis-services/dhis-service-administration/src/main/resources/data-integrity-checks/orgunits/orgunits_overlapping_polygons.yaml}
 *
 * @author Jason P. Pickering <jason@dhis2.org>
 */
class DataIntegrityOrganisationUnitsOverlappingPolygonsControllerTest
    extends AbstractDataIntegrityIntegrationTest {

  private static final String CHECK = "orgunits_overlapping_polygons";

  private static final String DETAILS_ID_TYPE = "organisationUnits";

  @Test
  void testOverlappingSiblingsAreFlagged() {
    String country = createOrgUnit("Country", null, square(0, 0, 10));
    String districtA = createOrgUnit("District A", country, square(0, 0, 2));
    String districtB = createOrgUnit("District B", country, square(1, 1, 2));
    createOrgUnit("District C", country, square(5, 5, 1));
    String districtD = createOrgUnit("District D", country, square(0.25, 0.25, 0.5));

    // District A counts once even though it overlaps two other districts.
    assertHasDataIntegrityIssues(
        DETAILS_ID_TYPE,
        CHECK,
        60,
        Set.of(districtA, districtB, districtD),
        Set.of("District A", "District B", "District D"),
        Set.of(),
        true);

    Map<String, String> comments = comments();
    assertTrue(comments.get(districtA).startsWith("District B (" + districtB + "): "));
    assertTrue(comments.get(districtA).contains("; District D (" + districtD + "): "));
    assertTrue(comments.get(districtA).contains(" km2, "));
    assertTrue(comments.get(districtA).endsWith("% of this unit"));
    assertTrue(comments.get(districtB).startsWith("District A (" + districtA + "): "));
  }

  @Test
  void testPolygonStackedInsideSiblingIsFlagged() {
    String country = createOrgUnit("Country", null, square(0, 0, 10));
    String large = createOrgUnit("Large district", country, square(0, 0, 4));
    String small = createOrgUnit("Small district", country, square(1, 1, 0.0001));

    assertHasDataIntegrityIssues(
        DETAILS_ID_TYPE,
        CHECK,
        66,
        Set.of(large, small),
        Set.of("Large district", "Small district"),
        Set.of(),
        true);

    assertEquals(small, getDetails(CHECK).getIssues().get(0).getId());
    Map<String, String> comments = comments();
    assertTrue(comments.get(small).contains(" m2, "));
    assertTrue(comments.get(small).endsWith("100.0% of this unit"));
    assertTrue(comments.get(large).endsWith("<0.1% of this unit"));
  }

  @Test
  void testOverlappingMultiPolygonUnderDifferentParentIsFlagged() {
    String country = createOrgUnit("Country", null, null);
    String districtA = createOrgUnit("District A", country, null);
    String districtB = createOrgUnit("District B", country, null);
    String chiefdomA = createOrgUnit("Chiefdom A", districtA, square(0, 0, 2));
    String chiefdomB =
        createOrgUnit(
            "Chiefdom B",
            districtB,
            """
            {'type': 'MultiPolygon', 'coordinates': [
              [[[1,1],[3,1],[3,3],[1,3],[1,1]]],
              [[[5,5],[6,5],[6,6],[5,6],[5,5]]]
            ]}
            """);

    assertHasDataIntegrityIssues(
        DETAILS_ID_TYPE,
        CHECK,
        100,
        Set.of(chiefdomA, chiefdomB),
        Set.of("Chiefdom A", "Chiefdom B"),
        Set.of(),
        true);
  }

  @Test
  void testInvalidPolygonDoesNotHideOverlap() {
    String country = createOrgUnit("Country", null, square(0, 0, 10));
    String valid = createOrgUnit("Valid district", country, square(0, 0, 2));
    // a self-intersecting "bow tie" lying across the valid district
    String bowTie =
        createOrgUnit(
            "Bow tie district",
            country,
            "{'type': 'Polygon', 'coordinates': [[[1,1],[3,3],[3,1],[1,3],[1,1]]]}");

    assertHasDataIntegrityIssues(
        DETAILS_ID_TYPE,
        CHECK,
        66,
        Set.of(valid, bowTie),
        Set.of("Valid district", "Bow tie district"),
        Set.of(),
        true);
  }

  @Test
  void testTouchingSiblingsAndNestedLevelsAreNotFlagged() {
    String country = createOrgUnit("Country", null, square(0, 0, 10));
    // share an edge only
    String districtA = createOrgUnit("District A", country, square(0, 0, 2));
    createOrgUnit("District B", country, square(2, 0, 2));
    // touch at a single corner only
    createOrgUnit("District C", country, square(4, 2, 2));
    // a child inside its parent is at another level
    createOrgUnit("Chiefdom A1", districtA, square(0.5, 0.5, 1));
    // points never overlap
    createOrgUnit("Clinic A", districtA, "{'type': 'Point', 'coordinates': [1, 1]}");
    createOrgUnit("Clinic B", districtA, "{'type': 'Point', 'coordinates': [1, 1]}");

    assertHasNoDataIntegrityIssues(DETAILS_ID_TYPE, CHECK, true);
  }

  @Test
  void testOverlapBelowOneSquareMetreIsNotFlagged() {
    String country = createOrgUnit("Country", null, square(0, 0, 10));
    createOrgUnit("District A", country, square(0, 0, 1));
    // the shared border differs by 1e-12 degrees: an overlap of about 0.01 m2,
    // as left behind by rounding when boundaries are edited in a GIS tool
    createOrgUnit(
        "District B",
        country,
        "{'type': 'Polygon', 'coordinates': "
            + "[[[0.999999999999,0],[2,0],[2,1],[0.999999999999,1],[0.999999999999,0]]]}");

    assertHasNoDataIntegrityIssues(DETAILS_ID_TYPE, CHECK, true);
  }

  @Test
  void testOverlappingPolygonsDivideByZeroRuns() {
    createOrgUnit("Country", null, null);

    assertHasNoDataIntegrityIssues(DETAILS_ID_TYPE, CHECK, false);
  }

  private Map<String, String> comments() {
    return getDetails(CHECK).getIssues().stream()
        .collect(
            Collectors.toMap(JsonDataIntegrityIssue::getId, issue -> issue.getComment().string()));
  }

  private static String square(double x, double y, double size) {
    return "{'type': 'Polygon', 'coordinates': [[[%s,%s],[%s,%s],[%s,%s],[%s,%s],[%s,%s]]]}"
        .formatted(x, y, x + size, y, x + size, y + size, x, y + size, x, y);
  }

  private String createOrgUnit(String name, String parent, String geometry) {
    String id =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/organisationUnits",
                "{ 'name': '%s', 'shortName': '%s', 'openingDate': '2022-01-01'%s%s }"
                    .formatted(
                        name,
                        name,
                        parent == null ? "" : ", 'parent': {'id': '" + parent + "'}",
                        geometry == null ? "" : ", 'geometry': " + geometry)));
    assertEquals(
        name,
        GET("/organisationUnits/" + id + "?fields=name").content().getString("name").string());
    return id;
  }
}
