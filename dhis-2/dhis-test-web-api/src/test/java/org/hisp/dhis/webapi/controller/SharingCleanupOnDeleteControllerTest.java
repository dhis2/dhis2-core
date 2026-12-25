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

import static org.awaitility.Awaitility.await;
import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.hibernate.CacheMode;
import org.hibernate.Session;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.constant.Constant;
import org.hisp.dhis.dataelement.DataElementOperand;
import org.hisp.dhis.dataset.DataSet;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.sharing.AccessObject;
import org.hisp.dhis.system.deletion.DeletionHandler;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonWebMessage;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserGroup;
import org.hisp.dhis.user.UserGroupService;
import org.hisp.dhis.user.UserGroupStore;
import org.hisp.dhis.user.UserRole;
import org.hisp.dhis.user.sharing.Sharing;
import org.hisp.dhis.user.sharing.UserAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Tests that a user or user group is removed from the sharing of all objects when it is deleted.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@ContextConfiguration(classes = SharingCleanupOnDeleteControllerTest.FailingHandlerConfig.class)
class SharingCleanupOnDeleteControllerTest extends PostgresControllerIntegrationTestBase {

  static class FailingHandlerConfig {
    @Bean
    DeletionHandler failingDeletionHandler() {
      return new DeletionHandler() {
        @Override
        protected void register() {
          whenDeleting(
              User.class,
              user -> {
                if (FAILING.equals(user.getSurname())) throw new IllegalStateException(FAILING);
              });
        }
      };
    }
  }

  private static final String FAILING = "failing";

  @Autowired private UserGroupService userGroupService;

  @Autowired private UserGroupStore userGroupStore;

  @Autowired private EntityManagerFactory entityManagerFactory;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private TransactionTemplate transactionTemplate;

  private String deletedUser;
  private String keptUser;
  private String deletedGroup;
  private String keptGroup;
  private String dataSetId;

