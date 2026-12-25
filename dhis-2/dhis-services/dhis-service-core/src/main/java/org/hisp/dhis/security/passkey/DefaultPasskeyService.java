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

import static org.springframework.security.core.authority.FactorGrantedAuthority.PASSWORD_AUTHORITY;
import static org.springframework.security.core.authority.FactorGrantedAuthority.WEBAUTHN_AUTHORITY;

import java.util.List;
import javax.annotation.Nonnull;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.security.passkey.PasskeyAuditLog.Event;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.hisp.dhis.user.UserService;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@RequiredArgsConstructor
@Service("org.hisp.dhis.security.passkey.PasskeyService")
public class DefaultPasskeyService implements PasskeyService {

  private final PasskeyRelyingPartyConfig relyingParty;
  private final PasskeyStepUpPolicy stepUpPolicy;
  private final PasskeyCeremonies ceremonies;
  private final WebAuthnCredentialStore credentialStore;
  private final UserService userService;
  private final PasskeyNotifier notifier;

  @Nonnull
  @Override
  @Transactional
  public String startRegistration(@Nonnull Authentication current)
      throws NotFoundException, ForbiddenException, ConflictException {
    User user = requireRecentlySignedInUser(current);
    checkCanAddPasskey(user);
    return ceremonies.startRegistration(user);
  }

  @Nonnull
  @Override
  @Transactional
  public Passkey finishRegistration(
      @Nonnull Authentication current, @Nonnull String credential, @Nonnull String label)
      throws NotFoundException, ForbiddenException, ConflictException, BadRequestException {
    User user = requireRecentlySignedInUser(current);
    credentialStore.lockUserEntity(user.getId());
    // Before the challenge is used up, so that the user can correct the label and try again
    String validLabel = validateLabel(label);
    checkLabelIsUnused(user, validLabel);
    checkCanAddPasskey(user);
    try {
      Passkey passkey = toPasskey(ceremonies.finishRegistration(user, credential, validLabel));
      PasskeyAuditLog.log(Event.PASSKEY_REGISTERED, user, "passkey: " + passkey.id());
      notifier.notifyUser(user, PasskeyNotifier.Change.ADDED);
      return passkey;
    } catch (PasskeyCeremonyException ex) {
      PasskeyAuditLog.log(Event.PASSKEY_REGISTRATION_FAILED, user, "exception: " + ex.getMessage());
      throw new ConflictException(ErrorCode.E3055);
    }
  }

  @Nonnull
  @Override
  @Transactional(readOnly = true)
  public List<Passkey> getPasskeys(@Nonnull UserDetails user) throws NotFoundException {
    requireEnabled();
    return credentialStore.getByUser(user.getId()).stream().map(this::toPasskey).toList();
  }

  @Override
  @Transactional
  public void renamePasskey(
      @Nonnull Authentication current, @Nonnull UID passkey, @Nonnull String label)
      throws NotFoundException, ForbiddenException, ConflictException, BadRequestException {
    User user = requireRecentlySignedInUser(current);
    WebAuthnCredential credential = getCredential(user, passkey);
    String validLabel = validateLabel(label);
    if (!validLabel.equals(credential.getLabel())) {
      checkLabelIsUnused(user, validLabel);
      credential.setLabel(validLabel);
      credentialStore.update(credential);
      PasskeyAuditLog.log(Event.PASSKEY_RENAMED, user, "passkey: " + passkey);
    }
  }

  @Override
  @Transactional
  public void deletePasskey(@Nonnull Authentication current, @Nonnull UID passkey)
      throws NotFoundException, ForbiddenException, ConflictException {
    User user = requireRecentlySignedInUser(current);
    // Two concurrent requests must not delete the last two passkeys
    credentialStore.lockUserEntity(user.getId());
    WebAuthnCredential credential = getCredential(user, passkey);
    if (PasskeyStepUpPolicy.isPasskeyRequired(user)
        && isUsable(credential)
        && credentialStore.countByUser(user.getId(), relyingParty.getRpId()) <= 1) {
      throw new ConflictException(ErrorCode.E3059);
    }
    credentialStore.delete(credential);
    PasskeyAuditLog.log(Event.PASSKEY_DELETED, user, "passkey: " + passkey);
    notifier.notifyUser(user, PasskeyNotifier.Change.REMOVED);
  }

