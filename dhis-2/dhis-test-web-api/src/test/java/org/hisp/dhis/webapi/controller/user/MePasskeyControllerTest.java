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
import static org.hisp.dhis.security.twofa.TwoFactorAuthService.TWO_FACTOR_AUTH_REQUIRED_RESTRICTION_NAME;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.core.authority.FactorGrantedAuthority.PASSWORD_AUTHORITY;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.jsontree.JsonMixed;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.security.twofa.TwoFactorType;
import org.hisp.dhis.setting.SystemSettingsService;
import org.hisp.dhis.test.passkey.PasskeyEmulator;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.hisp.dhis.user.UserRole;
import org.jboss.aerogear.security.otp.Totp;
import org.jboss.aerogear.security.otp.api.Base32;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests {@link MePasskeyController} and {@link MeReauthenticationController} together with the
 * service, the store and an emulated browser. The filter chain is covered by {@link
 * PasskeyAuthenticationMethodsTest}.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Transactional
@ActiveProfiles("impersonate-user-test")
@ContextConfiguration(classes = PasskeyTestConfig.class)
class MePasskeyControllerTest extends H2ControllerIntegrationTestBase {

  @Autowired private SystemSettingsService settingsService;

  private final PasskeyEmulator browser = new PasskeyEmulator(PasskeyTestConfig.ORIGIN);

  private User alice;

  @BeforeEach
  void setUpUser() {
    alice = createUserWithAuth("alice");
    userService.encodeAndSetPassword(alice, "District123!");
    userService.updateUser(alice);
    signIn(alice, PASSWORD_AUTHORITY, Duration.ZERO);
  }

  @Test
  void testRegisterListRenameDelete() {
    JsonObject created = register(browser, "Laptop");
    String uid = created.getString("id").string();

    JsonList<JsonObject> passkeys = GET("/me/passkeys").content().asList(JsonObject.class);
    assertEquals(1, passkeys.size());
    JsonObject passkey = passkeys.get(0);
    assertAll(
        () -> assertEquals(uid, passkey.getString("id").string()),
        () -> assertEquals("Laptop", passkey.getString("label").string()),
        () -> assertNotNull(passkey.getString("created").string()),
        () -> assertTrue(passkey.get("lastUsed").isUndefined()),
        () -> assertTrue(passkey.getBoolean("backupEligible").booleanValue()),
        () -> assertTrue(passkey.getBoolean("backupState").booleanValue()),
        () ->
            assertEquals(
                List.of("hybrid", "internal"), passkey.getArray("transports").stringValues()),
        () ->
            assertEquals(
                PasskeyEmulator.AAGUID_VALUE.toString(), passkey.getString("aaguid").string()),
        () -> assertTrue(passkey.getBoolean("usableOnThisServer").booleanValue()),
        () -> assertFalse(passkey.getBoolean("suspectedClone").booleanValue()),
        () -> assertEquals(9, passkey.names().size(), "must not show key material"));

    assertStatus(HttpStatus.OK, PUT("/me/passkeys/" + uid + "/label", "{'label':'Work'}"));
    assertEquals(List.of("Work"), labels());

    assertStatus(HttpStatus.OK, DELETE("/me/passkeys/" + uid));
    assertEquals(List.of(), labels());
  }

  @Test
  void testRegister_FailedVerification() {
    String options = POST("/me/passkeys/options").content().toString();
    browser.setOrigin("https://evil.example.net");

    assertEquals(
        ErrorCode.E3055,
        POST("/me/passkeys", registration(browser.create(options), "Laptop"))
            .error(HttpStatus.CONFLICT)
            .getErrorCode());
    assertEquals(List.of(), labels());
  }

  @Test
  void testRegister_InvalidBody() {
    assertEquals(
        ErrorCode.E4000,
        POST("/me/passkeys", "{'credential':{}}").error(HttpStatus.BAD_REQUEST).getErrorCode());
    assertEquals(
        ErrorCode.E3055,
        POST("/me/passkeys", "{'label':'Laptop'}").error(HttpStatus.CONFLICT).getErrorCode());
  }

  @Test
  void testRegister_DuplicateLabel() {
    register(browser, "Laptop");
    String options = POST("/me/passkeys/options").content().toString();
    String credential = new PasskeyEmulator(PasskeyTestConfig.ORIGIN).create(options);

    assertEquals(
        ErrorCode.E3056,
        POST("/me/passkeys", registration(credential, "Laptop"))
            .error(HttpStatus.CONFLICT)
            .getErrorCode());
  }

