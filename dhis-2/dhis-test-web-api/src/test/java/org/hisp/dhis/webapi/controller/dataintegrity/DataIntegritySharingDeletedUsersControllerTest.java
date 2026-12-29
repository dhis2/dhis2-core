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
import java.util.stream.Collectors;
import org.hisp.dhis.dataintegrity.DataIntegritySeverity;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.test.webapi.json.domain.JsonDataIntegrityCheck;
import org.hisp.dhis.test.webapi.json.domain.JsonDataIntegrityDetails.JsonDataIntegrityIssue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Tests the programmatic {@code sharing_with_deleted_users_or_groups} data integrity check, which
 * reports objects of any type that are shared with users or user groups that no longer exist.
 *
 * @author Jason P. Pickering <jason@dhis2.org>
 */
class DataIntegritySharingDeletedUsersControllerTest extends AbstractDataIntegrityIntegrationTest {

  private static final String CHECK = "sharing_with_deleted_users_or_groups";

  @Autowired private JdbcTemplate jdbcTemplate;

  private String userA;
  private String userB;
  private String groupA;
  private String groupB;
  private String dataSet;
  private String category;

  @BeforeEach
  void setUp() {
    userA = createAndAddUser("usera").getUid();
    userB = createAndAddUser("userb").getUid();
    groupA = assertStatus(HttpStatus.CREATED, POST("/userGroups", "{'name':'GroupA'}"));
    groupB = assertStatus(HttpStatus.CREATED, POST("/userGroups", "{'name':'GroupB'}"));
    dataSet =
        assertStatus(
            HttpStatus.CREATED,
            POST("/dataSets", "{'name':'Set','shortName':'Set','periodType':'Monthly'}"));
    category =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/categories",
                "{'name':'Cat','shortName':'Cat','dataDimensionType':'DISAGGREGATION'}"));
    share("dataSet", dataSet);
    share("category", category);
    manager.flush();
    manager.clear();
  }

  @Test
  void testCheckMetadata() {
    JsonDataIntegrityCheck check =
        GET("/dataIntegrity?checks=" + CHECK).content().asList(JsonDataIntegrityCheck.class).get(0);
    assertEquals("SWDUOG", check.getCode());
    assertEquals("Objects shared with deleted users or user groups", check.getDisplayName());
    assertEquals("Sharing", check.getSection());
    assertEquals(DataIntegritySeverity.SEVERE, check.getSeverity());
    assertTrue(check.getIsProgrammatic());
    assertTrue(check.getIsSlow());
  }

  @Test
  void testAllUsersAndGroupsExist() {
    assertIssues(Map.of());
  }

  @Test
  void testDeletedUser() {
    delete("userinfo", userA);

    assertIssues(Map.of(dataSet, "dataSet: user " + userA, category, "category: user " + userA));
  }

  @Test
  void testDeletedUserGroup() {
    delete("usergroup", groupB);

    assertIssues(
        Map.of(
            dataSet, "dataSet: user group " + groupB, category, "category: user group " + groupB));
  }

  @Test
  void testOneIssuePerObject() {
    delete("userinfo", userA);
    delete("usergroup", groupA);
    jdbcTemplate.update(
        "update category set sharing = '{\"users\": null}' where uid = ?", category);

    assertIssues(Map.of(dataSet, "dataSet: user " + userA + ", user group " + groupA));
  }

  @Test
  void testRecommendedFix() {
    delete("userinfo", userA);
    jdbcTemplate.update("update category set sharing = '{}' where uid = ?", category);
    assertIssues(Map.of(dataSet, "dataSet: user " + userA));

    assertStatus(
        HttpStatus.OK,
        PATCH("/dataSets/" + dataSet, "[{'op':'remove','path':'/sharing/users/" + userA + "'}]"));
    manager.flush();

    assertIssues(Map.of());
    assertEquals(
        1,
        jdbcTemplate.queryForObject(
            "select count(*) from dataset where jsonb_exists(sharing->'users', ?)",
            Integer.class,
            userB));
  }

  @Test
  void testEventVisualization() {
    String program =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/programs",
                "{'name':'Prog','shortName':'Prog','programType':'WITHOUT_REGISTRATION'}"));
    String visualization =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/eventVisualizations",
                "{'name':'Vis','type':'STACKED_COLUMN','program':{'id':'" + program + "'}}"));
    share("eventVisualization", visualization);
    manager.flush();
    delete("userinfo", userA);
    jdbcTemplate.update("update category set sharing = '{}' where uid = ?", category);
    jdbcTemplate.update("update dataset set sharing = '{}' where uid = ?", dataSet);

    assertIssues(Map.of(visualization, "eventVisualization: user " + userA));
  }

  private void share(String type, String uid) {
    assertStatus(
        HttpStatus.OK,
        PUT(
            "/sharing?type=" + type + "&id=" + uid,
            """
            {'object': {'publicAccess': '--------',
              'userAccesses': [{'id':'%s','access':'r-------'},{'id':'%s','access':'rw------'}],
              'userGroupAccesses': [{'id':'%s','access':'r-------'},{'id':'%s','access':'rw------'}]}}"""
                .formatted(userA, userB, groupA, groupB)));
  }

  /** Uses SQL as deleting through the API may also remove the reference from the sharing. */
  private void delete(String table, String uid) {
    if ("userinfo".equals(table)) {
      jdbcTemplate.update(
          "delete from userrolemembers where userid = (select userinfoid from userinfo where uid = ?)",
          uid);
    }
    assertEquals(1, jdbcTemplate.update("delete from " + table + " where uid = ?", uid));
    manager.clear();
  }

  private void assertIssues(Map<String, String> expectedCommentsByUid) {
    checkDataIntegritySummary(CHECK, expectedCommentsByUid.size(), null, false);
    postDetails(CHECK);
    JsonList<JsonDataIntegrityIssue> issues = getDetails(CHECK).getIssues();
    assertEquals(
        expectedCommentsByUid,
        issues.stream()
            .collect(
                Collectors.toMap(
                    JsonDataIntegrityIssue::getId, issue -> issue.getComment().string())));
  }
}