  @Nonnull
  @Override
  @Transactional(readOnly = true)
  public String startReauthentication(@Nonnull Authentication current)
      throws NotFoundException, ForbiddenException, ConflictException {
    return ceremonies.startReauthentication(requireSignedInUser(current));
  }

  /** The transaction is not rolled back on failure, a suspected clone must stay marked. */
  @Nonnull
  @Override
  @Transactional(noRollbackFor = ForbiddenException.class)
  public Authentication finishReauthentication(
      @Nonnull Authentication current, @Nonnull String credential)
      throws NotFoundException, ForbiddenException, ConflictException {
    User user = requireSignedInUser(current);
    try {
      ceremonies.finishReauthentication(user, credential);
    } catch (PasskeyCeremonyException ex) {
      PasskeyAuditLog.log(
          Event.PASSKEY_REAUTHENTICATION_FAILED, user, "exception: " + ex.getMessage());
      throw new ForbiddenException(ErrorCode.E3060);
    }
    return PasskeyStepUpPolicy.withRecentFactor(current, WEBAUTHN_AUTHORITY);
  }

  @Override
  @Transactional(readOnly = true)
  public void checkPasswordReauthentication(@Nonnull Authentication current)
      throws NotFoundException, ForbiddenException, ConflictException {
    if (PasskeyStepUpPolicy.isPasskeyRequired(requireSignedInUser(current))) {
      throw new ForbiddenException(ErrorCode.E3061);
    }
  }

  @Nonnull
  @Override
  @Transactional(readOnly = true)
  public Authentication finishPasswordReauthentication(@Nonnull Authentication current)
      throws NotFoundException, ForbiddenException, ConflictException {
    checkPasswordReauthentication(current);
    return PasskeyStepUpPolicy.withRecentFactor(current, PASSWORD_AUTHORITY);
  }

  @Nonnull
  @Override
  @Transactional(readOnly = true)
  public List<Passkey> getPasskeys(@Nonnull UserDetails admin, @Nonnull UID user)
      throws NotFoundException, ForbiddenException {
    User owner = requireModifiableUser(admin, user);
    return credentialStore.getByUser(owner.getId()).stream().map(this::toPasskey).toList();
  }

  @Override
  @Transactional
  public void resetPasskeys(@Nonnull UserDetails admin, @Nonnull UID user)
      throws NotFoundException, ForbiddenException {
    User owner = requireOtherModifiableUser(admin, user);
    List<WebAuthnCredential> credentials = credentialStore.getByUser(owner.getId());
    if (!credentials.isEmpty()) {
      credentialStore.deleteByUser(owner.getId());
      afterReset(admin, owner, credentials);
    }
  }

  @Override
  @Transactional
  public void resetPasskey(@Nonnull UserDetails admin, @Nonnull UID user, @Nonnull UID passkey)
      throws NotFoundException, ForbiddenException {
    User owner = requireOtherModifiableUser(admin, user);
    WebAuthnCredential credential = getCredential(owner, passkey);
    credentialStore.delete(credential);
    afterReset(admin, owner, List.of(credential));
  }

  /** Somebody else may have signed in with the passkey. */
  private void afterReset(UserDetails admin, User owner, List<WebAuthnCredential> deleted) {
    for (WebAuthnCredential credential : deleted) {
      PasskeyAuditLog.log(
          Event.PASSKEY_RESET,
          owner,
          "passkey: %s; admin: %s".formatted(credential.getUid(), admin.getUsername()));
    }
    userService.invalidateUserSessions(owner.getUsername());
    notifier.notifyUser(owner, PasskeyNotifier.Change.RESET);
  }

