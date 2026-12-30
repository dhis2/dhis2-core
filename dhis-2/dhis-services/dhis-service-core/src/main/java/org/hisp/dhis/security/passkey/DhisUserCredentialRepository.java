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

import static java.util.stream.Collectors.joining;
import static java.util.stream.Collectors.toUnmodifiableSet;

import com.webauthn4j.converter.AttestationObjectConverter;
import com.webauthn4j.converter.util.ObjectConverter;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.CheckForNull;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.common.CodeGenerator;
import org.springframework.security.web.webauthn.api.AuthenticatorTransport;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutableCredentialRecord;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCose;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialType;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.stereotype.Component;

/**
 * Connects Spring Security to the stored passkeys.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Component
@RequiredArgsConstructor
class DhisUserCredentialRepository implements UserCredentialRepository {

  private static final UUID NO_AAGUID = new UUID(0, 0);

  private final WebAuthnCredentialStore store;
  private final PasskeyRelyingPartyConfig relyingParty;
  private final AttestationObjectConverter attestationConverter =
      new AttestationObjectConverter(new ObjectConverter());

  @Override
  public void delete(Bytes credentialId) {
    WebAuthnCredential credential = store.getByCredentialId(credentialId.getBytes());
    if (credential != null) {
      store.delete(credential);
    }
  }

  @Override
  public void save(CredentialRecord credentialRecord) {
    WebAuthnCredential existing =
        store.getByCredentialId(credentialRecord.getCredentialId().getBytes());
    if (existing == null) {
      store.save(toNewCredential(credentialRecord));
    } else {
      existing.setSignatureCount(credentialRecord.getSignatureCount());
      existing.setBackupState(credentialRecord.isBackupState());
      existing.setLastUsed(Date.from(credentialRecord.getLastUsed()));
      store.update(existing);
    }
  }

  @Override
  @CheckForNull
  public CredentialRecord findByCredentialId(Bytes credentialId) {
    WebAuthnCredential credential = store.getByCredentialId(credentialId.getBytes());
    return credential == null
        ? null
        : toRecord(credential, store.getUserEntity(credential.getUserId()));
  }

  /** Only returns passkeys of the current relying party ID, browsers can not use any others. */
  @Override
  public List<CredentialRecord> findByUserId(Bytes userId) {
    WebAuthnUserEntity userEntity = store.getUserEntityByHandle(userId.getBytes());
    if (userEntity == null) {
      return List.of();
    }
    return store.getByUser(userEntity.getUserId()).stream()
        .filter(credential -> credential.getRpId().equals(relyingParty.getRpId()))
        .map(credential -> toRecord(credential, userEntity))
        .toList();
  }

  private WebAuthnCredential toNewCredential(CredentialRecord credentialRecord) {
    WebAuthnUserEntity userEntity =
        store.getUserEntityByHandle(credentialRecord.getUserEntityUserId().getBytes());
    if (userEntity == null) {
      throw new IllegalArgumentException("Credential has unknown user handle");
    }
    byte[] attestationObject = credentialRecord.getAttestationObject().getBytes();
    Bytes clientData = credentialRecord.getAttestationClientDataJSON();
    WebAuthnCredential credential = new WebAuthnCredential();
    credential.setUid(CodeGenerator.generateUid());
    credential.setUserId(userEntity.getUserId());
    credential.setCredentialId(credentialRecord.getCredentialId().getBytes());
    credential.setPublicKeyCose(credentialRecord.getPublicKey().getBytes());
    credential.setSignatureCount(credentialRecord.getSignatureCount());
    credential.setUvInitialized(credentialRecord.isUvInitialized());
    credential.setBackupEligible(credentialRecord.isBackupEligible());
    credential.setBackupState(credentialRecord.isBackupState());
    credential.setTransports(
        StringUtils.trimToNull(
            credentialRecord.getTransports().stream()
                .map(AuthenticatorTransport::getValue)
                .sorted()
                .collect(joining(","))));
    credential.setAaguid(getAaguid(attestationObject));
    credential.setAttestationObject(attestationObject);
    credential.setAttestationClientDataJson(clientData == null ? null : clientData.getBytes());
    credential.setRpId(relyingParty.getRpId());
    credential.setLabel(credentialRecord.getLabel());
    credential.setCreated(new Date());
    return credential;
  }

  /** Authenticators that do not want to tell their model send zeros. */
  @CheckForNull
  private UUID getAaguid(byte[] attestationObject) {
    UUID aaguid =
        attestationConverter
            .convert(attestationObject)
            .getAuthenticatorData()
            .getAttestedCredentialData()
            .getAaguid()
            .getValue();
    return NO_AAGUID.equals(aaguid) ? null : aaguid;
  }

  private static CredentialRecord toRecord(
      WebAuthnCredential credential, WebAuthnUserEntity userEntity) {
    Date lastUsed =
        credential.getLastUsed() == null ? credential.getCreated() : credential.getLastUsed();
    return ImmutableCredentialRecord.builder()
        .credentialType(PublicKeyCredentialType.PUBLIC_KEY)
        .credentialId(new Bytes(credential.getCredentialId()))
        .userEntityUserId(new Bytes(userEntity.getUserHandle()))
        .publicKey(new ImmutablePublicKeyCose(credential.getPublicKeyCose()))
        .signatureCount(credential.getSignatureCount())
        .uvInitialized(credential.isUvInitialized())
        .backupEligible(credential.isBackupEligible())
        .backupState(credential.isBackupState())
        .transports(toTransports(credential.getTransports()))
        .attestationObject(new Bytes(credential.getAttestationObject()))
        .label(credential.getLabel())
        .created(credential.getCreated().toInstant())
        .lastUsed(lastUsed.toInstant())
        .build();
  }

  private static Set<AuthenticatorTransport> toTransports(@CheckForNull String transports) {
    return Arrays.stream(StringUtils.split(StringUtils.defaultString(transports), ','))
        .map(AuthenticatorTransport::valueOf)
        .collect(toUnmodifiableSet());
  }
}
