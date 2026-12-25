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

import com.webauthn4j.converter.CollectedClientDataConverter;
import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.data.client.CollectedClientData;
import com.webauthn4j.util.exception.WebAuthnException;
import com.webauthn4j.verifier.exception.MaliciousCounterValueException;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.function.Function;
import javax.annotation.Nonnull;
import org.hisp.dhis.security.passkey.PasskeyChallenge.Ceremony;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.user.User;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions.PublicKeyCredentialCreationOptionsBuilder;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialCreationOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutablePublicKeyCredentialRequestOptionsRequest;
import org.springframework.security.web.webauthn.management.ImmutableRelyingPartyRegistrationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyAuthenticationRequest;
import org.springframework.security.web.webauthn.management.RelyingPartyPublicKey;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;

/**
 * The WebAuthn ceremonies. Spring Security does the verification, this class adds what it leaves to
 * the caller: one-time challenges, the user handle, the signature counter and the backup state.
 *
 * <p>User verification (PIN or biometrics) is always required. It is what makes a passkey count as
 * two factors.
 *
 * <p>Methods must be called within a transaction.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Component
class PasskeyCeremonies {

  /** Position of the flags in the authenticator data, after the hash of the relying party ID. */
  private static final int FLAGS_OFFSET = 32;

  private static final int BACKUP_STATE_FLAG = 0x10;

  private final PasskeyRelyingPartyConfig relyingParty;
  private final PasskeyChallengeStore challengeStore;
  private final WebAuthnCredentialStore credentialStore;
  private final DhisPublicKeyCredentialUserEntityRepository userEntities;
  private final SystemSettingsProvider settingsProvider;
  private final Webauthn4JRelyingPartyOperations operations;
  private final CollectedClientDataConverter clientDataConverter =
      new CollectedClientDataConverter(new ObjectConverter());

  PasskeyCeremonies(
      PasskeyRelyingPartyConfig relyingParty,
      PasskeyChallengeStore challengeStore,
      WebAuthnCredentialStore credentialStore,
      DhisPublicKeyCredentialUserEntityRepository userEntities,
      DhisUserCredentialRepository credentials,
      SystemSettingsProvider settingsProvider) {
    this.relyingParty = relyingParty;
    this.challengeStore = challengeStore;
    this.credentialStore = credentialStore;
    this.userEntities = userEntities;
    this.settingsProvider = settingsProvider;
    this.operations =
        new Webauthn4JRelyingPartyOperations(
            userEntities,
            credentials,
            PublicKeyCredentialRpEntity.builder().id(relyingParty.getRpId()).name("DHIS2").build(),
            relyingParty.getAllowedOrigins());
    this.operations.setCustomizeCreationOptions(this::customize);
    this.operations.setCustomizeRequestOptions(
        options ->
            options
                .userVerification(UserVerificationRequirement.REQUIRED)
                .timeout(PasskeyChallengeStore.TIMEOUT));
  }

  private void customize(PublicKeyCredentialCreationOptionsBuilder options) {
    String name = relyingParty.getRpName();
    options
        .rp(
            PublicKeyCredentialRpEntity.builder()
                .id(relyingParty.getRpId())
                .name(
                    name != null
                        ? name
                        : settingsProvider.getCurrentSettings().getApplicationTitle())
                .build())
        .authenticatorSelection(
            AuthenticatorSelectionCriteria.builder()
                .residentKey(ResidentKeyRequirement.REQUIRED)
                .userVerification(UserVerificationRequirement.REQUIRED)
                .build())
        .timeout(PasskeyChallengeStore.TIMEOUT);
  }

  /** Starts a registration and returns the creation options as JSON. */
  @Nonnull
  String startRegistration(@Nonnull User user) {
    PublicKeyCredentialCreationOptions options = createCreationOptions(user);
    challengeStore.add(options.getChallenge(), issuedFor(Ceremony.REGISTRATION, user));
    return PasskeyJson.write(options);
  }

  private PublicKeyCredentialCreationOptions createCreationOptions(User user) {
    if (userEntities.findByUsername(user.getUsername()) == null) {
      // Spring creates it as well, but then the first registration has no display name
      userEntities.save(
          ImmutablePublicKeyCredentialUserEntity.builder()
              .id(Bytes.random())
              .name(user.getUsername())
              .build());
    }
    return operations.createPublicKeyCredentialCreationOptions(
        new ImmutablePublicKeyCredentialCreationOptionsRequest(asAuthentication(user)));
  }

  /** Verifies the result of a registration and stores the new passkey. */
  @Nonnull
  WebAuthnCredential finishRegistration(
      @Nonnull User user, @Nonnull String credentialJson, @Nonnull String label)
      throws PasskeyCeremonyException {
    PublicKeyCredential<AuthenticatorAttestationResponse> credential =
        parse(credentialJson, PasskeyJson::readAttestation);
    Bytes challenge = getChallenge(credential.getResponse().getClientDataJSON());
    challengeStore.use(challenge, Ceremony.REGISTRATION, relyingParty.getRpId(), user.getId());

    PublicKeyCredentialCreationOptions template = createCreationOptions(user);
    PublicKeyCredentialCreationOptions options =
        PublicKeyCredentialCreationOptions.builder()
            .rp(template.getRp())
            .user(template.getUser())
            .challenge(challenge)
            .pubKeyCredParams(template.getPubKeyCredParams())
            .authenticatorSelection(template.getAuthenticatorSelection())
            .build();
    try {
      operations.registerCredential(
          new ImmutableRelyingPartyRegistrationRequest(
              options, new RelyingPartyPublicKey(credential, label)));
    } catch (WebAuthnException | IllegalArgumentException ex) {
      throw new PasskeyCeremonyException(ex);
    }
    return credentialStore.getByCredentialId(credential.getRawId().getBytes());
  }

  /** Starts an assertion with one of the passkeys of the user, returns request options as JSON. */
  @Nonnull
  String startReauthentication(@Nonnull User user) {
    PublicKeyCredentialRequestOptions options =
        operations.createCredentialRequestOptions(
            new ImmutablePublicKeyCredentialRequestOptionsRequest(asAuthentication(user)));
    challengeStore.add(options.getChallenge(), issuedFor(Ceremony.REAUTHENTICATION, user));
    return PasskeyJson.write(options);
  }

  /** Verifies an assertion that must be made with a passkey of the given user. */
  void finishReauthentication(@Nonnull User user, @Nonnull String credentialJson)
      throws PasskeyCeremonyException {
    PublicKeyCredential<AuthenticatorAssertionResponse> assertion =
        parse(credentialJson, PasskeyJson::readAssertion);
    Bytes challenge = getChallenge(assertion.getResponse().getClientDataJSON());
    challengeStore.use(challenge, Ceremony.REAUTHENTICATION, relyingParty.getRpId(), user.getId());

    WebAuthnCredential credential =
        credentialStore.getByCredentialId(assertion.getRawId().getBytes());
    if (credential == null || credential.getUserId() != user.getId()) {
      throw new PasskeyCeremonyException("credential does not belong to the user");
    }
    verify(user, assertion, challenge, credential);
  }

  /**
   * Verifies the assertion and updates the passkey.
   *
   * <p>Spring compares the signature counter only with its value at registration and does not
   * update the backup state (spring-security-webauthn 7.1.1), so both are handled here.
   */
  private void verify(
      User user,
      PublicKeyCredential<AuthenticatorAssertionResponse> assertion,
      Bytes challenge,
      WebAuthnCredential credential)
      throws PasskeyCeremonyException {
    if (!credential.getRpId().equals(relyingParty.getRpId())) {
      throw new PasskeyCeremonyException("credential is for relying party " + credential.getRpId());
    }
    Bytes userHandle = assertion.getResponse().getUserHandle();
    if (userHandle != null
        && !Arrays.equals(
            userHandle.getBytes(),
            credentialStore.getUserEntity(credential.getUserId()).getUserHandle())) {
      throw new PasskeyCeremonyException("user handle does not match the owner of the credential");
    }

    long lastCount = credential.getSignatureCount();
    Date lastUsed = credential.getLastUsed();
    try {
      operations.authenticate(
          new RelyingPartyAuthenticationRequest(
              PublicKeyCredentialRequestOptions.builder()
                  .challenge(challenge)
                  .rpId(relyingParty.getRpId())
                  .userVerification(UserVerificationRequirement.REQUIRED)
                  .allowCredentials(List.of())
                  .build(),
              assertion));
    } catch (MaliciousCounterValueException ex) {
      throw suspectedClone(user, credential, lastCount, ex.getPresentedCounter());
    } catch (WebAuthnException | IllegalArgumentException ex) {
      throw new PasskeyCeremonyException(ex);
    }

    ByteBuffer data = ByteBuffer.wrap(assertion.getResponse().getAuthenticatorData().getBytes());
    byte flags = data.get(FLAGS_OFFSET);
    long count = Integer.toUnsignedLong(data.getInt(FLAGS_OFFSET + 1));
    if ((count > 0 || lastCount > 0) && count <= lastCount) {
      credential.setSignatureCount(lastCount);
      credential.setLastUsed(lastUsed);
      throw suspectedClone(user, credential, lastCount, count);
    }
    credential.setBackupState((flags & BACKUP_STATE_FLAG) != 0);
    credentialStore.update(credential);
  }

  /** To call only after the signature was verified, or anybody could mark passkeys as copied. */
  private PasskeyCeremonyException suspectedClone(
      User user, WebAuthnCredential credential, long lastCount, long count) {
    credential.setSuspectedClone(true);
    credentialStore.update(credential);
    PasskeyAuditLog.log(
        PasskeyAuditLog.Event.PASSKEY_COUNTER_ANOMALY,
        user,
        "passkey: %s; counter: %d; last counter: %d"
            .formatted(credential.getUid(), count, lastCount));
    return new PasskeyCeremonyException("signature counter did not increase");
  }

  private Bytes getChallenge(Bytes clientDataJson) throws PasskeyCeremonyException {
    try {
      CollectedClientData clientData = clientDataConverter.convert(clientDataJson.getBytes());
      if (clientData != null && clientData.getChallenge() != null) {
        return new Bytes(clientData.getChallenge().getValue());
      }
    } catch (WebAuthnException | IllegalArgumentException ex) {
      throw new PasskeyCeremonyException(ex);
    }
    throw new PasskeyCeremonyException("client data has no challenge");
  }

  private static <T> T parse(String json, Function<String, T> reader)
      throws PasskeyCeremonyException {
    try {
      T credential = reader.apply(json);
      if (credential != null) {
        return credential;
      }
    } catch (JacksonException | IllegalArgumentException ex) {
      throw new PasskeyCeremonyException(ex);
    }
    throw new PasskeyCeremonyException("credential is missing");
  }

  private PasskeyChallenge issuedFor(Ceremony ceremony, User user) {
    return new PasskeyChallenge(ceremony, relyingParty.getRpId(), user.getId(), Instant.now());
  }

  /** Spring only takes the username from it. The session may still have an older one. */
  private static Authentication asAuthentication(User user) {
    return UsernamePasswordAuthenticationToken.authenticated(user.getUsername(), null, List.of());
  }
}
