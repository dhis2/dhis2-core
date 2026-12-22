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

import static org.hisp.dhis.http.HttpAssertions.assertStatus;
import static org.hisp.dhis.http.HttpClientAdapter.ApiTokenHeader;
import static org.hisp.dhis.http.HttpClientAdapter.Header;
import static org.hisp.dhis.security.apikey.ApiKeyTokenGenerator.generatePersonalAccessToken;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpClientAdapter;
import org.hisp.dhis.http.HttpClientAdapter.Header;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.security.apikey.ApiKeyTokenGenerator.TokenWrapper;
import org.hisp.dhis.security.apikey.ApiTokenService;
import org.hisp.dhis.test.passkey.PasskeyEmulator;
import org.hisp.dhis.test.webapi.AuthenticationApiTestBase;
import org.hisp.dhis.user.User;
import org.hisp.dhis.webapi.security.config.DhisWebApiWebSecurityConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * Signs in through the real filter chain, because it decides what the passkey endpoints get to see
 * of each authentication method.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@ContextConfiguration(classes = PasskeyTestConfig.class)
class PasskeyAuthenticationMethodsTest extends AuthenticationApiTestBase {

  private static final Header BASIC =
      Header(
          "Authorization",
          "Basic "
              + Base64.getEncoder()
                  .encodeToString("alice:District123!".getBytes(StandardCharsets.UTF_8)));

  @Autowired private ApiTokenService apiTokenService;

  private User alice;

  @BeforeAll
  static void setUpClass() {
    DhisWebApiWebSecurityConfig.setApiContextPath("/api");
  }

  @BeforeEach
  void setUpUser() {
    alice = createUserWithAuth("alice");
    userService.encodeAndSetPassword(alice, "District123!");
    userService.updateUser(alice);
    manager.flush();
    signOut();
  }

  @AfterEach
  void tearDown() {
    userService.invalidateAllSessions();
    clearSecurityContext();
  }

  @Test
  void testNotSignedIn() {
    Header ajax = Header("X-Requested-With", "XMLHttpRequest");
    assertStatus(HttpStatus.UNAUTHORIZED, GET("/me/passkeys", ajax));
    assertStatus(HttpStatus.UNAUTHORIZED, POST("/me/passkeys/options", ajax));
    assertStatus(HttpStatus.UNAUTHORIZED, POST("/me/reauthenticate/passkey/options", ajax));
  }

  @Test
  @DisplayName("Can register and confirm a passkey in the session of the login page")
  void testLoginPage() throws Exception {
    signInOnLoginPage();
    PasskeyEmulator browser = new PasskeyEmulator(PasskeyTestConfig.ORIGIN);

    String credential = browser.create(POST("/me/passkeys/options").content().toString());
    assertStatus(
        HttpStatus.CREATED,
        POST("/me/passkeys", "{\"label\":\"Laptop\",\"credential\":" + credential + "}"));
    String assertion = browser.get(POST("/me/reauthenticate/passkey/options").content().toString());
    assertStatus(HttpStatus.OK, POST("/me/reauthenticate/passkey", assertion));
    assertStatus(HttpStatus.OK, POST("/me/reauthenticate/password", "{'password':'District123!'}"));

    assertEquals("alice", GET("/me").content().getString("username").string());
    assertStatus(HttpStatus.OK, POST("/me/passkeys/options"));
  }

  @Test
  @DisplayName("Confirming the identity lasts for the following requests of the session")
  void testStepUpIsKeptInSession() throws Exception {
    signInOnLoginPage();
    makeSignInOlder(Duration.ofMinutes(6));
    assertEquals(
        ErrorCode.E3054, POST("/me/passkeys/options").error(HttpStatus.FORBIDDEN).getErrorCode());

    assertStatus(HttpStatus.OK, POST("/me/reauthenticate/password", "{'password':'District123!'}"));
    clearSecurityContext();

    assertStatus(HttpStatus.OK, POST("/me/passkeys/options"));
  }

  @Test
  @DisplayName("Basic authentication can only read, also in the session it creates")
  void testBasicAuthentication() throws Exception {
    assertStatus(HttpStatus.OK, GET("/me/passkeys", BASIC));
    assertChangesForbidden(BASIC);

    MvcResult result =
        mvc.perform(
                MockMvcRequestBuilders.get("/api/me")
                    .header(BASIC.name(), BASIC.value())
                    .session(new MockHttpSession()))
            .andReturn();
    session = (MockHttpSession) result.getRequest().getSession();
    clearSecurityContext();
    assertEquals("alice", GET("/me").content().getString("username").string());
    assertChangesForbidden();
  }

  @Test
  void testApiToken() {
    injectSecurityContextUser(alice);
    TokenWrapper token =
        generatePersonalAccessToken(null, System.currentTimeMillis() + 60_000, null);
    apiTokenService.save(token.getApiToken());
    manager.flush();
    signOut();
    Header header = ApiTokenHeader(new String(token.getPlaintextToken()));

    assertStatus(HttpStatus.OK, GET("/me/passkeys", header));
    assertChangesForbidden(header);
  }

  private void assertChangesForbidden(Header... headers) {
    String json = "{'password':'District123!','label':'Laptop','credential':{}}";
    for (String url :
        List.of(
            "/me/passkeys/options",
            "/me/passkeys",
            "/me/reauthenticate/password",
            "/me/reauthenticate/passkey/options",
            "/me/reauthenticate/passkey")) {
      HttpResponse response =
          headers.length == 0
              ? POST(url, json)
              : POST(url, headers[0], HttpClientAdapter.Body(json));
      assertEquals(ErrorCode.E1006, response.error(HttpStatus.FORBIDDEN).getErrorCode(), url);
    }
  }

  private void signInOnLoginPage() throws Exception {
    MvcResult result =
        mvc.perform(
                MockMvcRequestBuilders.post("/api/auth/login")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"alice\",\"password\":\"District123!\"}")
                    .session(session))
            .andReturn();
    assertTrue(result.getResponse().getContentAsString().contains("SUCCESS"));
    session = (MockHttpSession) result.getRequest().getSession();
    clearSecurityContext();
  }

  private void makeSignInOlder(Duration age) {
    SecurityContext context =
        (SecurityContext)
            session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
    context.setAuthentication(
        context.getAuthentication().toBuilder()
            .authorities(
                authorities -> {
                  authorities.removeIf(FactorGrantedAuthority.class::isInstance);
                  authorities.add(
                      FactorGrantedAuthority.withAuthority(
                              FactorGrantedAuthority.PASSWORD_AUTHORITY)
                          .issuedAt(Instant.now().minus(age))
                          .build());
                })
            .build());
  }

  private void signOut() {
    clearSecurityContext();
    session = new MockHttpSession();
  }
}
