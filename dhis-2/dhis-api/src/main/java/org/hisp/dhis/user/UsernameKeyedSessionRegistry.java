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
package org.hisp.dhis.user;

import java.security.Principal;
import java.util.List;
import javax.annotation.Nonnull;
import org.springframework.security.core.AuthenticatedPrincipal;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * In-memory session registry that keys every session by the username of its principal, as the
 * Redis-backed {@code SpringSessionBackedSessionRegistry} does.
 *
 * <p>{@link SessionRegistryImpl} keys sessions by principal equality. DHIS2 has several principal
 * types for the same user: a {@code UserDetailsImpl} after a password login, a {@code DhisOidcUser}
 * after a federated OIDC login, and the bare username that the OAuth2 authorization server keeps on
 * a persisted authorization. They never equal each other, so a lookup with one type missed sessions
 * registered with another. Keying by username makes all of them find the same sessions, for example
 * when the authorization server sets the {@code sid} claim of an ID token and later checks it at
 * RP-Initiated Logout.
 *
 * <p>The principal stored in each {@link SessionInformation} is the username.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
public class UsernameKeyedSessionRegistry extends SessionRegistryImpl {

  @Override
  public void registerNewSession(String sessionId, Object principal) {
    super.registerNewSession(sessionId, username(principal));
  }

  @Override
  public List<SessionInformation> getAllSessions(Object principal, boolean includeExpiredSessions) {
    return super.getAllSessions(username(principal), includeExpiredSessions);
  }

  /**
   * Resolves the username the same way {@link
   * org.springframework.security.authentication.AbstractAuthenticationToken#getName()} does, so a
   * principal and its authentication resolve to the same key.
   */
  @Nonnull
  static String username(@Nonnull Object principal) {
    if (principal instanceof UserDetails userDetails) {
      return userDetails.getUsername();
    }
    if (principal instanceof AuthenticatedPrincipal authenticatedPrincipal) {
      return authenticatedPrincipal.getName();
    }
    if (principal instanceof Principal namedPrincipal) {
      return namedPrincipal.getName();
    }
    return principal.toString();
  }
}
