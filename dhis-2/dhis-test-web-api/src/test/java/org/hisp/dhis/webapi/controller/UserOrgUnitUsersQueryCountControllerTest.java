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
package org.hisp.dhis.webapi.controller;

import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.hisp.dhis.test.config.QueryCountDataSourceProxy.countCapturedSqlMatching;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import net.ttddyy.dsproxy.QueryCountHolder;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.test.config.QueryCountDataSourceProxy;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests that a change of the users of an organisation unit by a user manager without ALL looks up
 * the organisation units the user rules check once for all the changed users, not once per user,
 * and costs no more statements per user than before these rules [DHIS2-19071].
 *
 * <p>Hierarchy: country, with the district bo and its chiefdom badjia.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Transactional
@ContextConfiguration(classes = {QueryCountDataSourceProxy.class})
class UserOrgUnitUsersQueryCountControllerTest extends H2ControllerIntegrationTestBase {

  /** Start of every statement that loads organisation units as entities. */
  private static final String ORG_UNIT_SELECT = "from organisationunit ";

  /**
   * Statements per added user before these rules: load its data capture units, roles, role
   * authorities and groups, update it and insert the membership.
   */
  private static final long STATEMENTS_PER_USER = 6;

  private OrganisationUnit bo;

  private OrganisationUnit badjia;

  private int userCount;

  @BeforeEach
  void setUp() {
    OrganisationUnit country = createOrganisationUnit('A');
    manager.save(country);
    bo = createOrganisationUnit('B', country);
    manager.save(bo);
    badjia = createOrganisationUnit('C', bo);
    manager.save(badjia);
  }

  /**
   * With a data view max organisation unit level the manager has one more rule that looks up the
   * data view organisation units the users keep.
   */
  @ParameterizedTest
  @ValueSource(booleans = {false, true})
  void addingUsersToAnOrgUnitLooksUpOrgUnitsOnceForAllUsers(boolean managerWithMaxLevel) {
    User userManager = userManager(managerWithMaxLevel);

    long forOneUser = addToBo(existingUsers(1), userManager).orgUnitSelects();
    long forTenUsers = addToBo(existingUsers(10), userManager).orgUnitSelects();

    assertEquals(forOneUser, forTenUsers);
  }

  @ParameterizedTest
  @CsvSource({"false,10", "false,50", "true,10", "true,50"})
  void addingUsersToAnOrgUnitCostsNoMoreStatementsPerUserThanBefore(
      boolean managerWithMaxLevel, int count) {
    User userManager = userManager(managerWithMaxLevel);

    long forOneUser = addToBo(existingUsers(1), userManager).statements();
    long forMoreUsers = addToBo(existingUsers(count), userManager).statements();

    long perUser = (forMoreUsers - forOneUser) / (count - 1);
    assertTrue(
        perUser <= STATEMENTS_PER_USER,
        "statements per user: %d (1 user: %d, %d users: %d)"
            .formatted(perUser, forOneUser, count, forMoreUsers));
  }

  private User userManager(boolean withMaxLevel) {
    User userManager = createUserWithAuth("usermanager", "F_USER_ADD", "F_ORGANISATIONUNIT_ADD");
    userManager.getOrganisationUnits().add(bo);
    userManager.setDataViewMaxOrganisationUnitLevel(withMaxLevel ? 3 : null);
    userService.updateUser(userManager);
    return userManager;
  }

  /**
   * @param orgUnitSelects the statements that load organisation units as entities
   * @param statements all statements
   */
  private record Counts(long orgUnitSelects, long statements) {}

  /** Counts the statements of adding the given users to bo, as the given user manager. */
  private Counts addToBo(List<User> users, User userManager) {
    dbmsManager.flushSession();
    dbmsManager.clearSession();
    switchContextToUser(userService.getUser(userManager.getUid()));
    dbmsManager.clearSession();
    String additions =
        users.stream()
            .map(user -> "{'id':'%s'}".formatted(user.getUid()))
            .collect(Collectors.joining(","));

    QueryCountDataSourceProxy.clearCapturedSql();
    QueryCountHolder.clear();
    assertStatus(
        HttpStatus.OK,
        POST("/organisationUnits/" + bo.getUid() + "/users", "{'additions':[" + additions + "]}"));
    dbmsManager.flushSession();
    Counts counts =
        new Counts(
            countCapturedSqlMatching(ORG_UNIT_SELECT), QueryCountHolder.getGrandTotal().getTotal());

    switchToAdminUser();
    for (User user : users) {
      assertTrue(userService.getUser(user.getUid()).getOrganisationUnits().contains(bo));
    }
    return counts;
  }

  /**
   * Users inside the manager's scopes, with a data view max organisation unit level within the
   * manager's, so that adding bo is accepted.
   */
  private List<User> existingUsers(int count) {
    return IntStream.range(0, count)
        .mapToObj(
            i -> {
              User user = createUserWithAuth("user" + userCount++);
              user.getOrganisationUnits().add(badjia);
              user.getDataViewOrganisationUnits().add(badjia);
              user.getTeiSearchOrganisationUnits().add(badjia);
              user.setDataViewMaxOrganisationUnitLevel(3);
              userService.updateUser(user);
              return user;
            })
        .toList();
  }
}
