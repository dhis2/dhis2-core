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
package org.hisp.dhis.webapi.security.config;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Date;
import java.util.Map;
import java.util.Set;
import javax.annotation.CheckForNull;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.security.oauth2.authorization.Dhis2OAuth2AuthorizationService;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;

/**
 * Binds an OpenID Connect authorization to the session that authorized the client. The {@code sid}
 * claim of the ID token then names that session, and {@code auth_time} is its login time.
 *
 * <p>Spring Authorization Server does not know which session authorized the client when the client
 * exchanges the code. It takes the user's most recently used session instead. If that is another
 * session, RP-Initiated Logout rejects the ID token in the session that authorized the client.
 *
 * <p>A login through {@code /api/auth/login} or a federated OIDC provider always creates a new
 * session, as protection against session fixation, so the creation time of the session is the login
 * time. Some other paths, for example account registration, sign the user in to an existing
 * session. {@code auth_time} is then the creation time of that session, which is earlier than the
 * login.
 *
 * <p>This strategy runs at {@code /oauth2/authorize}, after the authorization code is issued and
 * before it is sent to the client. It replaces the default strategy of the authorization server and
 * keeps what that one does: it registers a session that the {@link SessionRegistry} does not know.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@RequiredArgsConstructor
class OidcSessionBindingStrategy implements SessionAuthenticationStrategy {

  private static final String SID_CLAIM = "sid";

  /**
   * Authorization attributes that hold the claims. The session id itself is never stored. A {@code
   * sid} without an {@code auth_time} means that the client was authorized without a session.
   */
  private static final String SID_ATTRIBUTE = OidcSessionBindingStrategy.class.getName() + ".sid";

  private static final String AUTH_TIME_ATTRIBUTE =
      OidcSessionBindingStrategy.class.getName() + ".auth_time";

  private final SessionRegistry sessionRegistry;
  private final Dhis2OAuth2AuthorizationService authorizationService;

  @Override
  public void onAuthentication(
      Authentication authentication, HttpServletRequest request, HttpServletResponse response) {
    if (!(authentication
        instanceof OAuth2AuthorizationCodeRequestAuthenticationToken codeRequest)) {
      return;
    }

    // The scopes of the result are the granted ones. The client can get an ID token without a
    // granted openid scope, so every authorization is bound.
    authorizationService.addAttributes(
        codeRequest.getAuthorizationCode().getTokenValue(),
        sessionAttributes(request.getSession(false), codeRequest));
  }

  private Map<String, Object> sessionAttributes(
      @CheckForNull HttpSession session,
      OAuth2AuthorizationCodeRequestAuthenticationToken codeRequest) {
    if (session == null) {
      return Map.of(SID_ATTRIBUTE, "");
    }

    String sessionId = session.getId();
    if (codeRequest.getScopes().contains(OidcScopes.OPENID)
        && sessionRegistry.getSessionInformation(sessionId) == null) {
      Authentication user = (Authentication) codeRequest.getPrincipal();
      sessionRegistry.registerNewSession(sessionId, user.getName());
    }

    try {
      Date loginTime = new Date(session.getCreationTime());
      return Map.of(SID_ATTRIBUTE, sidClaim(sessionId), AUTH_TIME_ATTRIBUTE, loginTime);
    } catch (IllegalStateException ex) {
      // A concurrent logout has invalidated the session, maybe before it was registered here
      sessionRegistry.removeSessionInformation(sessionId);
      return Map.of(SID_ATTRIBUTE, "");
    }
  }

  /**
   * Sets the {@code sid} and {@code auth_time} claims from the session bound to the authorization.
   * Removes them if the client was authorized without a session. An authorization stored before
   * this binding existed keeps the claims that Spring Authorization Server chose.
   */
  static void setSessionClaims(JwtEncodingContext idTokenContext) {
    OAuth2Authorization authorization = idTokenContext.getAuthorization();
    if (authorization == null) {
      return;
    }
    String sid = authorization.getAttribute(SID_ATTRIBUTE);
    if (sid == null) {
      return;
    }
    Date authTime = authorization.getAttribute(AUTH_TIME_ATTRIBUTE);
    if (authTime == null) {
      idTokenContext
          .getClaims()
          .claims(
              claims -> claims.keySet().removeAll(Set.of(SID_CLAIM, IdTokenClaimNames.AUTH_TIME)));
      return;
    }
    idTokenContext.getClaims().claim(SID_CLAIM, sid).claim(IdTokenClaimNames.AUTH_TIME, authTime);
  }

  /** The hash that {@code OidcLogoutAuthenticationProvider} compares the {@code sid} claim with. */
  private static String sidClaim(String sessionId) {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256")
              .digest(sessionId.getBytes(StandardCharsets.US_ASCII));
      return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
