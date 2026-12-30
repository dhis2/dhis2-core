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
package org.hisp.dhis.user.hibernate;

import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nonnull;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.common.hibernate.HibernateIdentifiableObjectStore;
import org.hisp.dhis.security.acl.AclService;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserGroup;
import org.hisp.dhis.user.UserGroupStore;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository("org.hisp.dhis.user.UserGroupStore")
public class HibernateUserGroupStore extends HibernateIdentifiableObjectStore<UserGroup>
    implements UserGroupStore {
  public HibernateUserGroupStore(
      EntityManager entityManager,
      JdbcTemplate jdbcTemplate,
      ApplicationEventPublisher publisher,
      AclService aclService) {
    super(entityManager, jdbcTemplate, publisher, UserGroup.class, aclService, true);
  }

  @Override
  @Nonnull
  public Set<Long> getManagedGroupIds(@Nonnull Collection<Long> userGroupIds) {
    if (userGroupIds.isEmpty()) {
      return Set.of();
    }
    String placeholders = String.join(",", Collections.nCopies(userGroupIds.size(), "?"));
    String sql =
        "select managedgroupid from usergroupmanaged where managedbygroupid in ("
            + placeholders
            + ")";
    return new HashSet<>(jdbcTemplate.queryForList(sql, Long.class, userGroupIds.toArray()));
  }

  @Override
  public boolean addMember(
      @Nonnull UID userGroupUid, @Nonnull UID userUid, @Nonnull UID lastUpdatedByUid) {
    String sql =
        """
        INSERT INTO usergroupmembers (usergroupid, userid)
        SELECT ug.usergroupid, u.userinfoid
        FROM usergroup ug, userinfo u
        WHERE ug.uid = ? AND u.uid = ?
        AND NOT EXISTS (
          SELECT 1 FROM usergroupmembers ugm
          WHERE ugm.usergroupid = ug.usergroupid AND ugm.userid = u.userinfoid
        )
        """;
    boolean changed = jdbcTemplate.update(sql, userGroupUid.getValue(), userUid.getValue()) > 0;
    if (changed) {
      evictUserGroupsCollectionCache(userUid);
      updateLastUpdated(userGroupUid, lastUpdatedByUid);
    }
    return changed;
  }

  private void evictUserGroupsCollectionCache(@Nonnull UID userUid) {
    Long userId =
        jdbcTemplate.queryForObject(
            "SELECT userinfoid FROM userinfo WHERE uid = ?", Long.class, userUid.getValue());
    if (userId != null) {
      getSession()
          .getSessionFactory()
          .getCache()
          .evictCollectionData(User.class.getName() + ".groups", userId);
    }
  }

  @Override
  public void updateLastUpdated(@Nonnull UID userGroupUid, @Nonnull UID lastUpdatedByUid) {
    String sql =
        """
        UPDATE usergroup SET lastupdated = now(),
        lastupdatedby = (SELECT userinfoid FROM userinfo WHERE uid = ?)
        WHERE uid = ?
        """;
    jdbcTemplate.update(sql, lastUpdatedByUid.getValue(), userGroupUid.getValue());
    // Evict from L1 (session) and L2 caches since we bypassed Hibernate's event system.
    // UserGroup and its members collection are both L2-cached via UserGroup.hbm.xml.
    // NOTE: No Redis pub/sub message is published here, so other cluster nodes will retain stale
    // UserGroup entity and members collection data until their L2 TTL expires. A full fix would
    // require publishing via CacheInvalidationMessagePublisher, since PostCacheEventPublisher only
    // fires on Hibernate-managed operations.
    Long id =
        jdbcTemplate.queryForObject(
            "SELECT usergroupid FROM usergroup WHERE uid = ?", Long.class, userGroupUid.getValue());
    getSession().evict(getSession().getReference(UserGroup.class, id));
    getSession().getSessionFactory().getCache().evictEntityData(UserGroup.class, id);
    getSession()
        .getSessionFactory()
        .getCache()
        .evictCollectionData("org.hisp.dhis.user.UserGroup.members", id);
  }

  @Override
  public boolean removeMember(
      @Nonnull UID userGroupUid, @Nonnull UID userUid, @Nonnull UID lastUpdatedByUid) {
    String sql =
        """
        DELETE FROM usergroupmembers
        WHERE usergroupid = (SELECT usergroupid FROM usergroup WHERE uid = ?)
        AND userid = (SELECT userinfoid FROM userinfo WHERE uid = ?)
        """;
    boolean changed = jdbcTemplate.update(sql, userGroupUid.getValue(), userUid.getValue()) > 0;
    if (changed) {
      evictUserGroupsCollectionCache(userUid);
      updateLastUpdated(userGroupUid, lastUpdatedByUid);
    }
    return changed;
  }

  @Nonnull
  @Override
  public List<UserGroup> getManagingGroupsForUpdate(@Nonnull UserGroup userGroup) {
    // The refresh drops changes that are not flushed
    getSession().flush();
    // The order is the one of removeFromSharing, which makes a deadlock less likely
    String sql =
        """
        select count(*) from (
          select uid from usergroup
          where usergroupid = :id
          or usergroupid in (select managedbygroupid from usergroupmanaged where managedgroupid = :id)
          or jsonb_exists(jsonb_extract_path(sharing, 'userGroups'), :uid)
          order by uid
          for update
        ) locked
        """;
    getSession()
        .createNativeQuery(sql)
        .setParameter("id", userGroup.getId())
        .setParameter("uid", userGroup.getUid())
        .getSingleResult();

    // Not the collection of the entity: another transaction can have changed the links
    @SuppressWarnings("unchecked")
    List<String> managingGroupUids =
        getSession()
            .createNativeQuery(
                """
                select uid from usergroup
                where usergroupid in (select managedbygroupid from usergroupmanaged where managedgroupid = :id)
                order by uid
                for update
                """)
            .setParameter("id", userGroup.getId())
            .getResultList();
    List<UserGroup> managingGroups = getByUidNoAcl(managingGroupUids);
    managingGroups.forEach(getSession()::refresh);
    return managingGroups;
  }

  @Override
  public void removeAllMemberships(@Nonnull UID userUid) {
    jdbcTemplate.update(
        "DELETE FROM usergroupmembers WHERE userid = (SELECT userinfoid FROM userinfo WHERE uid = ?)",
        userUid.getValue());
  }
}
