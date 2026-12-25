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
import javax.annotation.Nonnull;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.user.UserDetails;
import org.springframework.security.core.Authentication;

/**
 * Lets users manage the passkeys (WebAuthn credentials) they can sign in with.
 *
 * <p>All methods throw a {@link NotFoundException} when passkeys are not enabled on this server.
 *
 * <p>Methods that take an {@link Authentication} act for the user who is signed in with it. They
 * require an interactive session: API tokens, basic authentication, JWTs and impersonated sessions
 * are refused. Methods that change passkeys also require that the user signed in or confirmed their
 * identity recently.
 *
 * <p>WebAuthn options and credentials are passed as the JSON that browsers read and write.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
public interface PasskeyService {

  /**
   * Starts the registration of a new passkey.
   *
   * @return the JSON for {@code PublicKeyCredential.parseCreationOptionsFromJSON()}
   */
  @Nonnull
  String startRegistration(@Nonnull Authentication current)
      throws NotFoundException, ForbiddenException, ConflictException;

  /**
   * Verifies and stores a new passkey.
   *
   * @param credential JSON of the credential the browser created
   * @param label name for the passkey, unique for the user
   */
  @Nonnull
  Passkey finishRegistration(
      @Nonnull Authentication current, @Nonnull String credential, @Nonnull String label)
      throws NotFoundException, ForbiddenException, ConflictException, BadRequestException;

  /** The passkeys of the given user, oldest first. */
  @Nonnull
  List<Passkey> getPasskeys(@Nonnull UserDetails user) throws NotFoundException;

  void renamePasskey(@Nonnull Authentication current, @Nonnull UID passkey, @Nonnull String label)
      throws NotFoundException, ForbiddenException, ConflictException, BadRequestException;

  /**
   * Deletes a passkey, unless it is the only thing the user can sign in with because their account
   * requires two factors.
   */
  void deletePasskey(@Nonnull Authentication current, @Nonnull UID passkey)
      throws NotFoundException, ForbiddenException, ConflictException;

  /**
   * Starts to confirm the identity of the signed in user with a passkey.
   *
   * @return the JSON for {@code PublicKeyCredential.parseRequestOptionsFromJSON()}
   */
  @Nonnull
  String startReauthentication(@Nonnull Authentication current)
      throws NotFoundException, ForbiddenException, ConflictException;

  /**
   * Confirms the identity of the signed in user with a passkey.
   *
   * @param credential JSON of the credential the browser returned
   * @return the authentication the session must continue with
   */
  @Nonnull
  Authentication finishReauthentication(@Nonnull Authentication current, @Nonnull String credential)
      throws NotFoundException, ForbiddenException, ConflictException;

  /**
   * Checks that the signed in user may confirm their identity with a password. Users who are
   * required to use two factors, but have neither TOTP nor email codes, have to use a passkey.
   */
  void checkPasswordReauthentication(@Nonnull Authentication current)
      throws NotFoundException, ForbiddenException, ConflictException;

  /**
   * To call after the password, and the second factor if there is one, of the signed in user was
   * verified.
   *
   * @return the authentication the session must continue with
   */
  @Nonnull
  Authentication finishPasswordReauthentication(@Nonnull Authentication current)
      throws NotFoundException, ForbiddenException, ConflictException;

  /**
   * The passkeys of another user, oldest first.
   *
   * @param admin must be allowed to modify the user
   */
  @Nonnull
  List<Passkey> getPasskeys(@Nonnull UserDetails admin, @Nonnull UID user)
      throws NotFoundException, ForbiddenException;

  /**
   * Deletes all passkeys of another user, for example because a device was lost. Ends the sessions
   * of the user.
   *
   * @param admin must be allowed to modify the user
   */
  void resetPasskeys(@Nonnull UserDetails admin, @Nonnull UID user)
      throws NotFoundException, ForbiddenException;

  /** Same as {@link #resetPasskeys(UserDetails, UID)} but only deletes one passkey. */
  void resetPasskey(@Nonnull UserDetails admin, @Nonnull UID user, @Nonnull UID passkey)
      throws NotFoundException, ForbiddenException;
}
