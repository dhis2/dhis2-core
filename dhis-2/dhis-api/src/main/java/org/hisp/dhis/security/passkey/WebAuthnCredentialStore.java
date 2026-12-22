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

import java.util.List;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import org.hisp.dhis.common.GenericStore;
import org.hisp.dhis.common.UID;

/**
 * Stores the passkeys of users and the identities the passkeys belong to. Users are given by their
 * primary key.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
public interface WebAuthnCredentialStore extends GenericStore<WebAuthnCredential> {

  /** Finds a passkey, but only if the given user owns it. */
  @CheckForNull
  WebAuthnCredential getByUid(long userId, @Nonnull UID uid);

  /** Finds a passkey of any user by the ID its authenticator gave it. */
  @CheckForNull
  WebAuthnCredential getByCredentialId(@Nonnull byte[] credentialId);

  /** All passkeys of the user, for any relying party ID, oldest first. */
  @Nonnull
  List<WebAuthnCredential> getByUser(long userId);

  /** The number of passkeys the user has for the relying party ID. */
  int countByUser(long userId, @Nonnull String rpId);

  /**
   * Deletes all passkeys of the user.
   *
   * @return the number of deleted passkeys
   */
  int deleteByUser(long userId);

  void saveUserEntity(@Nonnull WebAuthnUserEntity userEntity);

  @CheckForNull
  WebAuthnUserEntity getUserEntity(long userId);

  @CheckForNull
  WebAuthnUserEntity getUserEntityByHandle(@Nonnull byte[] userHandle);

  /**
   * Blocks other transactions from adding or removing passkeys of the user until this transaction
   * ends, so that rules on the number of passkeys hold for concurrent requests. Does nothing for a
   * user who never registered a passkey.
   */
  void lockUserEntity(long userId);
}
