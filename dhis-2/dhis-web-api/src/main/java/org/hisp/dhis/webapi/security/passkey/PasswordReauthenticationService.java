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
package org.hisp.dhis.webapi.security.passkey;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.common.UidObject;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.security.passkey.PasskeyService;
import org.hisp.dhis.security.spring2fa.TwoFactorAuthenticationException;
import org.hisp.dhis.security.spring2fa.TwoFactorCodeSentException;
import org.hisp.dhis.security.spring2fa.TwoFactorWebAuthenticationDetails;
import org.hisp.dhis.user.CurrentUserUtil;
import org.hisp.dhis.webapi.controller.security.TwoFactorUsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;

/**
 * Confirms the identity of the signed in user with a password, and a two-factor code if the user
 * has two-factor authentication.
 *
 * <p>Uses the authentication manager of the login page, so that failures count towards the lockout
 * and a session thief can not guess the password here.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Service
@RequiredArgsConstructor
public class PasswordReauthenticationService {

  private final PasskeyService passkeyService;
  private final AuthenticationManager authenticationManager;

  public void reauthenticate(
      @CheckForNull String password,
      @CheckForNull String twoFactorCode,
      @Nonnull HttpServletRequest request,
      @Nonnull HttpServletResponse response)
      throws NotFoundException, ForbiddenException, ConflictException {
    Authentication current = CurrentUserUtil.getAuthentication();
    // First, because a refusal for this reason must not count as a failed login
    passkeyService.checkPasswordReauthentication(current);
    Authentication result = authenticate(current.getName(), password, twoFactorCode, request);
    if (!getUid(result).equals(getUid(current))) {
      throw new ForbiddenException(ErrorCode.E3060);
    }
    SessionAuthentications.replace(
        passkeyService.finishPasswordReauthentication(current), request, response);
  }

  private Authentication authenticate(
      String username, String password, String twoFactorCode, HttpServletRequest request)
      throws ForbiddenException, ConflictException {
    var token = new TwoFactorUsernamePasswordAuthenticationToken(username, password, twoFactorCode);
    token.setDetails(new TwoFactorWebAuthenticationDetails(request, twoFactorCode));
    try {
      return authenticationManager.authenticate(token);
    } catch (TwoFactorCodeSentException ex) {
      throw new ConflictException(ErrorCode.E3051);
    } catch (TwoFactorAuthenticationException ex) {
      throw new ForbiddenException(ErrorCode.E3023);
    } catch (AuthenticationException ex) {
      throw new ForbiddenException(ErrorCode.E3060);
    }
  }

  private static String getUid(Authentication authentication) {
    return ((UidObject) authentication.getPrincipal()).getUid();
  }
}
