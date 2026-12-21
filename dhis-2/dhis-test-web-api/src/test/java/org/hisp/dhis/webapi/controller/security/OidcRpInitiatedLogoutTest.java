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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.jsontree.JsonValue;
import org.hisp.dhis.security.oidc.DhisOidcClientRegistration;
import org.hisp.dhis.security.oidc.DhisOidcProviderRepository;
import org.hisp.dhis.security.oidc.DhisOidcUser;
import org.hisp.dhis.test.webapi.ControllerWithJwtTokenAuthTestBase;
import org.hisp.dhis.user.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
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
  private static final Pattern HIDDEN_STATE =
      Pattern.compile("name=\"state\"\\s+value=\"([^\"]+)\"");

  @Autowired private OAuth2AuthorizationService authorizationService;
  @Autowired private SessionRegistry sessionRegistry;
  @Autowired private RegisteredClientRepository registeredClientRepository;
  @Autowired private DhisOidcProviderRepository dhisOidcProviderRepository;

  /** A browser session signed in to DHIS2 and the ID token the relying party received. */
  private record SignedIn(MockHttpSession session, String clientId, String idToken) {}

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

  @Test
  void logoutEndsFederatedOidcLoginSession() throws Exception {
    injectAdminIntoSecurityContext();
    User user = createUserWithAuth("feduser");
    user.setOpenId(MockIdentityProvider.EMAIL);
    user.setExternalAuth(true);
    userService.updateUser(user);
    String adminSessionClientId = registerClient(passwordLogin());

    try (MockIdentityProvider idp = new MockIdentityProvider()) {
      MockHttpSession session = federatedLogin(idp);
      Authentication sessionAuthentication = sessionAuthentication(session);
      // The session holds what the OIDC login really produces: a DhisOidcUser whose own name is
      // the IdP sub, inside a token whose name is the DHIS2 username.
      assertInstanceOf(OAuth2AuthenticationToken.class, sessionAuthentication);
      DhisOidcUser oidcUser =
          assertInstanceOf(DhisOidcUser.class, sessionAuthentication.getPrincipal());
      assertEquals(MockIdentityProvider.SUBJECT, oidcUser.getName());
      assertEquals("feduser", sessionAuthentication.getName());
      assertNotNull(sessionRegistry.getSessionInformation(session.getId()));
      String idToken = issueIdToken(session, adminSessionClientId);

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

  /** Signs admin in with a password. Login replaces the session, so the new one is returned. */
  private MockHttpSession passwordLogin() throws Exception {
    MvcResult login =
        mvc.perform(
                post("/api/auth/login")
                    .session(new MockHttpSession())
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
  private MockHttpSession federatedLogin(MockIdentityProvider idp) throws Exception {
    String registrationId = "mockidp" + CodeGenerator.generateUid().toLowerCase();
    dhisOidcProviderRepository.addRegistration(idp.registration(registrationId));
    try {
      MvcResult start =
          mvc.perform(
                  get("/oauth2/authorization/" + registrationId)
                      .session(new MockHttpSession())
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
      dhisOidcProviderRepository.removeRegistration(registrationId);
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
    String clientId = "logout-rp-" + CodeGenerator.generateUid();
    MockHttpServletResponse created =
        mvc.perform(
                post("/api/oAuth2Clients")
                    .session(session)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        ("{'clientId':'%s','clientAuthenticationMethods':'none',"
                                + "'authorizationGrantTypes':'authorization_code,refresh_token',"
                                + "'scopes':'openid,profile','redirectUris':'%s',"
                                + "'postLogoutRedirectUris':'%s'}")
                            .formatted(clientId, REDIRECT_URI, POST_LOGOUT_REDIRECT_URI)
                            .replace('\'', '"')))
            .andReturn()
            .getResponse();
    assertEquals(201, created.getStatus(), created.getContentAsString());
    return clientId;
  }

  /**
   * Runs /oauth2/authorize (with consent) and /oauth2/token in the session; returns the ID token.
   */
  private String issueIdToken(MockHttpSession session, String clientId) throws Exception {
    String codeVerifier = codeVerifier();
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
                        "openid profile",
                        "state",
                        "rp-state",
                        "code_challenge",
                        codeChallenge(codeVerifier),
                        "code_challenge_method",
                        "S256")
                    .session(session)
                    .accept(MediaType.TEXT_HTML))
            .andReturn()
            .getResponse();
    String callback = authorize.getHeader(HttpHeaders.LOCATION);
    if (authorize.getStatus() == 200) {
      Matcher consentState = HIDDEN_STATE.matcher(authorize.getContentAsString());
      assertTrue(consentState.find(), authorize.getContentAsString());
      callback =
          mvc.perform(
                  post("/oauth2/authorize")
                      .session(session)
                      .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                      .param("client_id", clientId)
                      .param("state", consentState.group(1))
                      .param("scope", "profile"))
              .andReturn()
              .getResponse()
              .getHeader(HttpHeaders.LOCATION);
    }
    assertNotNull(
        callback, "authorize " + authorize.getStatus() + " " + authorize.getErrorMessage());
    UriComponents callbackUri = UriComponentsBuilder.fromUriString(callback).build();
    String code = callbackUri.getQueryParams().getFirst("code");
    assertNotNull(code, callback);

    MockHttpServletResponse token =
        mvc.perform(
                post("/oauth2/token")
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .param("grant_type", "authorization_code")
                    .param("client_id", clientId)
                    .param("code", code)
                    .param("redirect_uri", REDIRECT_URI)
                    .param("code_verifier", codeVerifier))
            .andReturn()
            .getResponse();
    assertEquals(200, token.getStatus(), token.getContentAsString());
    String idToken =
        ((JsonObject) JsonValue.of(token.getContentAsString())).getString("id_token").string();
    assertNotNull(idToken);
    return idToken;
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
    assertEquals("/login/", me.getHeader(HttpHeaders.LOCATION));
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
    private volatile String nonce;

    MockIdentityProvider() throws Exception {
      signingKey = new RSAKeyGenerator(2048).keyID("mock-idp-key").generate();
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.createContext(
          "/jwks", exchange -> respond(exchange, new JWKSet(signingKey.toPublicJWK()).toString()));
      server.createContext("/token", exchange -> respond(exchange, tokenResponse()));
      server.start();
    }

    String issuer() {
      return "http://"
          + InetAddress.getLoopbackAddress().getHostAddress()
          + ":"
          + server.getAddress().getPort();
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

  private static String codeVerifier() {
    byte[] randomBytes = new byte[32];
    new SecureRandom().nextBytes(randomBytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
  }

  private static String codeChallenge(String codeVerifier) throws NoSuchAlgorithmException {
    byte[] hash =
        MessageDigest.getInstance("SHA-256")
            .digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
    return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
  }
}
