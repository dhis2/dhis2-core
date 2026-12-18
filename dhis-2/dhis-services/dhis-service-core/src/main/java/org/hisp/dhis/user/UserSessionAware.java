/*
 * Copyright (c) 2004-2024, University of Oslo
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
package org.hisp.dhis.user;

import javax.annotation.Nonnull;
import org.springframework.security.authentication.event.InteractiveAuthenticationSuccessEvent;
import org.springframework.security.core.session.SessionDestroyedEvent;

/**
 * Event listeners in spring require the called method to be accessible though an interface of the
 * implementing service. Therefore, these methods are exposed in this interface as we otherwise do
 * not want to have them in {@link UserSettingsService}.
 *
 * @author Jan Bernitt
 */
public interface UserSessionAware {

  /**
   * Loads the settings of a user at login and holds them for all sessions of the user. Per request
   * authentication (API token, HTTP basic) does not count as login; those requests use the held
   * settings, see {@link #onSessionRequest(String)}.
   *
   * @param event used to track newly created user sessions
   */
  void onSessionInit(InteractiveAuthenticationSuccessEvent event);

  /**
   * Makes sure the settings of a user are held while the user has a session. They are held from
   * login on, but they are dropped when any session of the user ends, also when the user has
   * another session.
   *
   * <p>The current request uses the settings held or loaded here until it ends, also when the held
   * settings are dropped meanwhile.
   *
   * @param username of the user that makes a request
   */
  void onSessionRequest(@Nonnull String username);

  /**
   * @param event used to track session that are no longer valid
   */
  void onSessionExpired(SessionDestroyedEvent event);
}