  @BeforeEach
  void setUp() {
    deletedUser = createAndAddUser("deleted").getUid();
    keptUser = createAndAddUser("kept").getUid();
    deletedGroup = createGroup("deleted", "", "");
    keptGroup = createGroup("kept", "", "");
    dataSetId =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/dataSets",
                "{'name':'DS','shortName':'DS','periodType':'Monthly','sharing':%s}"
                    .formatted(sharing(Set.of(deletedUser, keptUser), deletedGroup, keptGroup))));
  }

  @AfterEach
  void tearDown() {
    // the reset of the database after a test cannot delete user groups that manage others
    jdbcTemplate.update("delete from usergroupmanaged");
  }

  @ParameterizedTest
  @CsvSource({
    "users,endpoint",
    "users,import",
    "users,service",
    "userGroups,endpoint",
    "userGroups,import",
    "userGroups,service"
  })
  @DisplayName("A deleted user or user group is removed from the sharing, and nothing else is")
  void testDelete(String type, String deletedWith) {
    DataSet dataSet = getStored(DataSet.class, dataSetId);
    String owner = dataSet.getSharing().getOwner();
    putInSecondLevelCache(dataSet);

    delete(type, deletedWith);

    manager.clear();
    Sharing cached = manager.get(DataSet.class, dataSet.getId()).getSharing();
    assertFalse(cached.getUsers().containsKey(deletedUser) && "users".equals(type));
    assertFalse(cached.getUserGroups().containsKey(deletedGroup) && "userGroups".equals(type));
    if ("users".equals(type)) {
      assertShared(DataSet.class, dataSetId, Set.of(keptUser), Set.of(deletedGroup, keptGroup));
    } else {
      assertShared(DataSet.class, dataSetId, Set.of(deletedUser, keptUser), Set.of(keptGroup));
    }
    Sharing after = getStored(DataSet.class, dataSetId).getSharing();
    assertEquals(owner, after.getOwner());
    assertEquals("rw------", after.getPublicAccess());

    String json = GET("/dataSets/{id}", dataSetId).content(HttpStatus.OK).toJson();
    assertStatus(HttpStatus.OK, PUT("/dataSets/" + dataSetId, json));
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("A copy of an object that was read before the delete cannot be saved after it")
  void testDelete_SaveOfOldCopy(String type) {
    String oldCopy = GET("/dataSets/{id}", dataSetId).content(HttpStatus.OK).toJson();
    delete(type, "endpoint");

    JsonWebMessage response =
        PUT("/dataSets/" + dataSetId, oldCopy)
            .content(HttpStatus.CONFLICT)
            .as(JsonWebMessage.class);

    assertNotNull(response.findErrorReport(ErrorCode.E5002));
    if ("users".equals(type)) {
      assertShared(DataSet.class, dataSetId, Set.of(keptUser), Set.of(deletedGroup, keptGroup));
    } else {
      assertShared(DataSet.class, dataSetId, Set.of(deletedUser, keptUser), Set.of(keptGroup));
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("Objects that are not shared with the deleted user or user group are not written")
  void testDelete_OtherObjectsNotWritten(String type) {
    String other =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/dataSets",
                "{'name':'Other','shortName':'Other','periodType':'Monthly','sharing':%s}"
                    .formatted(sharing(Set.of(keptUser), keptGroup))));
    String version = getRowVersion("dataset", other);

    delete(type, "endpoint");

    assertEquals(version, getRowVersion("dataset", other));
  }

  @ParameterizedTest
  @CsvSource({"users,endpoint", "users,import", "userGroups,endpoint", "userGroups,import"})
  @DisplayName("A user or user group that cannot be deleted stays in the sharing")
  void testDelete_Refused(String type, String deletedWith) {
    boolean isUser = "users".equals(type);
    String id = isUser ? deletedUser : deletedGroup;
    if (isUser) {
      jdbcTemplate.update(
          "update dataset set userid = (select userinfoid from userinfo where uid = ?) where uid = ?",
          deletedUser,
          dataSetId);
    } else {
      assertStatus(HttpStatus.NO_CONTENT, POST("/configuration/feedbackRecipients", deletedGroup));
    }

    JsonWebMessage response =
        ("endpoint".equals(deletedWith)
                ? DELETE("/" + type + "/" + id)
                : POST("/metadata?importStrategy=DELETE", ids(type, id)))
            .content(HttpStatus.CONFLICT)
            .as(JsonWebMessage.class);

    assertTrue(response.toJson().contains(ErrorCode.E4030.name()), response.toJson());
    assertStatus(HttpStatus.OK, GET("/" + type + "/{id}", id));
    assertShared(
        DataSet.class, dataSetId, Set.of(deletedUser, keptUser), Set.of(deletedGroup, keptGroup));
  }

  @Test
  @DisplayName("A user group can be deleted by a user who cannot read its managing group")
  void testDelete_ManagedUserGroupUnreadableManager() {
    String manager =
        createGroup(
            "manager",
            ids(deletedGroup),
            sharing(Set.of(), deletedGroup).replace("rw------", "--------"));
    switchToNewUser("deleter", "F_USERGROUP_DELETE", "F_USERGROUP_PUBLIC_ADD");
    assertStatus(HttpStatus.NOT_FOUND, GET("/userGroups/{id}", manager));

    delete("userGroups", "endpoint");

    assertShared(UserGroup.class, manager, Set.of(), Set.of());
    assertEquals(Set.of(), getManaged(manager));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("A user group and its managing group can be deleted in one transaction")
  void testDelete_ManagedUserGroupAndManager(boolean isManagerFirst) {
    String manager = createGroup("manager", ids(deletedGroup), sharing(Set.of(), deletedGroup));
    transactionTemplate.executeWithoutResult(
        status -> {
          UserGroup managed = getStored(UserGroup.class, deletedGroup);
          UserGroup managing = managed.getManagedByGroups().iterator().next();
          assertEquals(1, managing.getManagedGroups().size());
          userGroupService.deleteUserGroup(isManagerFirst ? managing : managed);
          entityManager.flush();
          userGroupService.deleteUserGroup(isManagerFirst ? managed : managing);
        });

    assertStatus(HttpStatus.NOT_FOUND, GET("/userGroups/{id}", manager));
    assertStatus(HttpStatus.NOT_FOUND, GET("/userGroups/{id}", deletedGroup));
  }

  @Test
  @DisplayName("A user group that manages the deleted user group does not stay shared with it")
  void testDelete_ManagedUserGroup() {
    String manager =
        createGroup("manager", ids(deletedGroup), sharing(Set.of(), deletedGroup, keptGroup));

    delete("userGroups", "endpoint");

    assertShared(UserGroup.class, manager, Set.of(), Set.of(keptGroup));
    assertEquals(Set.of(), getManaged(manager));
  }

  @ParameterizedTest
  @ValueSource(strings = {"endpoint", "import", "service"})
  @DisplayName("A managing group without sharing does not get one")
  void testDelete_ManagedUserGroupWithoutSharing(String deletedWith) {
    String manager = createGroup("manager", ids(deletedGroup), "");
    jdbcTemplate.update("update usergroup set sharing = null where uid = ?", manager);
    assertStatus(HttpStatus.OK, POST("/maintenance?cacheClear=true"));
    this.manager.clear();

    delete("userGroups", deletedWith);

    assertEquals(
        1,
        jdbcTemplate.queryForObject(
            "select count(*) from usergroup where uid = ? and sharing is null",
            Integer.class,
            manager));
    assertEquals(Set.of(), getManaged(manager));
  }

  @ParameterizedTest
  @ValueSource(strings = {"endpoint", "import", "service"})
  @DisplayName("A managing group counts as updated when a group that it manages is deleted")
  void testDelete_ManagedUserGroupUpdatesManager(String deletedWith) {
    String manager = createGroup("manager", ids(deletedGroup), "");
    String other = createGroup("other", ids(keptGroup), "");
    jdbcTemplate.update("update usergroup set lastupdated = '2020-01-01', lastupdatedby = null");
    assertStatus(HttpStatus.OK, POST("/maintenance?cacheClear=true"));
    this.manager.clear();

    delete("userGroups", deletedWith);

    this.manager.clear();
    String updated =
        GET("/userGroups?filter=lastUpdated:gt:2020-01-02&fields=id,lastUpdatedBy[id]")
            .content(HttpStatus.OK)
            .toJson();
    assertTrue(updated.contains(manager), updated);
    assertTrue(updated.contains(getCurrentUser().getUid()), updated);
    assertFalse(updated.contains(other), updated);
  }

  @Test
  @DisplayName("A loaded user role without sharing is not written")
  void testDelete_UserRoleWithoutSharing() {
    String role = userService.getUser(deletedUser).getUserRoles().iterator().next().getUid();
    jdbcTemplate.update("update userrole set sharing = null where uid = ?", role);
    assertStatus(HttpStatus.OK, POST("/maintenance?cacheClear=true"));
    manager.clear();
    String version = getRowVersion("userrole", role);

    transactionTemplate.executeWithoutResult(
        status -> {
          getStored(UserRole.class, role);
          delete("users", "service");
        });

    assertEquals(version, getRowVersion("userrole", role));
  }

  @Test
  @DisplayName("Managing user groups do not stay shared with any of the deleted user groups")
  void testDelete_ManagedUserGroupsInOneImport() {
    String second = createGroup("second", "", "");
    String third = createGroup("third", "", "");
    String sharing = sharing(Set.of(), deletedGroup, second, third, keptGroup);
    // the first deletes load the inner manager, the last one changes it
    String inner = createGroup("inner", ids(third), sharing);
    String outer = createGroup("outer", ids(deletedGroup, second, inner), sharing);

    assertStatus(
        HttpStatus.OK,
        POST(
            "/metadata?importStrategy=DELETE",
            "{'userGroups':%s}".formatted(ids(deletedGroup, second, third))));

    assertShared(UserGroup.class, outer, Set.of(), Set.of(keptGroup));
    assertShared(UserGroup.class, inner, Set.of(), Set.of(keptGroup));
    assertEquals(Set.of(inner), getManaged(outer));
    assertEquals(Set.of(), getManaged(inner));
  }

  @ParameterizedTest
  @ValueSource(strings = {"endpoint", "import", "service"})
  @DisplayName("A user group that is shared with itself can be deleted")
  void testDelete_UserGroupSharedWithItself(String deletedWith) {
    assertStatus(
        HttpStatus.OK,
        PATCH(
            "/userGroups/" + deletedGroup,
            "[{'op':'replace','path':'/sharing','value':%s}]"
                .formatted(sharing(Set.of(deletedUser), deletedGroup))));

    delete("userGroups", deletedWith);

    assertStatus(HttpStatus.NOT_FOUND, GET("/userGroups/{id}", deletedGroup));
    assertShared(DataSet.class, dataSetId, Set.of(deletedUser, keptUser), Set.of(keptGroup));
  }

  @Test
  @DisplayName("A user group does not stay shared with a deleted user who is a member of it")
  void testDelete_MemberOfSharedUserGroup() {
    String group = createGroup("shared", "", sharing(Set.of(deletedUser, keptUser)));
    assertStatus(HttpStatus.OK, POST("/userGroups/" + group + "/users/" + deletedUser));

    delete("users", "endpoint");

    assertShared(UserGroup.class, group, Set.of(keptUser), Set.of());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("A change of the sharing by another transaction is not undone by the delete")
  void testDelete_ConcurrentSharingChange(boolean isChangedAfterDelete) {
    transactionTemplate.executeWithoutResult(
        status -> {
          DataSet dataSet = getStored(DataSet.class, dataSetId);
          assertEquals(2, dataSet.getSharing().getUsers().size());
          inNewTransaction(
              "update dataset set sharing = jsonb_set(sharing, '{users}', (sharing->'users') - '%s') where uid = ?"
                  .formatted(keptUser),
              dataSetId);

          delete("users", "service");
          if (isChangedAfterDelete) dataSet.setName("renamed");
        });

    // the session of the test does not see the other change
    entityManager.clear();
    assertShared(DataSet.class, dataSetId, Set.of(), Set.of(deletedGroup, keptGroup));
  }

  @Test
  @DisplayName("A loaded object does not bring back an entry that another transaction removed")
  void testDelete_ConcurrentRemovalOfSameEntry() {
    transactionTemplate.executeWithoutResult(
        status -> {
          DataSet dataSet = getStored(DataSet.class, dataSetId);
          inNewTransaction(
              "update dataset set sharing = jsonb_set(sharing, '{users}', (sharing->'users') - '%s') where uid = ?"
                  .formatted(deletedUser),
              dataSetId);

          delete("users", "service");
          dataSet.setName("renamed");
        });

    assertEquals("renamed", getStored(DataSet.class, dataSetId).getName());
    assertShared(DataSet.class, dataSetId, Set.of(keptUser), Set.of(deletedGroup, keptGroup));
  }

  @Test
  @DisplayName("A loaded object that another transaction deleted does not disturb the delete")
  void testDelete_LoadedObjectDeletedConcurrently() {
    transactionTemplate.executeWithoutResult(
        status -> {
          getStored(DataSet.class, dataSetId);
          inNewTransaction("delete from dataset where uid = ?", dataSetId);
          delete("users", "service");
        });

    assertStatus(HttpStatus.NOT_FOUND, GET("/users/{id}", deletedUser));
  }

  @Test
  @DisplayName("A change of the sharing of a managing group is not undone by the delete")
  void testDelete_ManagedUserGroupConcurrentSharingChange() {
    String manager =
        createGroup("manager", ids(deletedGroup), sharing(Set.of(keptUser), keptGroup));
    transactionTemplate.executeWithoutResult(
        status -> {
          getStored(UserGroup.class, manager);
          inNewTransaction(
              "update usergroup set sharing = jsonb_set(sharing, '{users}', (sharing->'users') - '%s') where uid = ?"
                  .formatted(keptUser),
              manager);
          delete("userGroups", "service");
        });

    // the session of the test does not see the other change
    entityManager.clear();
    assertShared(UserGroup.class, manager, Set.of(), Set.of(keptGroup));
    assertEquals(Set.of(), getManaged(manager));
  }

  @Test
  @DisplayName("A group that does not manage the deleted group any more is not written")
  void testDelete_ManagedUserGroupConcurrentUnlink() {
    String manager = createGroup("manager", ids(deletedGroup), "");
    String version = getRowVersion("usergroup", manager);
    transactionTemplate.executeWithoutResult(
        status -> {
          UserGroup managed = getStored(UserGroup.class, deletedGroup);
          assertEquals(1, managed.getManagedByGroups().size());
          inNewTransaction(
              "delete from usergroupmanaged where managedgroupid = ?", managed.getId());
          userGroupService.deleteUserGroup(managed);
        });

    assertEquals(version, getRowVersion("usergroup", manager));
  }

  @ParameterizedTest
  @ValueSource(strings = {"uid", "surname"})
  @DisplayName("A user that an import cannot delete keeps the sharing")
  void testDelete_ImportFailsForUser(String property) {
    String user = "uid".equals(property) ? "1badUid" : deletedUser;
    jdbcTemplate.update(
        "update userinfo set %s = ? where uid = ?".formatted(property),
        "uid".equals(property) ? user : FAILING,
        deletedUser);
    manager.clear();
    DataSet dataSet = getStored(DataSet.class, dataSetId);
    dataSet.getSharing().getUsers().remove(deletedUser);
    dataSet.getSharing().addUserAccess(new UserAccess("rw------", user));
    manager.updateNoAcl(dataSet);
    assertStatus(HttpStatus.OK, POST("/maintenance?cacheClear=true"));
    manager.clear();
    String stored = getStoredSharing();

    assertEquals(
        HttpStatus.CONFLICT, POST("/metadata?importStrategy=DELETE", ids("users", user)).status());

    manager.clear();
    assertNotNull(getStored(User.class, user));
    assertEquals(stored, getStoredSharing());
    assertEquals(
        Set.of(user, keptUser),
        Set.copyOf(
            GET("/dataSets/{id}?fields=sharing", dataSetId)
                .content(HttpStatus.OK)
                .getObject("sharing")
                .getObject("users")
                .names()));
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("An import that also changes a cached object does not store the entry again")
  void testDelete_ImportChangesCachedObject(String type) {
    String dataElement =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/dataElements",
                "{'name':'E','shortName':'E','valueType':'NUMBER','domainType':'AGGREGATE','aggregationType':'SUM'}"));
    String cached =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/dataSets",
                "{'name':'DS2','shortName':'DS2','periodType':'Monthly','dataSetElements':[{'dataElement':{'id':'%s'}}],'sharing':%s}"
                    .formatted(
                        dataElement,
                        sharing(Set.of(deletedUser, keptUser), deletedGroup, keptGroup))));
    putInSecondLevelCache(getStored(DataSet.class, cached));

    String deleted = "users".equals(type) ? deletedUser : deletedGroup;
    assertStatus(
        HttpStatus.OK,
        POST(
            "/metadata?importStrategy=DELETE",
            "{'%s':%s,'dataElements':%s}".formatted(type, ids(deleted), ids(dataElement))));

    manager.clear();
    assertEquals(0, countSharedWith(cached, type, deleted));
    JsonObject dataSet =
        GET("/dataSets/{id}?fields=sharing,dataSetElements", cached).content(HttpStatus.OK);
    assertEquals(0, dataSet.getArray("dataSetElements").size());
    assertEquals(
        List.of("users".equals(type) ? keptUser : keptGroup),
        dataSet.getObject("sharing").getObject(type).names());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("A cached object that is loaded after the delete does not have the entry")
  void testDelete_CachedObjectLoadedAfterDelete(boolean isCachedAgainByOther) {
    DataSet stored = getStored(DataSet.class, dataSetId);
    putInSecondLevelCache(stored);
    // a transaction reads only what older sessions put into the cache
    EntityManager olderSession = entityManagerFactory.createEntityManager();
    await().pollDelay(10, TimeUnit.MILLISECONDS).until(() -> true);
    try {
      transactionTemplate.executeWithoutResult(
          status -> {
            delete("users", "service");
            if (isCachedAgainByOther) olderSession.find(DataSet.class, stored.getId());
            DataSet dataSet = manager.get(DataSet.class, stored.getId());
            assertEntries(Set.of(keptUser), dataSet.getSharing().getUsers());
            dataSet.setName("renamed");
          });
    } finally {
      olderSession.close();
    }

    manager.clear();
    assertEquals(0, countSharedWith(dataSetId, "users", deletedUser));
    // by ID, so from the cache if it has the data set
    DataSet dataSet = manager.get(DataSet.class, stored.getId());
    assertEquals("renamed", dataSet.getName());
    assertEntries(Set.of(keptUser), dataSet.getSharing().getUsers());
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("The session uses the second-level cache again after the transaction")
  void testDelete_CacheModeIsRestored(boolean isRolledBack) {
    Session session = entityManager.unwrap(Session.class);
    transactionTemplate.executeWithoutResult(
        status -> {
          delete("users", "service");
          delete("userGroups", "service");
          if (isRolledBack) status.setRollbackOnly();
        });

    assertEquals(CacheMode.NORMAL, session.getCacheMode());
  }

  @Test
  @DisplayName("A group that manages the deleted group since a moment does not prevent the delete")
  void testDelete_ManagedUserGroupConcurrentLink() {
    String manager = createGroup("manager", "", "");
    transactionTemplate.executeWithoutResult(
        status -> {
          UserGroup managed = getStored(UserGroup.class, deletedGroup);
          assertEquals(0, managed.getManagedByGroups().size());
          inNewTransaction(
              "insert into usergroupmanaged (managedbygroupid, managedgroupid) select usergroupid, ? from usergroup where uid = ?",
              managed.getId(),
              manager);
          userGroupService.deleteUserGroup(managed);
        });

    assertEquals(Set.of(), getManaged(manager));
    assertStatus(HttpStatus.NOT_FOUND, GET("/userGroups/{id}", deletedGroup));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("A user and a user group can be deleted at the same time")
  void testDelete_UserAndUserGroupConcurrently(boolean isMember) {
    String shared =
        createGroup("shared", "", sharing(Set.of(deletedUser, keptUser), deletedGroup, keptGroup));
    String constant =
        assertStatus(
            HttpStatus.CREATED,
            POST(
                "/constants",
                "{'name':'C','shortName':'C','value':1,'sharing':%s}"
                    .formatted(sharing(Set.of(deletedUser, keptUser), deletedGroup, keptGroup))));
    if (isMember) {
      assertStatus(HttpStatus.OK, POST("/userGroups/" + deletedGroup + "/users/" + deletedUser));
    }
    manager.clear();
    SecurityContext context = SecurityContextHolder.getContext();

    CompletableFuture<Boolean> userDelete =
        transactionTemplate.execute(
            status -> {
              // the group delete has its first locks when the user delete starts
              userGroupStore.getManagingGroupsForUpdate(getStored(UserGroup.class, deletedGroup));
              int groupDelete = getBackendPid();
              AtomicInteger otherDelete = new AtomicInteger();
              CompletableFuture<Boolean> other =
                  CompletableFuture.supplyAsync(
                      () -> {
                        SecurityContextHolder.setContext(context);
                        try {
                          return transactionTemplate.execute(
                              otherStatus -> {
                                otherDelete.set(getBackendPid());
                                return userService.deleteUser(UID.of(deletedUser));
                              });
                        } finally {
                          SecurityContextHolder.clearContext();
                        }
                      });
              await()
                  .atMost(10, TimeUnit.SECONDS)
                  .until(() -> other.isDone() || isBlockedBy(otherDelete.get(), groupDelete));
              delete("userGroups", "service");
              return other;
            });

    assertTrue(userDelete.join());
    assertShared(UserGroup.class, shared, Set.of(keptUser), Set.of(keptGroup));
    assertShared(Constant.class, constant, Set.of(keptUser), Set.of(keptGroup));
    assertShared(DataSet.class, dataSetId, Set.of(keptUser), Set.of(keptGroup));
  }

  @Test
  @DisplayName("A delete locks all user groups that it changes before it changes one of them")
  void testDelete_ManagedUserGroupLocksAll() {
    String manager = createGroup("manager", ids(deletedGroup), "");
    String shared = createGroup("shared", "", sharing(Set.of(), deletedGroup));
    String other = createGroup("other", "", sharing(Set.of(), keptGroup));
    transactionTemplate.executeWithoutResult(
        status -> {
          UserGroup managed = getStored(UserGroup.class, deletedGroup);
          assertEquals(
              List.of(manager),
              userGroupStore.getManagingGroupsForUpdate(managed).stream()
                  .map(UserGroup::getUid)
                  .toList());
          assertFalse(isUnlocked(manager));
          assertFalse(isUnlocked(shared));
          assertFalse(isUnlocked(deletedGroup));
          assertTrue(isUnlocked(other));
        });
  }

  @Test
  @DisplayName("lastUpdated of a managing group does not go back after another transaction")
  void testDelete_ManagedUserGroupConcurrentUpdate() {
    String manager = createGroup("manager", ids(deletedGroup), "");
    Date otherUpdate =
        transactionTemplate.execute(
            status -> {
              getStored(UserGroup.class, manager);
              Date now = new Date();
              inNewTransaction("update usergroup set lastupdated = ? where uid = ?", now, manager);
              delete("userGroups", "service");
              return now;
            });

    entityManager.clear();
    Date lastUpdated = getStored(UserGroup.class, manager).getLastUpdated();
    assertFalse(lastUpdated.before(otherUpdate), lastUpdated + " is before " + otherUpdate);
  }

  @Test
  @DisplayName("A managing group that is not in the session any more does not stay shared")
  void testDelete_ManagedUserGroupDetachedManager() {
    String manager =
        createGroup(
            "manager", ids(deletedGroup), sharing(Set.of(keptUser), deletedGroup, keptGroup));
    transactionTemplate.executeWithoutResult(
        status -> {
          UserGroup managing =
              getStored(UserGroup.class, deletedGroup).getManagedByGroups().iterator().next();
          assertEquals(1, managing.getManagedGroups().size());
          entityManager.detach(managing);
          delete("userGroups", "service");
        });

    assertShared(UserGroup.class, manager, Set.of(keptUser), Set.of(keptGroup));
    assertEquals(Set.of(), getManaged(manager));
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  @DisplayName("A loaded managing group does not manage the deleted group any more")
  void testDelete_ManagedUserGroupLoadedManager(boolean isPendingLink) {
    String manager =
        createGroup("manager", isPendingLink ? "" : ids(deletedGroup), sharing(Set.of()));
    transactionTemplate.executeWithoutResult(
        status -> {
          UserGroup managing = getStored(UserGroup.class, manager);
          if (isPendingLink) {
            managing.addManagedGroup(getStored(UserGroup.class, deletedGroup));
          }
          assertEquals(1, managing.getManagedGroups().size());
          delete("userGroups", "service");
          assertEquals(Set.of(), managing.getManagedGroups());
        });

    assertEquals(Set.of(), getManaged(manager));
    assertStatus(HttpStatus.NOT_FOUND, GET("/userGroups/{id}", deletedGroup));
  }

  @ParameterizedTest
  @ValueSource(strings = {"users", "userGroups"})
  @DisplayName("The sharing stays when the delete is rolled back")
  void testDelete_RolledBack(String type) {
    transactionTemplate.executeWithoutResult(
        status -> {
          delete(type, "service");
          status.setRollbackOnly();
        });

    manager.clear();
    String id = "users".equals(type) ? deletedUser : deletedGroup;
    assertStatus(HttpStatus.OK, GET("/" + type + "/{id}", id));
    assertShared(
        DataSet.class, dataSetId, Set.of(deletedUser, keptUser), Set.of(deletedGroup, keptGroup));
  }

  @Test
  @DisplayName("A loaded object without a UID of its own does not disturb the delete")
  void testDelete_LoadedDataElementOperand() {
    transactionTemplate.executeWithoutResult(
        status -> {
          manager.save(new DataElementOperand());
          delete("users", "service");
        });

    assertShared(DataSet.class, dataSetId, Set.of(keptUser), Set.of(deletedGroup, keptGroup));
  }

  @Test
  @DisplayName("A loaded object without sharing is not written")
  void testDelete_LoadedObjectWithoutSharing() {
    String other = createDataSet("Other");
    jdbcTemplate.update("update dataset set sharing = null where uid = ?", other);
    assertStatus(HttpStatus.OK, POST("/maintenance?cacheClear=true"));

    transactionTemplate.executeWithoutResult(
        status -> {
          getStored(DataSet.class, other);
          delete("users", "service");
        });

    assertEquals(
        1,
        jdbcTemplate.queryForObject(
            "select count(*) from dataset where uid = ? and sharing is null",
            Integer.class,
            other));
  }

  @Test
  @DisplayName("A loaded object that is read-only does not bring back the entry")
  void testDelete_LoadedReadOnlyObject() {
    transactionTemplate.executeWithoutResult(
        status -> {
          DataSet dataSet = getStored(DataSet.class, dataSetId);
          Session session = entityManager.unwrap(Session.class);
          session.setReadOnly(dataSet, true);
          delete("users", "service");
          assertEntries(Set.of(keptUser), dataSet.getSharing().getUsers());
          session.setReadOnly(dataSet, false);
          dataSet.setName("renamed");
        });

    assertEquals("renamed", getStored(DataSet.class, dataSetId).getName());
    assertShared(DataSet.class, dataSetId, Set.of(keptUser), Set.of(deletedGroup, keptGroup));
  }

  @Test
  @DisplayName("A change of a loaded object that is not flushed yet is kept")
  void testDelete_PendingSharingChange() {
    transactionTemplate.executeWithoutResult(
        status -> {
          // a map that cannot be changed
          getStored(DataSet.class, dataSetId)
              .getSharing()
              .setUsers(
                  Map.of(
                      keptUser, new UserAccess("r-------", keptUser),
                      deletedUser, new UserAccess("r-------", deletedUser)));
          delete("users", "service");
        });

    assertShared(DataSet.class, dataSetId, Set.of(keptUser), Set.of(deletedGroup, keptGroup));
    assertEquals(
        "r-------",
        getStored(DataSet.class, dataSetId).getSharing().getUsers().get(keptUser).getAccess());
  }

  private String createDataSet(String name) {
    return assertStatus(
        HttpStatus.CREATED,
        POST(
            "/dataSets",
            "{'name':'%1$s','shortName':'%1$s','periodType':'Monthly','sharing':%2$s}"
                .formatted(name, sharing(Set.of()))));
  }

  private void inNewTransaction(String sql, Object... args) {
    TransactionTemplate newTransaction =
        new TransactionTemplate(
            transactionTemplate.getTransactionManager(),
            new DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRES_NEW));
    newTransaction.executeWithoutResult(status -> jdbcTemplate.update(sql, args));
  }

  private int getBackendPid() {
    return jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class);
  }

  private boolean isBlockedBy(int waiting, int blocking) {
    return Boolean.TRUE.equals(
        jdbcTemplate.queryForObject(
            "select ? = any (pg_blocking_pids(?))", Boolean.class, blocking, waiting));
  }

  private boolean isUnlocked(String userGroup) {
    TransactionTemplate newTransaction =
        new TransactionTemplate(
            transactionTemplate.getTransactionManager(),
            new DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRES_NEW));
    return newTransaction.execute(
        status ->
            !jdbcTemplate
                .queryForList(
                    "select uid from usergroup where uid = ? for update skip locked", userGroup)
                .isEmpty());
  }

  private void delete(String type, String deletedWith) {
    boolean isUser = "users".equals(type);
    String id = isUser ? deletedUser : deletedGroup;
    switch (deletedWith) {
      case "endpoint" -> assertStatus(HttpStatus.OK, DELETE("/" + type + "/" + id));
      case "import" ->
          assertStatus(HttpStatus.OK, POST("/metadata?importStrategy=DELETE", ids(type, id)));
      default -> {
        if (isUser) {
          assertTrue(userService.deleteUser(UID.of(id)));
        } else {
          userGroupService.deleteUserGroup(userGroupService.getUserGroup(id));
        }
      }
    }
  }

  private String getStoredSharing() {
    return String.valueOf(
        jdbcTemplate.queryForObject(
            "select sharing from dataset where uid = ?", Object.class, dataSetId));
  }

  private int countSharedWith(String dataSet, String type, String uid) {
    return jdbcTemplate.queryForObject(
        "select count(*) from dataset where uid = ? and jsonb_exists(jsonb_extract_path(sharing, ?), ?)",
        Integer.class,
        dataSet,
        type,
        uid);
  }

  /** A read by ID uses the cache, a read by UID does not. */
  private void putInSecondLevelCache(DataSet dataSet) {
    manager.clear();
    assertEquals(2, manager.get(DataSet.class, dataSet.getId()).getSharing().getUsers().size());
    manager.clear();
  }

  private String createGroup(String name, String managedGroups, String sharing) {
    return assertStatus(
        HttpStatus.CREATED,
        POST(
            "/userGroups",
            "{'name':'%s'%s%s}"
                .formatted(
                    name,
                    managedGroups.isEmpty() ? "" : ",'managedGroups':" + managedGroups,
                    sharing.isEmpty() ? "" : ",'sharing':" + sharing)));
  }

  private static String sharing(Set<String> users, String... userGroups) {
    return "{'public':'rw------','users':%s,'userGroups':%s}"
        .formatted(entries(users), entries(Set.of(userGroups)));
  }

  private static String entries(Set<String> ids) {
    return "{"
        + String.join(
            ",", ids.stream().map("'%1$s':{'id':'%1$s','access':'rw------'}"::formatted).toList())
        + "}";
  }

  private static String ids(String type, String id) {
    return "{'%s':%s}".formatted(type, ids(id));
  }

  private static String ids(String... ids) {
    return "[" + String.join(",", Stream.of(ids).map("{'id':'%s'}"::formatted).toList()) + "]";
  }

  /** Reads the entity, as the API cannot show the sharing with a deleted user group. */
  private <T extends IdentifiableObject> T getStored(Class<T> type, String id) {
    return manager.getNoAcl(type, id);
  }

  private void assertShared(
      Class<? extends IdentifiableObject> type,
      String id,
      Set<String> users,
      Set<String> userGroups) {
    // first what the session has, then what the database has
    assertEntries(users, getStored(type, id).getSharing().getUsers());
    assertEntries(userGroups, getStored(type, id).getSharing().getUserGroups());
    manager.clear();
    assertEntries(users, getStored(type, id).getSharing().getUsers());
    assertEntries(userGroups, getStored(type, id).getSharing().getUserGroups());
  }

  private static void assertEntries(Set<String> uids, Map<String, ? extends AccessObject> entries) {
    assertEquals(uids, entries.keySet());
  }

  private Set<String> getManaged(String userGroup) {
    return Set.copyOf(
        jdbcTemplate.queryForList(
            """
            select managed.uid from usergroupmanaged m
            join usergroup managed on managed.usergroupid = m.managedgroupid
            join usergroup manager on manager.usergroupid = m.managedbygroupid
            where manager.uid = ?""",
            String.class,
            userGroup));
  }

  private String getRowVersion(String table, String uid) {
    return jdbcTemplate.queryForObject(
        "select xmin::text from %s where uid = ?".formatted(table), String.class, uid);
  }
}
