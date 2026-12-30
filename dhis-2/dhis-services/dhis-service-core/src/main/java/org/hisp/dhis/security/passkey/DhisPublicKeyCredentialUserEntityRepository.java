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

import java.util.Date;
import javax.annotation.CheckForNull;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserService;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.stereotype.Component;

/**
 * Connects Spring Security to the users of DHIS2. Names are always read from the {@link User}, only
 * the random user handle is stored.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Component
@RequiredArgsConstructor
class DhisPublicKeyCredentialUserEntityRepository
    implements PublicKeyCredentialUserEntityRepository {

  private final WebAuthnCredentialStore store;
  private final UserService userService;

  @Override
  @CheckForNull
  public PublicKeyCredentialUserEntity findById(Bytes id) {
    WebAuthnUserEntity entity = store.getUserEntityByHandle(id.getBytes());
    return entity == null ? null : toUserEntity(entity, userService.getUser(entity.getUserId()));
  }

  @Override
  @CheckForNull
  public PublicKeyCredentialUserEntity findByUsername(String username) {
    User user = userService.getUserByUsername(username);
    WebAuthnUserEntity entity = user == null ? null : store.getUserEntity(user.getId());
    return entity == null ? null : toUserEntity(entity, user);
  }

  @Override
  public void save(PublicKeyCredentialUserEntity userEntity) {
    User user = userService.getUserByUsername(userEntity.getName());
    if (user == null) {
      throw new IllegalArgumentException("No user with the name of the user entity");
    }
    if (store.getUserEntity(user.getId()) != null) {
      return; // the handle never changes, and the names are not stored
    }
    WebAuthnUserEntity entity = new WebAuthnUserEntity();
    entity.setUserId(user.getId());
    entity.setUserHandle(userEntity.getId().getBytes());
    entity.setCreated(new Date());
    store.saveUserEntity(entity);
  }

  @Override
  public void delete(Bytes id) {
    throw new UnsupportedOperationException("The user handle is deleted together with the user");
  }

  private static PublicKeyCredentialUserEntity toUserEntity(WebAuthnUserEntity entity, User user) {
    return ImmutablePublicKeyCredentialUserEntity.builder()
        .id(new Bytes(entity.getUserHandle()))
        .name(user.getUsername())
        .displayName(user.getName())
        .build();
  }
}