  @Test
  void testUnknownPasskey() {
    String uid = CodeGenerator.generateUid();

    assertStatus(HttpStatus.NOT_FOUND, DELETE("/me/passkeys/" + uid));
    assertStatus(HttpStatus.NOT_FOUND, PUT("/me/passkeys/" + uid + "/label", "{'label':'Work'}"));
  }

  @Test
  void testExternalUser() {
    alice.setExternalAuth(true);
    userService.updateUser(alice);

    assertEquals(
        ErrorCode.E3058, POST("/me/passkeys/options").error(HttpStatus.CONFLICT).getErrorCode());
    assertEquals(List.of(), labels());
  }

  @Test
  @DisplayName("Every change is refused after a while, and allowed again with a passkey")
  void testStepUpWithPasskey() {
    String uid = register(browser, "Laptop").getString("id").string();
    signIn(alice, PASSWORD_AUTHORITY, Duration.ofMinutes(6));

    assertStepUpRequired(POST("/me/passkeys/options"));
    assertStepUpRequired(POST("/me/passkeys", registration("{}", "Phone")));
    assertStepUpRequired(PUT("/me/passkeys/" + uid + "/label", "{'label':'Work'}"));
    assertStepUpRequired(DELETE("/me/passkeys/" + uid));
    assertEquals(List.of("Laptop"), labels());

    confirmWithPasskey();

    assertStatus(HttpStatus.OK, DELETE("/me/passkeys/" + uid));
  }

  @Test
  void testStepUpWithPasskey_FailedVerification() {
    register(browser, "Laptop");
    signIn(alice, PASSWORD_AUTHORITY, Duration.ofMinutes(6));
    String options = POST("/me/reauthenticate/passkey/options").content().toString();

    assertEquals(
        ErrorCode.E3060,
        POST("/me/reauthenticate/passkey", browser.setUserVerified(false).get(options))
            .error(HttpStatus.FORBIDDEN)
            .getErrorCode());
    assertStepUpRequired(POST("/me/passkeys/options"));
  }

  @Test
  void testStepUpWithPassword() {
    signIn(alice, PASSWORD_AUTHORITY, Duration.ofMinutes(6));
    assertStepUpRequired(POST("/me/passkeys/options"));

    assertEquals(
        ErrorCode.E3060,
        POST("/me/reauthenticate/password", "{'password':'wrong'}")
            .error(HttpStatus.FORBIDDEN)
            .getErrorCode());
    assertStepUpRequired(POST("/me/passkeys/options"));

    assertStatus(HttpStatus.OK, POST("/me/reauthenticate/password", "{'password':'District123!'}"));
    assertStatus(HttpStatus.OK, POST("/me/passkeys/options"));
  }

  @Test
  void testStepUpWithPasswordAndTotp() {
    alice.setSecret(Base32.random());
    alice.setTwoFactorType(TwoFactorType.TOTP_ENABLED);
    userService.updateUser(alice);
    signIn(alice, PASSWORD_AUTHORITY, Duration.ofMinutes(6));

    assertEquals(
        ErrorCode.E3023,
        POST("/me/reauthenticate/password", "{'password':'District123!'}")
            .error(HttpStatus.FORBIDDEN)
            .getErrorCode());
    assertStepUpRequired(POST("/me/passkeys/options"));

    assertStatus(
        HttpStatus.OK,
        POST(
            "/me/reauthenticate/password",
            "{'password':'District123!','twoFactorCode':'%s'}"
                .formatted(new Totp(alice.getSecret()).now())));
    assertStatus(HttpStatus.OK, POST("/me/passkeys/options"));
  }

  @Test
  void testStepUpWithPasswordAndEmailCode() {
    alice.setEmail("alice@example.org");
    alice.setVerifiedEmail("alice@example.org");
    alice.setTwoFactorType(TwoFactorType.EMAIL_ENABLED);
    userService.updateUser(alice);
    signIn(alice, PASSWORD_AUTHORITY, Duration.ofMinutes(6));

    assertEquals(
        ErrorCode.E3051,
        POST("/me/reauthenticate/password", "{'password':'District123!'}")
            .error(HttpStatus.CONFLICT)
            .getErrorCode());
    assertStepUpRequired(POST("/me/passkeys/options"));

    String code = StringUtils.substringBefore(alice.getSecret(), "|");
    assertStatus(
        HttpStatus.OK,
        POST(
            "/me/reauthenticate/password",
            "{'password':'District123!','twoFactorCode':'%s'}".formatted(code)));
    assertStatus(HttpStatus.OK, POST("/me/passkeys/options"));
  }

