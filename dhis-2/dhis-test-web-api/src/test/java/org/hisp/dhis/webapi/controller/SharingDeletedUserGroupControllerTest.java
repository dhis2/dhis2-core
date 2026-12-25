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
package org.hisp.dhis.webapi.controller;

import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests reading an object that is still shared with a user group that no longer exists.
 *
 * @author Jason P. Pickering <jason@dhis2.org>
 */
@Transactional
class SharingDeletedUserGroupControllerTest extends PostgresControllerIntegrationTestBase {

  @Autowired private JdbcTemplate jdbcTemplate;

  private String deletedGroupId;
  private String keptGroupId;
  private String dataSetId;

  @BeforeEach
  void setUp() {
    deletedGroupId = assertStatus(HttpStatus.CREATED, POST("/userGroups", "{'name':'deleted'}"));
    keptGroupId = assertStatus(HttpStatus.CREATED, POST("/userGroups", "{'name':'kept'}"));
    dataSetId =
        assertStatus(
            HttpStatus.CREATED,
            POST("/dataSets", "{'name':'DS','shortName':'DS','periodType':'Monthly'}"));
    assertStatus(
        HttpStatus.OK,
        PUT(
            "/sharing?type=dataSet&id=" + dataSetId,
            """
            {'object': {'publicAccess': '--------', 'userAccesses': [], 'userGroupAccesses': [
              {'id': '%s', 'access': 'r-------'},
              {'id': '%s', 'access': 'rw------'}]}}"""
                .formatted(deletedGroupId, keptGroupId)));
    manager.flush();
    manager.clear();
    // SQL leaves the reference in the sharing of the data set, as found in existing databases
    assertEquals(1, jdbcTemplate.update("delete from usergroup where uid = ?", deletedGroupId));
  }

  @Test
  @DisplayName("GET /sharing skips a user group that no longer exists")
  void testGetSharing() {
    JsonObject object =
        GET("/sharing?type=dataSet&id=" + dataSetId).content(HttpStatus.OK).getObject("object");

    assertEquals(1, object.getArray("userGroupAccesses").size());
    JsonObject access = object.getArray("userGroupAccesses").getObject(0);
    assertEquals(keptGroupId, access.getString("id").string());
    assertEquals("kept", access.getString("displayName").string());
  }

  @Test
  @DisplayName("An object shared with a user group that no longer exists can be read")
  void testGetObject() {
    JsonObject userGroups =
        GET("/dataSets/{id}?fields=id,sharing", dataSetId)
            .content(HttpStatus.OK)
            .getObject("sharing.userGroups");

    assertEquals("kept", userGroups.getObject(keptGroupId).getString("displayName").string());
    assertNull(userGroups.getObject(deletedGroupId).getString("displayName").string());
  }
}
