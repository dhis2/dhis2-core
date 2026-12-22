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
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.common.OpenApi;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.dxf2.webmessage.WebMessage;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.jsontree.JsonValue;
import org.hisp.dhis.security.passkey.Passkey;
import org.hisp.dhis.security.passkey.PasskeyService;
import org.hisp.dhis.user.CurrentUser;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets users manage their own passkeys. Changes need an interactive session with a recent sign-in,
 * see {@link MeReauthenticationController}.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@OpenApi.Document(
    entity = User.class,
    classifiers = {"team:platform", "purpose:support"})
@RestController
@RequestMapping("/api/me/passkeys")
@RequiredArgsConstructor
public class MePasskeyController {

  private final PasskeyService passkeyService;

  public record RegisterPasskeyParams(
      @JsonProperty JsonNode credential, @JsonProperty String label) {}

  public record PasskeyLabelParams(@JsonProperty String label) {}

  /** Returns WebAuthn creation options for {@code navigator.credentials.create()}. */
  @OpenApi.Response(JsonValue.class)
  @PostMapping(value = "/options", produces = APPLICATION_JSON_VALUE)
  public String startRegistration()
      throws NotFoundException, ForbiddenException, ConflictException {
    return passkeyService.startRegistration(getAuthentication());
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Passkey finishRegistration(@RequestBody RegisterPasskeyParams params)
      throws NotFoundException, ForbiddenException, ConflictException, BadRequestException {
    return passkeyService.finishRegistration(
        getAuthentication(), String.valueOf(params.credential()), params.label());
  }

  @GetMapping
  public List<Passkey> getPasskeys(@CurrentUser UserDetails currentUser) throws NotFoundException {
    return passkeyService.getPasskeys(currentUser);
  }

  @PutMapping("/{uid}/label")
  public WebMessage renamePasskey(
      @OpenApi.Param(String.class) @PathVariable UID uid, @RequestBody PasskeyLabelParams params)
      throws NotFoundException, ForbiddenException, ConflictException, BadRequestException {
    passkeyService.renamePasskey(getAuthentication(), uid, params.label());
    return ok("Passkey renamed");
  }

  @DeleteMapping("/{uid}")
  public WebMessage deletePasskey(@OpenApi.Param(String.class) @PathVariable UID uid)
      throws NotFoundException, ForbiddenException, ConflictException {
    passkeyService.deletePasskey(getAuthentication(), uid);
    return ok("Passkey deleted");
  }
}