  @Test
  @DisplayName("Guessing passwords here locks the account like on the login page")
  void testStepUpWithPassword_Lockout() {
    settingsService.put("keyLockMultipleFailedLogins", true);
    settingsService.clearCurrentSettings();
    try {
      signIn(alice, PASSWORD_AUTHORITY, Duration.ofMinutes(6));
      for (int i = 0; i < 5; i++) {
        assertStatus(
            HttpStatus.FORBIDDEN, POST("/me/reauthenticate/password", "{'password':'wrong'}"));
      }

      assertEquals(
          ErrorCode.E3060,
          POST("/me/reauthenticate/password", "{'password':'District123!'}")
              .error(HttpStatus.FORBIDDEN)
              .getErrorCode());
    } finally {
      settingsService.put("keyLockMultipleFailedLogins", false);
      settingsService.clearCurrentSettings();
      userService.registerSuccessfulLogin("alice");
    }
  }

  @Test
  void testImpersonatorCanNotChangePasskeys() {
    signIn(getAdminUser(), PASSWORD_AUTHORITY, Duration.ZERO);
    assertStatus(HttpStatus.OK, POST("/me/passkeys/options"));

    assertStatus(HttpStatus.OK, POST("/auth/impersonate?username=alice"));

    assertEquals("alice", GET("/me").content().getString("username").string());
    for (HttpResponse response :
        List.of(
            POST("/me/passkeys/options"),
            POST("/me/passkeys", registration("{}", "Laptop")),
            POST("/me/reauthenticate/password", "{'password':'District123!'}"),
            POST("/me/reauthenticate/passkey/options"))) {
      assertEquals(ErrorCode.E1006, response.error(HttpStatus.FORBIDDEN).getErrorCode());
    }
  }

  @Test
  @DisplayName("Restricted user without TOTP: only the passkey counts, and the last one stays")
  void testUserWhoNeedsPasskey() {
    String uid = register(browser, "Laptop").getString("id").string();
    requireTwoFactors(alice);

    assertStepUpRequired(POST("/me/passkeys/options"));
    assertEquals(
        ErrorCode.E3061,
        POST("/me/reauthenticate/password", "{'password':'District123!'}")
            .error(HttpStatus.FORBIDDEN)
            .getErrorCode());

    confirmWithPasskey();

    assertEquals(
        ErrorCode.E3059, DELETE("/me/passkeys/" + uid).error(HttpStatus.CONFLICT).getErrorCode());
    register(new PasskeyEmulator(PasskeyTestConfig.ORIGIN), "Phone");
    assertStatus(HttpStatus.OK, DELETE("/me/passkeys/" + uid));
    assertEquals(List.of("Phone"), labels());
  }

  @Test
  void testRestrictedUserWithTotpCanDeleteLastPasskey() {
    String uid = register(browser, "Laptop").getString("id").string();
    requireTwoFactors(alice);
    alice.setTwoFactorType(TwoFactorType.TOTP_ENABLED);
    userService.updateUser(alice);

    assertStatus(HttpStatus.OK, DELETE("/me/passkeys/" + uid));
  }

  private void confirmWithPasskey() {
    String options = POST("/me/reauthenticate/passkey/options").content().toString();
    assertStatus(HttpStatus.OK, POST("/me/reauthenticate/passkey", browser.get(options)));
  }

  private static void assertStepUpRequired(HttpResponse response) {
    assertEquals(ErrorCode.E3054, response.error(HttpStatus.FORBIDDEN).getErrorCode());
  }

  private List<String> labels() {
    return GET("/me/passkeys")
        .content()
        .asList(JsonObject.class)
        .toList(passkey -> passkey.getString("label").string());
  }

  private JsonObject register(PasskeyEmulator emulator, String label) {
    String options = POST("/me/passkeys/options").content().toString();
    JsonMixed created =
        POST("/me/passkeys", registration(emulator.create(options), label))
            .content(HttpStatus.CREATED);
    return created;
  }

  private static String registration(String credential, String label) {
    return "{\"label\":\"%s\",\"credential\":%s}".formatted(label, credential);
  }

  private void requireTwoFactors(User user) {
    UserRole role = user.getUserRoles().iterator().next();
    role.setRestrictions(Set.of(TWO_FACTOR_AUTH_REQUIRED_RESTRICTION_NAME));
    manager.flush();
  }

  /** Same as signing in on the login page the given time ago. */
  private void signIn(User user, String factor, Duration ago) {
    UserDetails principal = userService.createUserDetails(user);
    injectSecurityContext(principal);
    List<GrantedAuthority> authorities = new ArrayList<>(principal.getAuthorities());
    authorities.add(
        FactorGrantedAuthority.withAuthority(factor).issuedAt(Instant.now().minus(ago)).build());
    SecurityContextHolder.setContext(
        new SecurityContextImpl(
            UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities)));
    session = new MockHttpSession();
    session.setAttribute(
        HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY,
        SecurityContextHolder.getContext());
  }
}
