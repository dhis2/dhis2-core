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
package org.hisp.dhis.association;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.hisp.dhis.user.CurrentUserUtil;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * @author Jason P. Pickering <jason@dhis2.org>
 */
class AbstractOrganisationUnitAssociationsQueryBuilderTest {

  private final DataSetOrganisationUnitAssociationsQueryBuilder builder =
      new DataSetOrganisationUnitAssociationsQueryBuilder();

  @BeforeEach
  void setUp() {
    CurrentUserUtil.injectUserInSecurityContext(
        UserDetails.empty().uid("tester12345").username("tester").isSuper(false).build());
  }

  @AfterEach
  void tearDown() {
    CurrentUserUtil.clearSecurityContext();
  }

  @Test
  void buildSqlQueryRestrictsJoinedOrgUnitsToUserHierarchy() {
    String sql =
        builder
            .buildSqlQuery(
                Set.of("ds123456789"),
                Set.of("/AoCaBHBeXTs/qLiKWoddwFu/uid1234567", "/AoCaBHBeXTs/uid7654321"),
                new User())
            .replaceAll("\\s+", " ");

    assertTrue(
        sql.contains(
            " join organisationunit ou on relationship_table_alias.sourceid = ou.organisationunitid"
                + " and ou.patharray && ARRAY["),
        () -> "expected the hierarchy condition in the org unit join: " + sql);
    assertTrue(
        sql.contains("ARRAY['uid1234567','uid7654321']::varchar[]")
            || sql.contains("ARRAY['uid7654321','uid1234567']::varchar[]"),
        () -> "expected only the user org unit UIDs: " + sql);
    assertTrue(
        sql.contains(
            "( ou.organisationunitid is not null or not exists ( select 1 from datasetsource"),
        () -> "expected objects without org units to be kept: " + sql);
    assertFalse(sql.contains("path like"), () -> "should not use path like: " + sql);
  }

  @Test
  void buildSqlQueryMatchesNoOrgUnitsForUserWithoutOrgUnits() {
    String sql =
        builder.buildSqlQuery(Set.of("ds123456789"), Set.of(), new User()).replaceAll("\\s+", " ");

    assertTrue(
        sql.contains("= ou.organisationunitid and false )"),
        () -> "expected no org units to be joined: " + sql);
  }

  @Test
  void buildSqlQueryForRawAssociationJoinsAllOrgUnits() {
    String sql =
        builder.buildSqlQueryForRawAssociation(Set.of("ds123456789")).replaceAll("\\s+", " ");

    assertTrue(
        sql.contains(
            " left join organisationunit ou on relationship_table_alias.sourceid"
                + " = ou.organisationunitid group by"),
        () -> "expected an unrestricted org unit join: " + sql);
    assertFalse(sql.contains("patharray"), () -> "should not filter by hierarchy: " + sql);
    assertFalse(sql.contains("sharing"), () -> "should not filter by sharing: " + sql);
  }

  @Test
  void buildSqlQueryFiltersSharingBeforeAggregating() {
    String sql =
        builder
            .buildSqlQuery(Set.of("ds123456789"), Set.of("/AoCaBHBeXTs"), new User())
            .replaceAll("\\s+", " ");

    String selectedObjects = sql.substring(0, sql.indexOf(" ) select "));
    assertTrue(
        selectedObjects.contains("jsonb_extract_path_text(base_table_alias.sharing,'public')"),
        () -> "expected the sharing filter on the selected objects: " + sql);
    assertTrue(
        sql.endsWith("group by base_table_alias.datasetid, base_table_alias.uid"),
        () -> "expected grouping by primary key: " + sql);
  }
}