  /** Same rule as for resetting the two-factor authentication of a user. */
  private User requireModifiableUser(UserDetails admin, UID uid)
      throws NotFoundException, ForbiddenException {
    requireEnabled();
    User user = userService.getUser(uid.getValue());
    if (user == null) {
      throw new NotFoundException(User.class, uid);
    }
    if (!userService.canCurrentUserCanModify(admin, user, error -> {})) {
      throw new ForbiddenException(User.class, uid);
    }
    return user;
  }

  /** Admins must use the endpoints for their own passkeys, where a recent sign-in is needed. */
  private User requireOtherModifiableUser(UserDetails admin, UID uid)
      throws NotFoundException, ForbiddenException {
    User user = requireModifiableUser(admin, uid);
    if (user.getUid().equals(admin.getUid())) {
      throw new ForbiddenException("Users can not reset their own passkeys");
    }
    return user;
  }

  private void requireEnabled() throws NotFoundException {
    if (!relyingParty.isEnabled()) {
      throw new NotFoundException("Passkeys are not enabled");
    }
  }

  /**
   * Reads the user from the database, because two-factor settings and roles may have changed since
   * the session was started.
   */
  private User requireSignedInUser(Authentication current)
      throws NotFoundException, ForbiddenException, ConflictException {
    requireEnabled();
    UserDetails principal = stepUpPolicy.requireInteractiveSession(current);
    User user = userService.getUser(principal.getUid());
    if (user == null) {
      throw new NotFoundException(User.class, principal.getUid());
    }
    if (user.isExternalAuth()) {
      throw new ConflictException(ErrorCode.E3058);
    }
    return user;
  }

  private User requireRecentlySignedInUser(Authentication current)
      throws NotFoundException, ForbiddenException, ConflictException {
    User user = requireSignedInUser(current);
    stepUpPolicy.requireRecentSignIn(current, user);
    return user;
  }

  private WebAuthnCredential getCredential(User owner, UID passkey) throws NotFoundException {
    WebAuthnCredential credential = credentialStore.getByUid(owner.getId(), passkey);
    if (credential == null) {
      throw new NotFoundException("Passkey with id " + passkey + " could not be found.");
    }
    return credential;
  }

  private void checkCanAddPasskey(User user) throws ConflictException {
    if (credentialStore.getByUser(user.getId()).size() >= relyingParty.getMaxPerUser()) {
      throw new ConflictException(ErrorCode.E3057, relyingParty.getMaxPerUser());
    }
  }

  private void checkLabelIsUnused(User user, String label) throws ConflictException {
    if (credentialStore.getByUser(user.getId()).stream()
        .anyMatch(credential -> credential.getLabel().equals(label))) {
      throw new ConflictException(ErrorCode.E3056, label);
    }
  }

  private static String validateLabel(String label) throws BadRequestException {
    String trimmed = StringUtils.stripToEmpty(label);
    if (trimmed.isEmpty()) {
      throw new BadRequestException(ErrorCode.E4000, "label");
    }
    if (trimmed.length() > WebAuthnCredential.LABEL_MAX_LENGTH) {
      throw new BadRequestException(
          ErrorCode.E4001, "label", WebAuthnCredential.LABEL_MAX_LENGTH, trimmed.length());
    }
    return trimmed;
  }

  private boolean isUsable(WebAuthnCredential credential) {
    return credential.getRpId().equals(relyingParty.getRpId());
  }

  private Passkey toPasskey(WebAuthnCredential credential) {
    return new Passkey(
        UID.of(credential.getUid()),
        credential.getLabel(),
        credential.getCreated(),
        credential.getLastUsed(),
        credential.isBackupEligible(),
        credential.isBackupState(),
        List.of(StringUtils.split(StringUtils.defaultString(credential.getTransports()), ',')),
        credential.getAaguid(),
        isUsable(credential),
        credential.isSuspectedClone());
  }
}
