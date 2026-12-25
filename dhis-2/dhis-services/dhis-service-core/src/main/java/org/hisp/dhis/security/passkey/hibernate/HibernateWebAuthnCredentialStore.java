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
package org.hisp.dhis.security.passkey.hibernate;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import java.util.List;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.hibernate.HibernateGenericStore;
import org.hisp.dhis.security.passkey.WebAuthnCredential;
import org.hisp.dhis.security.passkey.WebAuthnCredentialStore;
import org.hisp.dhis.security.passkey.WebAuthnUserEntity;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Repository("org.hisp.dhis.security.passkey.WebAuthnCredentialStore")
public class HibernateWebAuthnCredentialStore extends HibernateGenericStore<WebAuthnCredential>
    implements WebAuthnCredentialStore {

  public HibernateWebAuthnCredentialStore(
      EntityManager entityManager, JdbcTemplate jdbcTemplate, ApplicationEventPublisher publisher) {
    super(entityManager, jdbcTemplate, publisher, WebAuthnCredential.class, false);
  }

  @Override
  @CheckForNull
  public WebAuthnCredential getByUid(long userId, @Nonnull UID uid) {
    return getSingleResult(
        getQuery("from WebAuthnCredential c where c.userId = :userId and c.uid = :uid")
            .setParameter("userId", userId)
            .setParameter("uid", uid.getValue()));
  }

  @Override
  @CheckForNull
  public WebAuthnCredential getByCredentialId(@Nonnull byte[] credentialId) {
    return getSingleResult(
        getQuery("from WebAuthnCredential c where c.credentialId = :credentialId")
            .setParameter("credentialId", credentialId));
  }

  @Nonnull
  @Override
  public List<WebAuthnCredential> getByUser(long userId) {
    return getQuery("from WebAuthnCredential c where c.userId = :userId order by c.created, c.id")
        .setParameter("userId", userId)
        .list();
  }

  @Override
  public int countByUser(long userId, @Nonnull String rpId) {
    return getQuery(
            "select count(c) from WebAuthnCredential c where c.userId = :userId and c.rpId = :rpId",
            Long.class)
        .setParameter("userId", userId)
        .setParameter("rpId", rpId)
        .getSingleResult()
        .intValue();
  }

  @Override
  public int deleteByUser(long userId) {
    List<WebAuthnCredential> credentials = getByUser(userId);
    credentials.forEach(this::delete);
    return credentials.size();
  }

  @Override
  public void saveUserEntity(@Nonnull WebAuthnUserEntity userEntity) {
    entityManager.persist(userEntity);
  }

  @Override
  @CheckForNull
  public WebAuthnUserEntity getUserEntity(long userId) {
    return entityManager.find(WebAuthnUserEntity.class, userId);
  }

  @Override
  @CheckForNull
  public WebAuthnUserEntity getUserEntityByHandle(@Nonnull byte[] userHandle) {
    return entityManager
        .createQuery(
            "from WebAuthnUserEntity e where e.userHandle = :userHandle", WebAuthnUserEntity.class)
        .setParameter("userHandle", userHandle)
        .getResultStream()
        .findFirst()
        .orElse(null);
  }

  @Override
  public void lockUserEntity(long userId) {
    entityManager.find(WebAuthnUserEntity.class, userId, LockModeType.PESSIMISTIC_WRITE);
  }
}
