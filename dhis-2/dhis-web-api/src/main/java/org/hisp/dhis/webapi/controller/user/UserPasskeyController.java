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

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.common.OpenApi;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.dxf2.webmessage.WebMessage;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.security.passkey.Passkey;
import org.hisp.dhis.security.passkey.PasskeyService;
import org.hisp.dhis.user.CurrentUser;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets admins see and reset the passkeys of users they may modify, for example when a user lost a
 * device. Users manage their own passkeys with {@link MePasskeyController}.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@OpenApi.Document(
    entity = User.class,
    classifiers = {"team:platform", "purpose:support"})
@RestController
@RequestMapping("/api/users/{uid}/passkeys")
@RequiredArgsConstructor
public class UserPasskeyController {

  private final PasskeyService passkeyService;

  @GetMapping
  public List<Passkey> getPasskeys(
      @OpenApi.Param({UID.class, User.class}) @PathVariable UID uid,
      @CurrentUser UserDetails currentUser)
      throws NotFoundException, ForbiddenException {
    return passkeyService.getPasskeys(currentUser, uid);
  }

  @DeleteMapping
  public WebMessage resetPasskeys(
      @OpenApi.Param({UID.class, User.class}) @PathVariable UID uid,
      @CurrentUser UserDetails currentUser)
      throws NotFoundException, ForbiddenException {
    passkeyService.resetPasskeys(currentUser, uid);
    return ok("Passkeys deleted");
  }

  @DeleteMapping("/{passkeyUid}")
  public WebMessage resetPasskey(
      @OpenApi.Param({UID.class, User.class}) @PathVariable UID uid,
      @OpenApi.Param(String.class) @PathVariable UID passkeyUid,
      @CurrentUser UserDetails currentUser)
      throws NotFoundException, ForbiddenException {
    passkeyService.resetPasskey(currentUser, uid, passkeyUid);
    return ok("Passkey deleted");
  }
}
