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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonWebMessage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Tests that deleting, renaming or retyping a VIEW or MATERIALIZED_VIEW type SQL view drops its
 * database view, so no database view is left behind without SQL view metadata.
 */
class SqlViewDatabaseViewCleanupTest extends PostgresControllerIntegrationTestBase {

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  void deleteDropsView() {
    String uid = createAndExecute("cleanup delete view", "VIEW");
    assertTrue(viewExists("_view_cleanup_delete_view"));

    DELETE("/sqlViews/" + uid).content(HttpStatus.OK);

    assertFalse(viewExists("_view_cleanup_delete_view"));
  }

  @Test
  void deleteDropsMaterializedView() {
    String uid = createAndExecute("cleanup delete matview", "MATERIALIZED_VIEW");
    assertTrue(materializedViewExists("_view_cleanup_delete_matview"));

    DELETE("/sqlViews/" + uid).content(HttpStatus.OK);

    assertFalse(materializedViewExists("_view_cleanup_delete_matview"));
  }

  @Test
  void metadataImportDeleteDropsView() {
    String uid = createAndExecute("cleanup import delete", "VIEW");
    assertTrue(viewExists("_view_cleanup_import_delete"));

    POST(
            "/metadata?importStrategy=DELETE",
            "{'sqlViews':[{'id':'%s','name':'cleanup import delete'}]}".formatted(uid))
        .content(HttpStatus.OK);

    assertFalse(viewExists("_view_cleanup_import_delete"));
  }

  @Test
  void renameDropsOldView() {
    String uid = createAndExecute("cleanup rename old", "VIEW");
    assertTrue(viewExists("_view_cleanup_rename_old"));

    PUT("/sqlViews/" + uid, sqlView(uid, "cleanup rename new", "VIEW")).content(HttpStatus.OK);

    assertFalse(viewExists("_view_cleanup_rename_old"));
  }

  @Test
  void typeChangeDropsOldView() {
    String uid = createAndExecute("cleanup retype", "VIEW");
    assertTrue(viewExists("_view_cleanup_retype"));

    PUT("/sqlViews/" + uid, sqlView(uid, "cleanup retype", "MATERIALIZED_VIEW"))
        .content(HttpStatus.OK);

    assertFalse(viewExists("_view_cleanup_retype"));
  }

  @Test
  void updateWithSameNameAndTypeKeepsView() {
    String uid = createAndExecute("cleanup keep", "VIEW");

    PUT(
            "/sqlViews/" + uid,
            "{'id':'%s','name':'cleanup keep','type':'VIEW','description':'changed','sqlQuery':'select 1 as probe_value'}"
                .formatted(uid))
        .content(HttpStatus.OK);

    assertTrue(viewExists("_view_cleanup_keep"));
  }

  @Test
  void deleteViewUsedByAnotherViewIsRejected() {
    String uid = createAndExecute("cleanup used base", "VIEW");
    createAndExecute("cleanup used dependent", "VIEW", "select * from _view_cleanup_used_base");

    JsonWebMessage message =
        DELETE("/sqlViews/" + uid).content(HttpStatus.CONFLICT).as(JsonWebMessage.class);

    assertEquals(
        "Object could not be deleted because it is associated with another object: SqlView (database views: _view_cleanup_used_dependent)",
        message.findErrorReport(ErrorCode.E4030).getMessage());
    assertTrue(viewExists("_view_cleanup_used_base"));
    GET("/sqlViews/" + uid).content(HttpStatus.OK);
  }

  @Test
  void renameViewUsedByAnotherViewIsRejected() {
    String uid = createAndExecute("cleanup used rename", "VIEW");
    createAndExecute(
        "cleanup used rename dependent", "VIEW", "select * from _view_cleanup_used_rename");

    JsonWebMessage message =
        PUT("/sqlViews/" + uid, sqlView(uid, "cleanup used renamed", "VIEW"))
            .content(HttpStatus.CONFLICT)
            .as(JsonWebMessage.class);

    assertEquals(
        "Database view `_view_cleanup_used_rename` cannot be dropped because other database views read from it: `_view_cleanup_used_rename_dependent`",
        message.findErrorReport(ErrorCode.E4316).getMessage());
    assertTrue(viewExists("_view_cleanup_used_rename"));
    assertEquals(
        "cleanup used rename", GET("/sqlViews/" + uid).content().getString("name").string());
  }

  private String createAndExecute(String name, String type) {
    return createAndExecute(name, type, "select 1 as probe_value");
  }

  private String createAndExecute(String name, String type, String sqlQuery) {
    String uid =
        assertStatus(HttpStatus.CREATED, POST("/sqlViews/", sqlView(null, name, type, sqlQuery)));
    POST("/sqlViews/" + uid + "/execute").content(HttpStatus.CREATED);
    return uid;
  }

  private static String sqlView(String uid, String name, String type) {
    return sqlView(uid, name, type, "select 1 as probe_value");
  }

  private static String sqlView(String uid, String name, String type, String sqlQuery) {
    String id = uid == null ? "" : "'id':'%s',".formatted(uid);
    return "{%s'name':'%s','type':'%s','sqlQuery':'%s'}".formatted(id, name, type, sqlQuery);
  }

  private boolean viewExists(String name) {
    return count("select count(*) from pg_views where viewname = ?", name) > 0;
  }

  private boolean materializedViewExists(String name) {
    return count("select count(*) from pg_matviews where matviewname = ?", name) > 0;
  }

  private int count(String sql, String name) {
    Integer count = jdbcTemplate.queryForObject(sql, Integer.class, name);
    return count == null ? 0 : count;
  }
}
