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
package org.hisp.dhis.webapi.controller.user;

import static org.hisp.dhis.dxf2.webmessage.WebMessageUtils.ok;
import static org.hisp.dhis.user.CurrentUserUtil.getAuthentication;
import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.common.OpenApi;
import org.hisp.dhis.dxf2.webmessage.WebMessage;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.jsontree.JsonValue;
import org.hisp.dhis.security.passkey.PasskeyService;
import org.hisp.dhis.user.User;
import org.hisp.dhis.webapi.security.passkey.PasswordReauthenticationService;
import org.hisp.dhis.webapi.security.passkey.SessionAuthentications;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets users confirm their identity in a session they signed in to a while ago, before they change
 * their passkeys. It takes the same as signing in: a password, with a code if the user has
 * two-factor authentication, or a passkey.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@OpenApi.Document(
    entity = User.class,
    classifiers = {"team:platform", "purpose:support"})
@RestController
@RequestMapping("/api/me/reauthenticate")
@RequiredArgsConstructor
public class MeReauthenticationController {

  private final PasskeyService passkeyService;
  private final PasswordReauthenticationService passwordReauthenticationService;

  public record PasswordReauthenticationParams(
      @JsonProperty String password, @JsonProperty String twoFactorCode) {}

  @PostMapping("/password")
  public WebMessage confirmPassword(
      @RequestBody PasswordReauthenticationParams params,
      HttpServletRequest request,
      HttpServletResponse response)
      throws NotFoundException, ForbiddenException, ConflictException {
    passwordReauthenticationService.reauthenticate(
        params.password(), params.twoFactorCode(), request, response);
    return ok("Identity confirmed");
  }

  /** Returns WebAuthn request options for {@code navigator.credentials.get()}. */
  @OpenApi.Response(JsonValue.class)
  @PostMapping(value = "/passkey/options", produces = APPLICATION_JSON_VALUE)
  public String startPasskey() throws NotFoundException, ForbiddenException, ConflictException {
    return passkeyService.startReauthentication(getAuthentication());
  }

  @PostMapping("/passkey")
  public WebMessage confirmPasskey(
      @RequestBody JsonNode credential, HttpServletRequest request, HttpServletResponse response)
      throws NotFoundException, ForbiddenException, ConflictException {
    SessionAuthentications.replace(
        passkeyService.finishReauthentication(getAuthentication(), credential.toString()),
        request,
        response);
    return ok("Identity confirmed");
  }
}
