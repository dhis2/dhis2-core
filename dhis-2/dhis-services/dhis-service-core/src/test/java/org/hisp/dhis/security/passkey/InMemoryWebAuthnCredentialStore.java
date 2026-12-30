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
package org.hisp.dhis.security.passkey;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import org.hisp.dhis.common.UID;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
class InMemoryWebAuthnCredentialStore implements WebAuthnCredentialStore {

  private final List<WebAuthnCredential> credentials = new ArrayList<>();
  private final Map<Long, WebAuthnUserEntity> userEntities = new HashMap<>();

  @Override
  public WebAuthnCredential getByUid(long userId, @Nonnull UID uid) {
    return getByUser(userId).stream()
        .filter(c -> c.getUid().equals(uid.getValue()))
        .findFirst()
        .orElse(null);
  }

  @Override
  public WebAuthnCredential getByCredentialId(@Nonnull byte[] credentialId) {
    return credentials.stream()
        .filter(c -> Arrays.equals(c.getCredentialId(), credentialId))
        .findFirst()
        .orElse(null);
  }

  @Nonnull
  @Override
  public List<WebAuthnCredential> getByUser(long userId) {
    return credentials.stream().filter(c -> c.getUserId() == userId).toList();
  }

  @Override
  public int countByUser(long userId, @Nonnull String rpId) {
    return (int) getByUser(userId).stream().filter(c -> c.getRpId().equals(rpId)).count();
  }

  @Override
  public int deleteByUser(long userId) {
    int count = getByUser(userId).size();
    credentials.removeIf(c -> c.getUserId() == userId);
    return count;
  }

  @Override
  public void saveUserEntity(@Nonnull WebAuthnUserEntity userEntity) {
    userEntities.put(userEntity.getUserId(), userEntity);
  }

  @Override
  public WebAuthnUserEntity getUserEntity(long userId) {
    return userEntities.get(userId);
  }

  @Override
  public WebAuthnUserEntity getUserEntityByHandle(@Nonnull byte[] userHandle) {
    return userEntities.values().stream()
        .filter(e -> Arrays.equals(e.getUserHandle(), userHandle))
        .findFirst()
        .orElse(null);
  }

  @Override
  public void lockUserEntity(long userId) {
    // tests that use this store have one thread
  }

  @Override
  public void save(@Nonnull WebAuthnCredential credential) {
    credentials.add(credential);
  }

  @Override
  public void update(@Nonnull WebAuthnCredential credential) {
    // the stored object is the one that was changed
  }

  @Override
  public void delete(@Nonnull WebAuthnCredential credential) {
    credentials.remove(credential);
  }

  @Override
  public List<WebAuthnCredential> getAll() {
    return List.copyOf(credentials);
  }

  @Override
  public int getCount() {
    return credentials.size();
  }

  @Override
  public Class<WebAuthnCredential> getClazz() {
    return WebAuthnCredential.class;
  }

  @Override
  public WebAuthnCredential get(long id) {
    throw new UnsupportedOperationException();
  }

  @Override
  public long countAllValuesByAttributes(@Nonnull Collection<UID> attributes) {
    throw new UnsupportedOperationException();
  }

  @Override
  public List<WebAuthnCredential> getByAttribute(@Nonnull UID attribute) {
    throw new UnsupportedOperationException();
  }

  @Override
  public List<WebAuthnCredential> getByAttributeAndValue(@Nonnull UID attribute, String value) {
    throw new UnsupportedOperationException();
  }

  @Override
  public List<WebAuthnCredential> getAllByAttributes(@Nonnull Collection<UID> attributes) {
    throw new UnsupportedOperationException();
  }

  @Override
  public boolean isAttributeValueUniqueTo(
      @Nonnull UID object, @Nonnull UID attribute, @Nonnull String value) {
    throw new UnsupportedOperationException();
  }

  @Override
  public List<WebAuthnCredential> getAllByAttributeAndValues(
      @Nonnull UID attribute, @Nonnull List<String> values) {
    throw new UnsupportedOperationException();
  }

  @Override
  public int updateAllAttributeValues(
      @Nonnull UID attribute, @Nonnull String newValue, boolean createMissing) {
    throw new UnsupportedOperationException();
  }
}
