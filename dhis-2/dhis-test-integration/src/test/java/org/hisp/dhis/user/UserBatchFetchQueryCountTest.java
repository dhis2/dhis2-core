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
package org.hisp.dhis.user;

import static org.hisp.dhis.test.config.QueryCountDataSourceProxy.countCapturedSqlMatching;
import static org.junit.jupiter.api.Assertions.assertEquals;

import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hisp.dhis.common.IdentifiableObjectManager;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.program.Program;
import org.hisp.dhis.test.config.QueryCountDataSourceProxy;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;

/**
 * Metadata refers to users by {@code createdBy} and {@code lastUpdatedBy}. Users are not proxied
 * ({@code lazy="false"}), so loading metadata loads every user it refers to. Those users must load
 * in batches, not with one statement each.
 *
 * @author Jason P. Pickering <jason@dhis2.org>
 */
@Transactional
@ContextConfiguration(classes = {QueryCountDataSourceProxy.class})
class UserBatchFetchQueryCountTest extends PostgresIntegrationTestBase {
  private static final int UNITS = 10;

  /**
   * Every statement that loads users by ID, one ({@code = ?}) or a batch ({@code in (...)}). Other
   * user statements, such as the user groups of the current user, have joins before the where.
   */
  private static final String USER_LOAD = "from userinfo user0_ where user0_.userinfoid";

  @Autowired private IdentifiableObjectManager manager;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private EntityManagerFactory entityManagerFactory;

  private String program;

  @BeforeEach
  void setUp() {
    List<OrganisationUnit> units = new ArrayList<>();
    for (int i = 0; i < UNITS; i++) {
      OrganisationUnit unit = createOrganisationUnit((char) ('A' + i));
      manager.save(unit);
      units.add(unit);
    }
    Program owner = createProgram('A');
    owner.setOrganisationUnits(new HashSet<>(units));
    manager.save(owner);
    program = owner.getUid();
    clearSession();

    // saving sets the current user, so each unit gets its own creator and updater afterwards
    for (int i = 0; i < UNITS; i++) {
      User user = createAndAddUser("batchfetch" + i);
      clearSession();
      jdbcTemplate.update(
          "update organisationunit set userid = ?, lastupdatedby = ? where uid = ?",
          user.getId(),
          user.getId(),
          units.get(i).getUid());
    }
    clearSession();
    entityManagerFactory.unwrap(SessionFactory.class).getCache().evictAllRegions();
  }

  @Test
  void usersOfLoadedOrgUnitsLoadInOneBatchPerLevel() {
    QueryCountDataSourceProxy.clearCapturedSql();
    List<OrganisationUnit> units = manager.getAll(OrganisationUnit.class);

    assertEquals(UNITS, units.stream().map(OrganisationUnit::getCreatedBy).distinct().count());
    // one batch for the creators and updaters of the units, one for the creator of those users
    assertEquals(2, countCapturedSqlMatching(USER_LOAD));
  }

  @Test
  void usersOfProgramOrgUnitsLoadInOneBatch() {
    Program owner = manager.get(Program.class, program);
    QueryCountDataSourceProxy.clearCapturedSql();
    assertEquals(UNITS, owner.getOrganisationUnits().size());

    assertEquals(1, countCapturedSqlMatching(USER_LOAD));
  }
}
