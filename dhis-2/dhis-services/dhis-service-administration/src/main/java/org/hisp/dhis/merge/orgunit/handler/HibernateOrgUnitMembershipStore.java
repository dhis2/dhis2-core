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
package org.hisp.dhis.merge.orgunit.handler;

import com.google.common.collect.Lists;
import jakarta.persistence.EntityManager;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.hibernate.Session;
import org.hibernate.cache.spi.access.CollectionDataAccess;
import org.hibernate.cache.spi.access.SoftLock;
import org.hibernate.engine.spi.SessionImplementor;
import org.hibernate.persister.collection.CollectionPersister;
import org.hibernate.query.NativeQuery;
import org.hisp.dhis.common.IdentifiableObject;
import org.hisp.dhis.common.event.CollectionRowsChangedEvent;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Repository;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Repository("org.hisp.dhis.merge.orgunit.handler.OrgUnitMembershipStore")
@RequiredArgsConstructor
public class HibernateOrgUnitMembershipStore implements OrgUnitMembershipStore {
  /** Each ID is a bind parameter, and PostgreSQL allows 65535 of them in a statement. */
  private static final int OWNER_BATCH_SIZE = 10_000;

  private final EntityManager entityManager;

  private final ApplicationEventPublisher eventPublisher;

  @Override
  public void moveMemberships(
      OrgUnitMembership membership,
      Collection<? extends IdentifiableObject> owners,
      Collection<OrganisationUnit> sources,
      OrganisationUnit target) {
    if (owners.isEmpty()) {
      return;
    }

    List<Long> ownerIds = owners.stream().map(IdentifiableObject::getId).toList();
    List<Long> sourceIds = sources.stream().map(IdentifiableObject::getId).toList();
    SessionImplementor session = entityManager.unwrap(SessionImplementor.class);

    // The rows must be able to reference a target that is saved but not yet inserted
    session.flush();

    invalidateCache(session, membership, ownerIds);

    for (List<Long> batch : Lists.partition(ownerIds, OWNER_BATCH_SIZE)) {
      createUpdate(session, membership, membership.insertTargetSql)
          .setParameter("targetId", target.getId())
          .setParameterList("ownerIds", batch)
          .setParameterList("sourceIds", sourceIds)
          .executeUpdate();
      createUpdate(session, membership, membership.deleteSourcesSql)
          .setParameterList("ownerIds", batch)
          .setParameterList("sourceIds", sourceIds)
          .executeUpdate();
    }

    publishChanges(membership, ownerIds, sourceIds, target.getId());
  }

  /**
   * Declares the join table as query space, which invalidates the cached queries on it. Without a
   * query space Hibernate would evict every entity and collection region.
   */
  private static NativeQuery<?> createUpdate(
      Session session, OrgUnitMembership membership, String sql) {
    return session.createNativeQuery(sql).addSynchronizedQuerySpace(membership.table);
  }

  /**
   * Removes the org units of the owners from the second level cache.
   *
   * <p>Does what Hibernate does when it writes a changed collection. The entry stays locked until
   * the transaction completes, so that no session can cache org units that are uncommitted or
   * outdated. A region that has no locks (nonstrict-read-write) is evicted again at that point.
   */
  private static void invalidateCache(
      SessionImplementor session, OrgUnitMembership membership, List<Long> ownerIds) {
    CollectionPersister persister =
        session.getFactory().getMetamodel().collectionPersister(membership.role);

    if (!persister.hasCache()) {
      return;
    }

    CollectionDataAccess cache = persister.getCacheAccessStrategy();

    for (Long ownerId : ownerIds) {
      Object key =
          cache.generateCacheKey(
              ownerId, persister, session.getFactory(), session.getTenantIdentifier());
      SoftLock lock = cache.lockItem(session, key, null);
      cache.remove(session, key);
      session
          .getActionQueue()
          .registerProcess(
              (success, completedSession) -> cache.unlockItem(completedSession, key, lock));
    }
  }

  /**
   * Makes the other nodes evict both sides of the association after the commit. Hibernate tells
   * them about the inverse side already when the session is flushed, which is too early: they can
   * cache the old state again until the commit.
   */
  private void publishChanges(
      OrgUnitMembership membership, List<Long> ownerIds, List<Long> sourceIds, long targetId) {
    ownerIds.forEach(id -> publishChange(membership.ownerType, membership.role, id));
    sourceIds.forEach(id -> publishChange(OrganisationUnit.class, membership.inverseRole, id));
    publishChange(OrganisationUnit.class, membership.inverseRole, targetId);
  }

  private void publishChange(Class<?> ownerType, String role, long ownerId) {
    eventPublisher.publishEvent(new CollectionRowsChangedEvent(ownerType, role, ownerId));
  }
}
