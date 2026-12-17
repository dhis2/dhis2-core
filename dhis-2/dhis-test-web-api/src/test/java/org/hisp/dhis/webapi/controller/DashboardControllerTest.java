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
package org.hisp.dhis.webapi.controller;

import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.hisp.dhis.http.HttpStatus.CREATED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.commons.lang3.RandomStringUtils;
import org.hisp.dhis.dashboard.Dashboard;
import org.hisp.dhis.dashboard.DashboardItem;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonWebMessage;
import org.hisp.dhis.user.User;
import org.hisp.dhis.visualization.Visualization;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

@Transactional
class DashboardControllerTest extends PostgresControllerIntegrationTestBase {
  @Autowired private AclService aclService;

  @Test
  void testUpdateWithNonAccessibleItems() {
    POST("/metadata", Path.of("dashboard/create_dashboard_non_accessible_visualization.json"))
        .content(HttpStatus.OK);
    User userA = userService.getUser("XThzKnyzeYW");

    // Verify if all objects created correctly.
    Dashboard dashboard = manager.get(Dashboard.class, "f1OijtLnf8a");
    assertNotNull(dashboard);
    assertEquals(1, dashboard.getItems().size());
    Visualization visualization =
        dashboard.getItems().stream()
            .filter(item -> item.getUid().equals("KnmKNIFiAwC"))
            .findFirst()
            .get()
            .getVisualization();
    assertNotNull(visualization);

    switchContextToUser(userA);
    // UserA can't read visualization but can update Dashboard.
    assertTrue(aclService.canUpdate(userA, dashboard));
    assertFalse(aclService.canRead(userA, visualization));

    // Add one more DashboardItem to the created Dashboard
    JsonWebMessage response =
        PUT("/dashboards/f1OijtLnf8a", Path.of("dashboard/update_dashboard.json"))
            .content(HttpStatus.CONFLICT)
            .as(JsonWebMessage.class);
    assertEquals(
        "DashboardItem `KnmKNIFiAwC` object reference `VISUALIZATION` with id `gyYXi0rXAIc` not accessible",
        response.findErrorReport(ErrorCode.E4069).getMessage());
  }

  @Test
  void testUpdateWithAccessibleItems() {
    POST("/metadata", Path.of("dashboard/create_dashboard.json")).content(HttpStatus.OK);
    User userA = userService.getUser("XThzKnyzeYW");

    // Verify if all objects created correctly.
    Dashboard dashboard = manager.get(Dashboard.class, "f1OijtLnf8a");
    assertNotNull(dashboard);
    assertEquals(1, dashboard.getItems().size());
    Visualization visualization =
        dashboard.getItems().stream()
            .filter(item -> item.getUid().equals("KnmKNIFiAwC"))
            .findFirst()
            .get()
            .getVisualization();
    assertNotNull(visualization);

    assertTrue(aclService.canUpdate(userA, dashboard));
    assertTrue(aclService.canRead(userA, visualization));
    switchContextToUser(userA);

    // Add one more DashboardItem to the created Dashboard
    PUT("/dashboards/f1OijtLnf8a", Path.of("dashboard/update_dashboard.json"))
        .content(HttpStatus.OK);
    dashboard = manager.get(Dashboard.class, "f1OijtLnf8a");

    // Dashboard should have 2 items after update.
    assertEquals(2, dashboard.getItems().size());

    // Visualization is still attached to the dashboard item.
    Optional<DashboardItem> dashboardItem =
        dashboard.getItems().stream()
            .filter(item -> item.getUid().equals("KnmKNIFiAwC"))
            .findFirst();
    assertTrue(dashboardItem.isPresent());
    assertEquals("gyYXi0rXAIc", dashboardItem.get().getVisualization().getUid());
  }

  @Test
  void testPostContainingOver255Favorites() {
    // Given
    Set<String> randomUids = new HashSet<>();
    int favoritesTotal = 300;

    for (int i = 0; i < favoritesTotal; i++) {
      randomUids.add("'" + RandomStringUtils.randomAlphanumeric(11) + "'");
    }

    String body =
        """
            {
              'name': 'some name',
              'restrictFilters': false,
              'allowedFilters': [],
              'favorites': [
                _favorites
              ],
              'displayName': 'Antenatal Care',
              'access': {
                'manage': true,
                'write': true,
                'read': true,
                'update': true,
                'delete': true
              }
            }
          """
            .replaceFirst(
                "_favorites",
                randomUids.stream().toList().stream().collect(Collectors.joining(",")));

    // When
    String uid = assertStatus(CREATED, POST("/dashboards/", body));

    // Then
    JsonObject response = GET("/dashboards/" + uid + "?fields=favorites").content();

    JsonList<JsonObject> favorites = response.getList("favorites", JsonObject.class);
    assertEquals(favoritesTotal, favorites.size());
  }

  @Test
  void testGetPrivateDashboardWithSuperUser() {
    switchToNewUser("userTest", "ALL");
    POST("/metadata", Path.of("dashboard/create_dashboard.json")).content(HttpStatus.OK);
    switchToAdminUser();
    GET("/dashboards/f1OijtLnf8a").content(HttpStatus.OK);
  }

  @Test
  void testDeletePrivateDashboardWithSuperUser() {
    switchToNewUser("userTest", "ALL");
    POST("/metadata", Path.of("dashboard/create_dashboard.json")).content(HttpStatus.OK);
    switchToAdminUser();
    DELETE("/dashboards/f1OijtLnf8a").content(HttpStatus.OK);
  }

  /** DashboardItem hides displayName with @JsonIgnore, which wins over the interface annotation. */
  @Test
  void testDashboardItemHasNoDisplayName() {
    POST("/metadata", Path.of("dashboard/create_dashboard.json")).content(HttpStatus.OK);

    JsonObject item =
        GET("/dashboards/f1OijtLnf8a?fields=dashboardItems[*]")
            .content()
            .getList("dashboardItems", JsonObject.class)
            .get(0);
    assertTrue(item.has("id"));
    assertFalse(item.has("displayName"));
  }

  @Test
  void testGetDashboardWithLocaleAppliesTranslationByDefault() {
    // Given: a dashboard exists
    POST("/metadata", Path.of("dashboard/create_dashboard.json")).content(HttpStatus.OK);

    String dashboardId = "f1OijtLnf8a";

    // Capture the untranslated displayName
    String originalDisplayName =
        GET("/dashboards/" + dashboardId + "?fields=displayName")
            .content()
            .getString("displayName")
            .string();

    // Add a Norwegian translation for the dashboard name
    String translatedName = "Norsk dashbordnavn";

    assertStatus(
        HttpStatus.NO_CONTENT,
        PUT(
            "/dashboards/" + dashboardId + "/translations",
            """
            {
                'translations': [
                    {
                        'locale': 'no',
                        'property': 'name',
                        'value': '%s'
                    }
                ]
            }
            """
                .formatted(translatedName)));

    // When: requesting with only the locale parameter (no translate param)
    JsonObject translatedResponse =
        GET("/dashboards/" + dashboardId + "?fields=displayName&locale=no").content();

    // Then: the translation is applied
    assertEquals(
        translatedName,
        translatedResponse.getString("displayName").string(),
        "locale should imply translate=true");

    // When: explicitly opting out with translate=false
    JsonObject untranslatedResponse =
        GET("/dashboards/" + dashboardId + "?fields=displayName&locale=no&translate=false")
            .content();

    // Then: the original displayName is returned
    assertEquals(
        originalDisplayName,
        untranslatedResponse.getString("displayName").string(),
        "translate=false should skip translation");
  }
}
