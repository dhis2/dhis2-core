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
package org.hisp.dhis.webapi.controller.security;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.text.ParseException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.annotation.CheckForNull;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.jsontree.JsonValue;
import org.hisp.dhis.security.oidc.DhisOidcClientRegistration;
import org.hisp.dhis.security.oidc.DhisOidcProviderRepository;
import org.hisp.dhis.security.oidc.DhisOidcUser;
import org.hisp.dhis.test.webapi.ControllerWithJwtTokenAuthTestBase;
import org.hisp.dhis.user.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.session.SessionInformation;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/**
 * OpenID Connect RP-Initiated Logout at {@code /connect/logout}, driven end to end through the
 * authorization server filter chain: form login, a public PKCE client registered through {@code
 * /api/oAuth2Clients}, {@code /oauth2/authorize} with consent, {@code /oauth2/token}, then logout
 * with the issued ID token as {@code id_token_hint}.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@ActiveProfiles("oauth2-authorization-server-test")
class OidcRpInitiatedLogoutTest extends ControllerWithJwtTokenAuthTestBase {

  private static final String REDIRECT_URI = "http://localhost:9000/callback";
  private static final String POST_LOGOUT_REDIRECT_URI = "http://localhost:9000/";

  /** The PKCE code verifier from the example in RFC 7636, appendix B. */
  private static final String CODE_VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";

  private static final Pattern HIDDEN_STATE =
      Pattern.compile("name=\"state\"\\s+value=\"([^\"]+)\"");

  @Autowired private OAuth2AuthorizationService authorizationService;
  @Autowired private SessionRegistry sessionRegistry;
  @Autowired private RegisteredClientRepository registeredClientRepository;
  @Autowired private DhisOidcProviderRepository dhisOidcProviderRepository;
  @Autowired private PasswordEncoder passwordEncoder;

  /** A browser session signed in to DHIS2 and the ID token the relying party received. */
  private record SignedIn(MockHttpSession session, String clientId, String idToken) {}

  /** MockMvc fires no servlet session listener, so nothing else removes the registry entries. */
  @AfterEach
  void clearSessionRegistry() {
    userService.invalidateAllSessions();
  }

  static Stream<Arguments> logoutRequests() {
    return Stream.of(
        Arguments.of(true, true, POST_LOGOUT_REDIRECT_URI),
        Arguments.of(true, false, "/"),
        Arguments.of(false, false, "/"));
  }

  @ParameterizedTest(name = "client_id={0}, post_logout_redirect_uri={1}")
  @MethodSource("logoutRequests")
  void logoutEndsSessionAndRedirects(
      boolean sendClientId, boolean sendRedirectUri, String expectedLocation) throws Exception {
    SignedIn signedIn = signIn();
    String sessionId = signedIn.session().getId();
    assertNotNull(sessionRegistry.getSessionInformation(sessionId));

    UriComponentsBuilder logout =
        UriComponentsBuilder.fromPath("/connect/logout")
            .queryParam("id_token_hint", signedIn.idToken());
    if (sendClientId) {
      logout.queryParam("client_id", signedIn.clientId());
    }
    if (sendRedirectUri) {
      logout.queryParam("post_logout_redirect_uri", POST_LOGOUT_REDIRECT_URI);
    }
    MockHttpServletResponse response =
        mvc.perform(get(logout.encode().build().toUri()).session(signedIn.session()))
            .andReturn()
            .getResponse();

    assertEquals(302, response.getStatus(), response.getErrorMessage());
    assertEquals(expectedLocation, response.getHeader(HttpHeaders.LOCATION));
    // MockMvc fires no servlet session listener, so the registry entry is not checked here: in a
    // server, HttpSessionEventPublisher removes it when the session is invalidated.
    assertTrue(signedIn.session().isInvalid(), "the DHIS2 HTTP session must be invalidated");
    assertSignedOut(signedIn.session());
  }

  @Test
  void registeredClientRepositoryFindsTheClientOfAnAuthorizationById() throws Exception {
    SignedIn signedIn = signIn();
    OAuth2Authorization authorization =
        authorizationService.findByToken(
            signedIn.idToken(), new OAuth2TokenType(OidcParameterNames.ID_TOKEN));
    assertNotNull(authorization);
    String registeredClientId = authorization.getRegisteredClientId();

    RegisteredClient byId = registeredClientRepository.findById(registeredClientId);

    assertNotNull(
        byId,
        "findById('%s') for client_id '%s'".formatted(registeredClientId, signedIn.clientId()));
    assertEquals(signedIn.clientId(), byId.getClientId());
  }

  @Test
  void logoutRejectsUnregisteredPostLogoutRedirectUri() throws Exception {
    SignedIn signedIn = signIn();

    MockHttpServletResponse response =
        mvc.perform(
                query(
                        "/connect/logout",
                        "id_token_hint",
                        signedIn.idToken(),
                        "post_logout_redirect_uri",
                        "https://evil.example/")
                    .session(signedIn.session()))
            .andReturn()
            .getResponse();

    assertEquals(400, response.getStatus());
    assertNotNull(response.getErrorMessage());
    assertTrue(
        response.getErrorMessage().contains("post_logout_redirect_uri"),
        response.getErrorMessage());
    assertNull(response.getHeader(HttpHeaders.LOCATION));
    assertFalse(signedIn.session().isInvalid());
    assertEquals(200, meStatus(signedIn.session()));
  }

  @Test
  void logoutAcceptsExpiredIdToken() throws Exception {
    SignedIn signedIn = signIn();
    expireIdToken(signedIn.idToken());

    MockHttpServletResponse response =
        mvc.perform(
                query(
                        "/connect/logout",
                        "id_token_hint",
                        signedIn.idToken(),
                        "post_logout_redirect_uri",
                        POST_LOGOUT_REDIRECT_URI)
                    .session(signedIn.session()))
            .andReturn()
            .getResponse();

    assertEquals(302, response.getStatus(), response.getErrorMessage());
    assertEquals(POST_LOGOUT_REDIRECT_URI, response.getHeader(HttpHeaders.LOCATION));
    assertTrue(signedIn.session().isInvalid());
  }

  @Test
  void logoutWithoutSessionStillRedirectsToRegisteredUri() throws Exception {
    SignedIn signedIn = signIn();

    MockHttpServletResponse response =
        mvc.perform(
                query(
                    "/connect/logout",
                    "id_token_hint",
                    signedIn.idToken(),
                    "client_id",
                    signedIn.clientId(),
                    "post_logout_redirect_uri",
                    POST_LOGOUT_REDIRECT_URI))
            .andReturn()
            .getResponse();

    assertEquals(302, response.getStatus(), response.getErrorMessage());
    assertEquals(POST_LOGOUT_REDIRECT_URI, response.getHeader(HttpHeaders.LOCATION));
    assertFalse(signedIn.session().isInvalid());
  }

  /** The scope {@code openid} alone needs no consent, so the first request issues the code. */
  @ParameterizedTest(name = "scope={0}, other session used before the code exchange={1}")
  @CsvSource({"openid profile, false", "openid profile, true", "openid, true"})
  void logoutEndsOnlyTheSessionThatAuthorizedTheClient(
      String scope, boolean useOtherSessionBeforeExchange) throws Exception {
    MockHttpSession session = passwordLogin();
    String clientId = registerClient(session);
    MockHttpSession otherSession = passwordLogin();
    String code = authorize(session, clientId, scope, "openid".equals(scope) ? null : "profile");
    if (useOtherSessionBeforeExchange) {
      assertEquals(200, meStatus(otherSession));
    }
    String idToken = exchange(code, clientId);

    MockHttpServletResponse fromOtherSession = logout(otherSession, idToken);
    assertEquals(400, fromOtherSession.getStatus(), "the ID token belongs to the first session");
    assertEquals(
        "[invalid_token] OpenID Connect 1.0 Logout Request Parameter: sid",
        fromOtherSession.getErrorMessage());
    assertEquals(200, meStatus(otherSession));
    assertEquals(200, meStatus(session));

    assertLogoutEndsSession(session, idToken);
    assertEquals(200, meStatus(otherSession));
  }

  /**
   * The authorization server issues an ID token when the client requested {@code openid}, even if
   * the user granted no scope. It accepts such a request if the user consented to another scope
   * before.
   */
  @Test
  void logoutEndsTheAuthorizingSessionWhenNoScopeWasGranted() throws Exception {
    MockHttpSession session = passwordLogin();
    String clientId = registerClient(session);
    authorize(session, clientId, "profile", "profile");
    passwordLogin();

    String code = authorize(session, clientId, "openid username", null);
    assertEquals(Set.of(), findByCode(code).getAuthorizedScopes());

    assertLogoutEndsSession(session, exchange(code, clientId));
  }

  @Test
  void idTokenNamesNoSessionWhenTheSessionEndsDuringTheAuthorization() throws Exception {
    MockHttpSession otherSession = passwordLogin();
    String clientId = registerClient(otherSession);
    MockHttpSession endedSession =
        new MockHttpSession() {
          @Override
          public long getCreationTime() {
            throw new IllegalStateException("The session has already been invalidated");
          }
        };
    endedSession.setAttribute(
        HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
        otherSession.getAttribute(
            HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY));

    String idToken = exchange(authorize(endedSession, clientId, "openid", null), clientId);

    JWTClaimsSet claims = SignedJWT.parse(idToken).getJWTClaimsSet();
    assertNull(claims.getClaim("sid"));
    assertNull(claims.getClaim("auth_time"));
    assertNull(sessionRegistry.getSessionInformation(endedSession.getId()));
  }

  @Test
  void refreshedIdTokenKeepsTheAuthorizingSession() throws Exception {
    MockHttpSession session = passwordLogin();
    String clientId =
        registerClient(
            session,
            "'clientAuthenticationMethods':'client_secret_basic','clientSecret':'%s'"
                .formatted(passwordEncoder.encode("secret")));
    String basicAuth = "Basic " + HttpHeaders.encodeBasicAuth(clientId, "secret", null);
    JsonObject issued =
        requestTokens(
            codeExchange(authorize(session, clientId), clientId)
                .header(HttpHeaders.AUTHORIZATION, basicAuth));
    waitForNextSecond();
    passwordLogin();

    JsonObject refreshed =
        requestTokens(
            post("/oauth2/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .header(HttpHeaders.AUTHORIZATION, basicAuth)
                .param("grant_type", "refresh_token")
                .param("refresh_token", issued.getString("refresh_token").string()));

    String idToken = refreshed.getString("id_token").string();
    JWTClaimsSet issuedClaims =
        SignedJWT.parse(issued.getString("id_token").string()).getJWTClaimsSet();
    JWTClaimsSet refreshedClaims = SignedJWT.parse(idToken).getJWTClaimsSet();
    assertNotEquals(issuedClaims.getJWTID(), refreshedClaims.getJWTID());
    assertEquals(issuedClaims.getClaim("sid"), refreshedClaims.getClaim("sid"));
    assertEquals(issuedClaims.getClaim("auth_time"), refreshedClaims.getClaim("auth_time"));
    assertLogoutEndsSession(session, idToken);
  }

  @Test
  void authTimeIsTheLoginTimeOfTheSessionThatAuthorizedTheClient() throws Exception {
    MockHttpSession sessionBeforeLogin = new MockHttpSession();
    waitForNextSecond();
    Instant beforeLogin = Instant.now();
    MockHttpSession session = passwordLogin(sessionBeforeLogin);
    Instant afterLogin = Instant.now();
    String clientId = registerClient(session);

    waitForNextSecond();
    passwordLogin();
    assertEquals(200, meStatus(session));

    assertAuthTimeBetween(beforeLogin, afterLogin, issueIdToken(session, clientId));
  }

  /** An authorization code issued by a version that did not store the authorizing session. */
  @Test
  void exchangesCodeStoredWithoutTheAuthorizingSession() throws Exception {
    MockHttpSession session = passwordLogin();
    String clientId = registerClient(session);
    String code = authorize(session, clientId);
    authorizationService.save(
        OAuth2Authorization.from(findByCode(code))
            .attributes(
                attributes -> {
                  attributes
                      .keySet()
                      .retainAll(List.of(OAuth2AuthorizationRequest.class.getName()));
                  attributes.put(
                      Principal.class.getName(),
                      new UsernamePasswordAuthenticationToken(
                          "admin", null, List.of(new SimpleGrantedAuthority("ALL"))));
                })
            .build());

    String idToken = exchange(code, clientId);

    assertNotNull(SignedJWT.parse(idToken).getJWTClaimsSet().getDateClaim("auth_time"));
    assertLogoutEndsSession(session, idToken);
  }

  @Test
  void logoutEndsFederatedOidcLoginSession() throws Exception {
    injectAdminIntoSecurityContext();
    User user = createUserWithAuth("feduser");
    user.setOpenId(MockIdentityProvider.EMAIL);
    user.setExternalAuth(true);
    userService.updateUser(user);
    String adminSessionClientId = registerClient(passwordLogin());

    try (MockIdentityProvider idp = new MockIdentityProvider()) {
      MockHttpSession sessionBeforeLogin = new MockHttpSession();
      waitForNextSecond();
      Instant beforeLogin = Instant.now();
      MockHttpSession session = federatedLogin(idp, sessionBeforeLogin);
      Instant afterLogin = Instant.now();
      Authentication sessionAuthentication = sessionAuthentication(session);
      // The session holds what the OIDC login really produces: a DhisOidcUser whose own name is
      // the IdP sub, inside a token whose name is the DHIS2 username.
      assertInstanceOf(OAuth2AuthenticationToken.class, sessionAuthentication);
      DhisOidcUser oidcUser =
          assertInstanceOf(DhisOidcUser.class, sessionAuthentication.getPrincipal());
      assertEquals(MockIdentityProvider.SUBJECT, oidcUser.getName());
      assertEquals("feduser", sessionAuthentication.getName());
      assertEquals(
          List.of(session.getId()),
          sessionRegistry.getAllSessions("feduser", false).stream()
              .map(SessionInformation::getSessionId)
              .toList());
      waitForNextSecond();
      assertEquals(200, meStatus(session));
      String idToken = issueIdToken(session, adminSessionClientId);
      assertAuthTimeBetween(beforeLogin, afterLogin, idToken);

      MockHttpServletResponse response =
          mvc.perform(
                  query(
                          "/connect/logout",
                          "id_token_hint",
                          idToken,
                          "client_id",
                          adminSessionClientId,
                          "post_logout_redirect_uri",
                          POST_LOGOUT_REDIRECT_URI)
                      .session(session))
              .andReturn()
              .getResponse();

      assertEquals(302, response.getStatus(), response.getErrorMessage());
      assertEquals(POST_LOGOUT_REDIRECT_URI, response.getHeader(HttpHeaders.LOCATION));
      assertTrue(session.isInvalid(), "the DHIS2 HTTP session must be invalidated");
      assertSignedOut(session);
    }
  }

  private SignedIn signIn() throws Exception {
    MockHttpSession session = passwordLogin();
    String clientId = registerClient(session);
    return new SignedIn(session, clientId, issueIdToken(session, clientId));
  }

  private MockHttpSession passwordLogin() throws Exception {
    return passwordLogin(new MockHttpSession());
  }

  /** Signs admin in with a password. Login replaces the session, so the new one is returned. */
  private MockHttpSession passwordLogin(MockHttpSession sessionBeforeLogin) throws Exception {
    MvcResult login =
        mvc.perform(
                post("/api/auth/login")
                    .session(sessionBeforeLogin)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"admin\",\"password\":\"district\"}"))
            .andReturn();
    assertEquals(200, login.getResponse().getStatus(), login.getResponse().getContentAsString());
    MockHttpSession session = (MockHttpSession) login.getRequest().getSession(false);
    assertNotNull(session);
    assertEquals(200, meStatus(session));
    return session;
  }

  /**
   * Signs in through DHIS2's federated OIDC login against a mock identity provider: the real {@code
   * /oauth2/authorization/{id}} redirect, then the real callback, which exchanges the code at the
   * provider's token endpoint and verifies the ID token against its JWKS.
   */
  private MockHttpSession federatedLogin(
      MockIdentityProvider idp, MockHttpSession sessionBeforeLogin) throws Exception {
    String registrationId = "mockidp" + CodeGenerator.generateUid().toLowerCase();
    dhisOidcProviderRepository.addRegistration(idp.registration(registrationId));
    try {
      MvcResult start =
          mvc.perform(
                  get("/oauth2/authorization/" + registrationId)
                      .session(sessionBeforeLogin)
                      .accept(MediaType.TEXT_HTML))
              .andReturn();
      String idpLocation = start.getResponse().getHeader(HttpHeaders.LOCATION);
      assertNotNull(idpLocation, "status " + start.getResponse().getStatus());
      assertTrue(idpLocation.startsWith(idp.issuer()), idpLocation);
      UriComponents authorizationRequest = UriComponentsBuilder.fromUriString(idpLocation).build();
      idp.expectNonce(
          UriUtils.decode(
              authorizationRequest.getQueryParams().getFirst("nonce"), StandardCharsets.UTF_8));

      MvcResult callback =
          mvc.perform(
                  query(
                          "/oauth2/code/" + registrationId,
                          "code",
                          "idp-code",
                          "state",
                          UriUtils.decode(
                              authorizationRequest.getQueryParams().getFirst("state"),
                              StandardCharsets.UTF_8))
                      .session((MockHttpSession) start.getRequest().getSession(false)))
              .andReturn();
      String loginLocation = callback.getResponse().getHeader(HttpHeaders.LOCATION);
      assertFalse(
          loginLocation == null || loginLocation.contains("oidcFailure"),
          "federated login failed: " + loginLocation);
      MockHttpSession session = (MockHttpSession) callback.getRequest().getSession(false);
      assertNotNull(session);
      assertEquals(200, meStatus(session));
      return session;
    } finally {
      // The key set is a live view of the registrations.
      dhisOidcProviderRepository.getAllRegistrationId().remove(registrationId);
    }
  }

  private static Authentication sessionAuthentication(MockHttpSession session) {
    SecurityContext context =
        (SecurityContext)
            session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
    assertNotNull(context);
    return context.getAuthentication();
  }

  /** Registers the public PKCE relying party through the REST API with the given admin session. */
  private String registerClient(MockHttpSession session) throws Exception {
    return registerClient(session, "'clientAuthenticationMethods':'none'");
  }

  private String registerClient(MockHttpSession session, String clientAuthentication)
      throws Exception {
    String clientId = "logout-rp-" + CodeGenerator.generateUid();
    MockHttpServletResponse created =
        mvc.perform(
                post("/api/oAuth2Clients")
                    .session(session)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        ("{'clientId':'%s',%s,"
                                + "'authorizationGrantTypes':'authorization_code,refresh_token',"
                                + "'scopes':'openid,profile,username','redirectUris':'%s',"
                                + "'postLogoutRedirectUris':'%s'}")
                            .formatted(
                                clientId,
                                clientAuthentication,
                                REDIRECT_URI,
                                POST_LOGOUT_REDIRECT_URI)
                            .replace('\'', '"')))
            .andReturn()
            .getResponse();
    assertEquals(201, created.getStatus(), created.getContentAsString());
    return clientId;
  }

  /** Token times have a resolution of one second. */
  private static void waitForNextSecond() {
    long currentSecond = Instant.now().getEpochSecond();
    await().until(() -> Instant.now().getEpochSecond() > currentSecond);
  }

  private static void assertAuthTimeBetween(Instant from, Instant to, String idToken)
      throws ParseException {
    Date authTime = SignedJWT.parse(idToken).getJWTClaimsSet().getDateClaim("auth_time");
    assertNotNull(authTime);
    assertFalse(
        authTime.toInstant().isBefore(from.truncatedTo(ChronoUnit.SECONDS))
            || authTime.toInstant().isAfter(to),
        "auth_time %s must be the login time, %s to %s".formatted(authTime.toInstant(), from, to));
  }

  /**
   * Runs /oauth2/authorize (with consent) and /oauth2/token in the session; returns the ID token.
   */
  private String issueIdToken(MockHttpSession session, String clientId) throws Exception {
    return exchange(authorize(session, clientId), clientId);
  }

  private String authorize(MockHttpSession session, String clientId) throws Exception {
    return authorize(session, clientId, "openid profile", "profile");
  }

  /** Runs /oauth2/authorize (with consent) in the session; returns the authorization code. */
  private String authorize(
      MockHttpSession session,
      String clientId,
      String requestedScopes,
      @CheckForNull String grantedScope)
      throws Exception {
    MockHttpServletResponse authorize =
        mvc.perform(
                query(
                        "/oauth2/authorize",
                        "response_type",
                        "code",
                        "client_id",
                        clientId,
                        "redirect_uri",
                        REDIRECT_URI,
                        "scope",
                        requestedScopes,
                        "state",
                        "rp-state",
                        "code_challenge",
                        codeChallenge(CODE_VERIFIER),
                        "code_challenge_method",
                        "S256")
                    .session(session)
                    .accept(MediaType.TEXT_HTML))
            .andReturn()
            .getResponse();
    String callback = authorize.getHeader(HttpHeaders.LOCATION);
    if ("openid".equals(requestedScopes)) {
      assertEquals(302, authorize.getStatus(), "no consent page for openid alone");
    }
    if (authorize.getStatus() == 200) {
      Matcher consentState = HIDDEN_STATE.matcher(authorize.getContentAsString());
      assertTrue(consentState.find(), authorize.getContentAsString());
      MockHttpServletRequestBuilder consent =
          post("/oauth2/authorize")
              .session(session)
              .contentType(MediaType.APPLICATION_FORM_URLENCODED)
              .param("client_id", clientId)
              .param("state", consentState.group(1));
      if (grantedScope != null) {
        consent.param("scope", grantedScope);
      }
      callback = mvc.perform(consent).andReturn().getResponse().getHeader(HttpHeaders.LOCATION);
    }
    assertNotNull(
        callback, "authorize " + authorize.getStatus() + " " + authorize.getErrorMessage());
    UriComponents callbackUri = UriComponentsBuilder.fromUriString(callback).build();
    String code = callbackUri.getQueryParams().getFirst("code");
    assertNotNull(code, callback);
    return code;
  }

  private OAuth2Authorization findByCode(String code) {
    OAuth2Authorization authorization =
        authorizationService.findByToken(code, new OAuth2TokenType(OAuth2ParameterNames.CODE));
    assertNotNull(authorization);
    return authorization;
  }

  /** Exchanges the authorization code at /oauth2/token; returns the ID token. */
  private String exchange(String code, String clientId) throws Exception {
    String idToken = requestTokens(codeExchange(code, clientId)).getString("id_token").string();
    assertNotNull(idToken);
    return idToken;
  }

  private static MockHttpServletRequestBuilder codeExchange(String code, String clientId) {
    return post("/oauth2/token")
        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
        .param("grant_type", "authorization_code")
        .param("client_id", clientId)
        .param("code", code)
        .param("redirect_uri", REDIRECT_URI)
        .param("code_verifier", CODE_VERIFIER);
  }

  private JsonObject requestTokens(MockHttpServletRequestBuilder request) throws Exception {
    MockHttpServletResponse token = mvc.perform(request).andReturn().getResponse();
    assertEquals(200, token.getStatus(), token.getContentAsString());
    return (JsonObject) JsonValue.of(token.getContentAsString());
  }

  private MockHttpServletResponse logout(MockHttpSession session, String idToken) throws Exception {
    return mvc.perform(query("/connect/logout", "id_token_hint", idToken).session(session))
        .andReturn()
        .getResponse();
  }

  private void assertLogoutEndsSession(MockHttpSession session, String idToken) throws Exception {
    MockHttpServletResponse response = logout(session, idToken);
    assertEquals(302, response.getStatus(), response.getErrorMessage());
    assertTrue(session.isInvalid(), "the DHIS2 HTTP session must be invalidated");
    assertSignedOut(session);
  }

  /**
   * A GET with its parameters in the real query string: Spring Authorization Server reads GET
   * parameters from the query string, not from the servlet parameter map.
   */
  private static MockHttpServletRequestBuilder query(String path, String... namesAndValues) {
    UriComponentsBuilder uri = UriComponentsBuilder.fromPath(path);
    for (int i = 0; i < namesAndValues.length; i += 2) {
      uri.queryParam(namesAndValues[i], namesAndValues[i + 1]);
    }
    return get(uri.encode().build().toUri());
  }

  /** Without a signed-in session this chain answers {@code /api/me} with a redirect to login. */
  private void assertSignedOut(MockHttpSession session) throws Exception {
    MockHttpServletResponse me =
        mvc.perform(get("/api/me").session(session).accept(MediaType.APPLICATION_JSON))
            .andReturn()
            .getResponse();
    assertEquals(302, me.getStatus());
    assertEquals("/dhis-web-login/", me.getHeader(HttpHeaders.LOCATION));
  }

  private int meStatus(MockHttpSession session) throws Exception {
    return mvc.perform(get("/api/me").session(session).accept(MediaType.APPLICATION_JSON))
        .andReturn()
        .getResponse()
        .getStatus();
  }

  private void expireIdToken(String idTokenValue) {
    OAuth2Authorization authorization =
        authorizationService.findByToken(
            idTokenValue, new OAuth2TokenType(OidcParameterNames.ID_TOKEN));
    assertNotNull(authorization);
    OAuth2Authorization.Token<OidcIdToken> stored = authorization.getToken(OidcIdToken.class);
    assertNotNull(stored);
    Instant now = Instant.now();
    OidcIdToken expired =
        new OidcIdToken(
            idTokenValue,
            now.minus(2, ChronoUnit.HOURS),
            now.minus(1, ChronoUnit.HOURS),
            stored.getToken().getClaims());
    authorizationService.save(
        OAuth2Authorization.from(authorization)
            .token(expired, metadata -> metadata.putAll(stored.getMetadata()))
            .build());
  }

  /**
   * An OpenID provider on the loopback interface with only the endpoints DHIS2 calls during the
   * login callback: the token endpoint and the JWKS. The ID token's {@code sub} differs from the
   * DHIS2 username on purpose; the user is matched through the {@code email} claim.
   */
  private static final class MockIdentityProvider implements AutoCloseable {
    static final String SUBJECT = "idp-subject-0001";
    static final String EMAIL = "feduser@idp.example.org";
    private static final String CLIENT_ID = "dhis2-at-mock-idp";

    private final RSAKey signingKey;
    private final HttpServer server;
    private final String issuer;
    private volatile String nonce;

    MockIdentityProvider() throws Exception {
      signingKey = new RSAKeyGenerator(2048).keyID("mock-idp-key").generate();
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      // This constructor puts an IPv6 loopback address in brackets
      InetSocketAddress address = server.getAddress();
      issuer =
          new URI(
                  "http",
                  null,
                  address.getAddress().getHostAddress(),
                  address.getPort(),
                  null,
                  null,
                  null)
              .toString();
      server.createContext(
          "/jwks", exchange -> respond(exchange, new JWKSet(signingKey.toPublicJWK()).toString()));
      server.createContext("/token", exchange -> respond(exchange, tokenResponse()));
      server.start();
    }

    String issuer() {
      return issuer;
    }

    void expectNonce(String nonce) {
      this.nonce = nonce;
    }

    DhisOidcClientRegistration registration(String registrationId) {
      ClientRegistration clientRegistration =
          ClientRegistration.withRegistrationId(registrationId)
              .clientId(CLIENT_ID)
              .clientSecret("mock-idp-secret")
              .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
              .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
              .redirectUri("{baseUrl}/oauth2/code/{registrationId}")
              .scope("openid", "email")
              .authorizationUri(issuer() + "/authorize")
              .tokenUri(issuer() + "/token")
              .jwkSetUri(issuer() + "/jwks")
              .issuerUri(issuer())
              .userNameAttributeName(IdTokenClaimNames.SUB)
              .build();
      return DhisOidcClientRegistration.builder()
          .clientRegistration(clientRegistration)
          .mappingClaimKey("email")
          .build();
    }

    private String tokenResponse() {
      try {
        Instant now = Instant.now();
        JWTClaimsSet claims =
            new JWTClaimsSet.Builder()
                .issuer(issuer())
                .subject(SUBJECT)
                .audience(CLIENT_ID)
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plus(5, ChronoUnit.MINUTES)))
                .claim("nonce", nonce)
                .claim("email", EMAIL)
                .build();
        SignedJWT idToken =
            new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
                claims);
        idToken.sign(new RSASSASigner(signingKey));
        return "{\"access_token\":\"idp-access-token\",\"token_type\":\"Bearer\","
            + "\"expires_in\":300,\"scope\":\"openid email\",\"id_token\":\""
            + idToken.serialize()
            + "\"}";
      } catch (JOSEException ex) {
        throw new IllegalStateException(ex);
      }
    }

    private static void respond(HttpExchange exchange, String json) throws IOException {
      byte[] body = json.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().add(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
      exchange.sendResponseHeaders(200, body.length);
      try (OutputStream out = exchange.getResponseBody()) {
        out.write(body);
      }
    }

    @Override
    public void close() {
      server.stop(0);
    }
  }

  private static String codeChallenge(String codeVerifier) throws NoSuchAlgorithmException {
    byte[] hash =
        MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
    return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
  }
}
