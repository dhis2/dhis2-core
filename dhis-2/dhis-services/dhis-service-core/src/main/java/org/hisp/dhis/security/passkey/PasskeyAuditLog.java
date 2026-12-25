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

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hisp.dhis.commons.util.TextUtils;
import org.hisp.dhis.security.ForwardedIpAwareWebAuthenticationDetails;
import org.hisp.dhis.user.User;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetails;

/**
 * Logs what happens to passkeys, in the format {@link
 * org.hisp.dhis.security.AuthenticationLoggerListener} uses for sign-ins.
 *
 * <p>Passkeys are logged by UID. Their label is chosen by the user and could forge log entries.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Slf4j
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class PasskeyAuditLog {

  enum Event {
    PASSKEY_REGISTERED("PasskeyRegistered"),
    PASSKEY_REGISTRATION_FAILED("PasskeyRegistrationFailed"),
    PASSKEY_RENAMED("PasskeyRenamed"),
    PASSKEY_DELETED("PasskeyDeleted"),
    PASSKEY_RESET("PasskeyReset"),
    PASSKEY_REAUTHENTICATION_FAILED("PasskeyReauthenticationFailed"),
    PASSKEY_COUNTER_ANOMALY("PasskeyCounterAnomaly");

    private final String logName;

    Event(String logName) {
      this.logName = logName;
    }
  }

  /**
   * @param user owner of the passkey
   * @param details more {@code key: value} pairs
   */
  static void log(@Nonnull Event event, @Nonnull User user, @Nonnull String details) {
    String ip = getIpAddress(SecurityContextHolder.getContext().getAuthentication());
    String message =
        "Authentication event: %s; username: %s; %s"
            .formatted(event.logName, user.getUsername(), details);
    log.info(TextUtils.removeNonEssentialChars(ip == null ? message : message + "; ip: " + ip));
  }

  /** The address the acting user signed in from. */
  @CheckForNull
  private static String getIpAddress(@CheckForNull Authentication current) {
    if (current == null) {
      return null;
    }
    if (current.getDetails() instanceof ForwardedIpAwareWebAuthenticationDetails details) {
      return details.getIp();
    }
    return current.getDetails() instanceof WebAuthenticationDetails details
        ? details.getRemoteAddress()
        : null;
  }
}
