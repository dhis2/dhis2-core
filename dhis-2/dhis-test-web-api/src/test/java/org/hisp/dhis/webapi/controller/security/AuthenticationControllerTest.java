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
package org.hisp.dhis.webapi.controller.security;

import static org.hamcrest.Matchers.containsString;
import static org.hisp.dhis.common.CodeGenerator.generateSecureRandomBytes;
import static org.hisp.dhis.common.CodeGenerator.generateUid;
import static org.hisp.dhis.external.conf.ConfigurationKey.SERVER_BASE_URL;
import static org.hisp.dhis.user.UserConstants.LOGIN_MAX_FAILED_ATTEMPTS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Calendar;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.security.twofa.TwoFactorAuthService;
import org.hisp.dhis.security.twofa.TwoFactorAuthService.Email2FACode;
import org.hisp.dhis.security.twofa.TwoFactorType;
import org.hisp.dhis.setting.SystemSettingsService;
import org.hisp.dhis.test.webapi.AuthenticationApiTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonLoginResponse;
import org.hisp.dhis.test.webapi.json.domain.JsonWebMessage;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.jboss.aerogear.security.otp.Totp;
import org.jboss.aerogear.security.otp.api.Base32;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ApplicationEventMulticaster;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.web.session.HttpSessionCreatedEvent;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Slf4j
class AuthenticationControllerTest extends AuthenticationApiTestBase {

  @Autowired private SystemSettingsService settingsService;
  @Autowired private SessionRegistry sessionRegistry;
  @Autowired private ConfigurableApplicationContext applicationContext;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private DhisConfigurationProvider configurationProvider;

  private String originalServerBaseUrl;

  @BeforeEach
  void rememberServerBaseUrl() {
    originalServerBaseUrl =
        configurationProvider.getProperties().getProperty(SERVER_BASE_URL.getKey());
  }

  @AfterEach
  void tearDown() {
    settingsService.put("keyLockMultipleFailedLogins", false);
    settingsService.put("credentialsExpires", 0);
    settingsService.put("keyAccountRecovery", false);
    settingsService.put("keyEmailHostName", "");
    settingsService.put("keyEmailUsername", "");
    settingsService.put("keyEmailPassword", "");
    settingsService.clearCurrentSettings();
    if (originalServerBaseUrl == null) {
      configurationProvider.getProperties().remove(SERVER_BASE_URL.getKey());
    } else {
      configurationProvider.getProperties().put(SERVER_BASE_URL.getKey(), originalServerBaseUrl);
    }
    userService.invalidateAllSessions();
    clearSecurityContext();
  }

  @Test
  void testSuccessfulLogin() {
    JsonLoginResponse response =
        POST("/auth/login", "{'username':'admin','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("SUCCESS", response.getLoginStatus());
    assertEquals("/", response.getRedirectUrl());
  }

  @Test
  void testLoginRecordsLastLoginWithoutChangingLastUpdated() {
    Map<String, Object> before = lastUpdatedAndLastLogin("admin");

    POST("/auth/login", "{'username':'admin','password':'district'}").content(HttpStatus.OK);

    // a login that went through the entity lifecycle would only reach the table on flush
    entityManager.flush();
    Map<String, Object> after = lastUpdatedAndLastLogin("admin");
    assertEquals(before.get("lastupdated"), after.get("lastupdated"));
    assertNotNull(after.get("lastlogin"));
    assertNotEquals(before.get("lastlogin"), after.get("lastlogin"));
  }

  /** H2 tests run without the second-level cache, so there is no query cache to keep up to date. */
  @Test
  void testSetLastLoginWithoutQueryCache() {
    userService.setLastLogin("admin");

    assertNotNull(lastUpdatedAndLastLogin("admin").get("lastlogin"));
  }

  private Map<String, Object> lastUpdatedAndLastLogin(String username) {
    return jdbcTemplate.queryForMap(
        "select lastupdated, lastlogin from userinfo where username = ?", username);
  }

  @Test
  void testSuccessfulLoginClearsInvitation() {
    User invitedUser = createUserWithAuth("invited", "ALL");
    userService.encodeAndSetPassword(invitedUser, "district");
    invitedUser.setInvitation(true);
    invitedUser.setRestoreToken("restore-token");
    Calendar expiry = Calendar.getInstance();
    expiry.add(Calendar.DAY_OF_YEAR, 1);
    invitedUser.setRestoreExpiry(expiry.getTime());
    invitedUser.setIdToken("id-token");
    userService.updateUser(invitedUser);
    manager.flush();
    manager.clear();
    clearSecurityContext();

    JsonLoginResponse response =
        POST("/auth/login", "{'username':'invited','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("SUCCESS", response.getLoginStatus());
    manager.flush();
    manager.clear();
    User persistedUser = userService.getUserByUsername("invited");
    assertFalse(persistedUser.isInvitation());
    assertNull(persistedUser.getRestoreToken());
    assertNull(persistedUser.getRestoreExpiry());
    assertNull(persistedUser.getIdToken());
  }

  @Test
  void testLoginPublishesNoDuplicateSessionCreatedEvent() {
    // HttpSessionEventPublisher is registered as a servlet container listener in
    // DhisWebApiWebAppInitializer, which already publishes HttpSessionCreatedEvent when the
    // container creates the login session. In this MockMvc setup no container listener exists,
    // so any HttpSessionCreatedEvent observed during login can only come from a manual publish
    // in the login code path, which would make session lifecycle consumers count logins twice.
    List<ApplicationEvent> sessionCreatedEvents = new CopyOnWriteArrayList<>();
    ApplicationListener<ApplicationEvent> listener =
        event -> {
          if (event instanceof HttpSessionCreatedEvent) {
            sessionCreatedEvents.add(event);
          }
        };
    ApplicationEventMulticaster multicaster =
        applicationContext.getBean(
            AbstractApplicationContext.APPLICATION_EVENT_MULTICASTER_BEAN_NAME,
            ApplicationEventMulticaster.class);
    multicaster.addApplicationListener(listener);
    try {
      POST("/auth/login", "{'username':'admin','password':'district'}").content(HttpStatus.OK);

      assertEquals(
          0,
          sessionCreatedEvents.size(),
          "login must not manually publish HttpSessionCreatedEvent; the container listener"
              + " already publishes it, a manual publish means sessions get counted twice");
    } finally {
      multicaster.removeApplicationListener(listener);
    }
  }

  @Test
  void testLoginWithDeprecatedUsername() {
    User adminUser = userService.getUserByUsername("admin");
    adminUser.setUsername("Üsername");
    userService.updateUser(adminUser);
    JsonLoginResponse response =
        POST("/auth/login", "{'username':'Üsername','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("SUCCESS", response.getLoginStatus());
    assertEquals("/", response.getRedirectUrl());
    userService.invalidateAllSessions();
  }

  @Test
  void testLoginWrongPassword() {
    User userA = createUserWithAuth("userb", "ALL");
    injectSecurityContextUser(userA);

    clearSecurityContext();
    JsonWebMessage response =
        POST("/auth/login", "{'username':'userb','password':'district9'}")
            .content(HttpStatus.UNAUTHORIZED)
            .as(JsonWebMessage.class);

    assertEquals("Bad credentials", response.getMessage());
    assertEquals("Unauthorized", response.getHttpStatus());
    assertEquals(401, response.getHttpStatusCode());
    assertEquals("ERROR", response.getStatus());
  }

  /**
   * Username templates with whitespace at the edges, written as JSON string content: trailing,
   * leading, both, tab and non-breaking space.
   */
  static Stream<String> edgeWhitespaceJsonTemplates() {
    return Stream.of("%s ", " %s", " %s ", "\\t%s\\t", "\\u00a0%s\\u00a0");
  }

  /** The same templates as {@link #edgeWhitespaceJsonTemplates()}, as raw characters. */
  static Stream<String> edgeWhitespaceTemplates() {
    return Stream.of("%s ", " %s", " %s ", "\t%s\t", "\u00a0%s\u00a0");
  }

  @ParameterizedTest
  @MethodSource("edgeWhitespaceJsonTemplates")
  void testLoginIgnoresEdgeWhitespaceInUsername(String template) {
    JsonLoginResponse response =
        POST("/auth/login", loginBody(template.formatted("admin"), "district"))
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("SUCCESS", response.getLoginStatus());
  }

  @Test
  void testLoginKeepsInnerWhitespaceInUsername() {
    createUserWithAuth("inner space", "ALL");

    JsonLoginResponse response =
        POST("/auth/login", loginBody(" inner space ", "district"))
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("SUCCESS", response.getLoginStatus());
    assertEquals(
        HttpStatus.UNAUTHORIZED, POST("/auth/login", loginBody("innerspace", "district")).status());
  }

  @ParameterizedTest
  @ValueSource(strings = {"district ", " district", "\\tdistrict", "\\u00a0district"})
  void testLoginDoesNotTrimPassword(String password) {
    assertEquals(
        HttpStatus.UNAUTHORIZED, POST("/auth/login", loginBody("admin", password)).status());
  }

  @Test
  void testFailedLoginsWithEdgeWhitespaceCountForTheSameUser() {
    settingsService.put("keyLockMultipleFailedLogins", true);
    settingsService.clearCurrentSettings();
    createUserWithAuth("lockme", "ALL");

    edgeWhitespaceJsonTemplates()
        .limit(LOGIN_MAX_FAILED_ATTEMPTS)
        .forEach(
            template ->
                assertEquals(
                    HttpStatus.UNAUTHORIZED,
                    POST("/auth/login", loginBody(template.formatted("lockme"), "wrong"))
                        .status()));

    JsonLoginResponse response =
        POST("/auth/login", loginBody("lockme", "district"))
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("ACCOUNT_LOCKED", response.getLoginStatus());
  }

  @ParameterizedTest
  @MethodSource("edgeWhitespaceTemplates")
  void testBasicAuthIgnoresEdgeWhitespaceInUsername(String template) throws Exception {
    clearSecurityContext();

    mvc.perform(
            get("/api/me")
                .header("Authorization", basicAuth(template.formatted("admin"), "district")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("admin"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"district ", " district", "\tdistrict", "\u00a0district"})
  void testBasicAuthDoesNotTrimPassword(String password) throws Exception {
    clearSecurityContext();

    mvc.perform(get("/api/me").header("Authorization", basicAuth("admin", password)))
        .andExpect(status().isUnauthorized());
  }

  /**
   * Usernames stored with whitespace at the edges, as raw characters: trailing, leading and
   * non-breaking space. Rows from before the username syntax check (2.38) and paths that skip the
   * check can hold such usernames.
   */
  static Stream<String> storedEdgeWhitespaceUsernames() {
    return Stream.of("legacy ", " legacy", "\u00a0legacy");
  }

  @ParameterizedTest
  @MethodSource("storedEdgeWhitespaceUsernames")
  void testLoginWithExactUsernameStoredWithEdgeWhitespace(String storedUsername) {
    createUserWithAuth(storedUsername, "ALL");

    assertEquals("SUCCESS", loginStatus(storedUsername, "district"));
  }

  @ParameterizedTest
  @MethodSource("storedEdgeWhitespaceUsernames")
  void testBasicAuthWithExactUsernameStoredWithEdgeWhitespace(String storedUsername)
      throws Exception {
    createUserWithAuth(storedUsername, "ALL");
    clearSecurityContext();

    mvc.perform(get("/api/me").header("Authorization", basicAuth(storedUsername, "district")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value(storedUsername));
  }

  @Test
  void testLoginPrefersExactUsernameOverStrippedUsername() {
    createUserWithAuth("twin", "ALL");
    createUserStoredAs(" twin", "Twin_pass_1!");

    assertEquals("SUCCESS", loginStatus(" twin", "Twin_pass_1!"));
    assertEquals(
        HttpStatus.UNAUTHORIZED, POST("/auth/login", loginBody(" twin", "district")).status());
    assertEquals("SUCCESS", loginStatus("twin ", "district"));
  }

  @Test
  void testBasicAuthPrefersExactUsernameOverStrippedUsername() throws Exception {
    createUserWithAuth("twin", "ALL");
    createUserStoredAs(" twin", "Twin_pass_1!");
    clearSecurityContext();

    mvc.perform(get("/api/me").header("Authorization", basicAuth(" twin", "Twin_pass_1!")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value(" twin"));
    mvc.perform(get("/api/me").header("Authorization", basicAuth("twin ", "district")))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.username").value("twin"));
  }

  @Test
  void testFailedLoginsWithExactUsernameCountForThatUserOnly() {
    settingsService.put("keyLockMultipleFailedLogins", true);
    settingsService.clearCurrentSettings();
    createUserWithAuth("twinlock", "ALL");
    createUserStoredAs(" twinlock", "district");

    for (int i = 0; i < LOGIN_MAX_FAILED_ATTEMPTS; i++) {
      assertEquals(
          HttpStatus.UNAUTHORIZED, POST("/auth/login", loginBody(" twinlock", "wrong")).status());
    }

    assertEquals("ACCOUNT_LOCKED", loginStatus(" twinlock", "district"));
    assertEquals("SUCCESS", loginStatus("twinlock", "district"));
  }

  /**
   * Creates a user, then stores {@code storedUsername} as its username without the username syntax
   * check. The user role is named after a generated username, as role names are trimmed.
   */
  private User createUserStoredAs(String storedUsername, String password) {
    User user = createUserWithAuth("user" + generateUid().toLowerCase(), "ALL");
    user.setUsername(storedUsername);
    userService.encodeAndSetPassword(user, password);
    userService.updateUser(user);
    return user;
  }

  private String loginStatus(String username, String password) {
    return POST("/auth/login", loginBody(username, password))
        .content(HttpStatus.OK)
        .as(JsonLoginResponse.class)
        .getLoginStatus();
  }

  /** Builds a login body; the arguments are JSON string content and may contain escapes. */
  private static String loginBody(String username, String password) {
    return "{\"username\":\"%s\",\"password\":\"%s\"}".formatted(username, password);
  }

  private static String basicAuth(String username, String password) {
    byte[] credentials = (username + ":" + password).getBytes(StandardCharsets.UTF_8);
    return "Basic " + Base64.getEncoder().encodeToString(credentials);
  }

  @Test
  void testLoginWithTOTP2FA() {
    User admin = userService.getUserByUsername("admin");
    String secret = Base32.encode(generateSecureRandomBytes(20));
    admin.setSecret(secret);
    admin.setTwoFactorType(TwoFactorType.TOTP_ENABLED);
    userService.updateUser(admin);

    JsonLoginResponse wrong2FaCodeResponse =
        POST("/auth/login", "{'username':'admin','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("INCORRECT_TWO_FACTOR_CODE_TOTP", wrong2FaCodeResponse.getLoginStatus());
    Assertions.assertNull(wrong2FaCodeResponse.getRedirectUrl());

    Totp totp = new Totp(secret);
    String code = totp.now();
    loginWith2FACode(code);
  }

  @Test
  void testLoginWithTOTP2FAWithDeprecatedSecretLength() {
    User admin = userService.getUserByUsername("admin");
    String secret = Base32.encode(generateSecureRandomBytes(10));
    admin.setSecret(secret);
    admin.setTwoFactorType(TwoFactorType.TOTP_ENABLED);
    userService.updateUser(admin);

    JsonLoginResponse wrong2FaCodeResponse =
        POST("/auth/login", "{'username':'admin','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("INCORRECT_TWO_FACTOR_CODE_TOTP", wrong2FaCodeResponse.getLoginStatus());
    Assertions.assertNull(wrong2FaCodeResponse.getRedirectUrl());

    Totp totp = new Totp(secret);
    String code = totp.now();
    loginWith2FACode(code);
  }

  @Test
  void testLoginWithTOTP2FAWithIncorrectSecretLength() {
    User admin = userService.getUserByUsername("admin");
    String secret = Base32.encode(generateSecureRandomBytes(15));
    admin.setSecret(secret);
    admin.setTwoFactorType(TwoFactorType.TOTP_ENABLED);
    userService.updateUser(admin);

    JsonLoginResponse wrong2FaCodeResponse =
        POST("/auth/login", "{'username':'admin','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("INCORRECT_TWO_FACTOR_CODE_TOTP", wrong2FaCodeResponse.getLoginStatus());
    Assertions.assertNull(wrong2FaCodeResponse.getRedirectUrl());

    Totp totp = new Totp(secret);
    String code = totp.now();

    JsonLoginResponse ok2FaCodeResponse =
        POST(
                "/auth/login",
                "{'username':'admin','password':'district','twoFactorCode':'%s'}".formatted(code))
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);
    assertEquals("INCORRECT_TWO_FACTOR_CODE_TOTP", ok2FaCodeResponse.getLoginStatus());
  }

  @Test
  void testLoginEmail2FA() {
    User admin = userService.getUserByUsername("admin");
    String emailAddress = "valid.x@email.com";
    admin.setEmail(emailAddress);
    admin.setVerifiedEmail(emailAddress);
    Email2FACode email2FACode = TwoFactorAuthService.generateEmail2FACode();
    String secret = email2FACode.encodedCode();
    admin.setSecret(secret);
    admin.setTwoFactorType(TwoFactorType.EMAIL_ENABLED);
    userService.updateUser(admin);

    loginWith2FACode(email2FACode.code());
  }

  @Test
  void testLoginWith2FAEnrolmentOngoing() throws Exception {
    User userA = createUserWithAuth("usera", "ALL");
    injectSecurityContextUser(userA);

    // This will initiate TOTP 2FA enrolment.
    mvc.perform(
            get("/api/2fa/qrCode")
                .header("Authorization", "Basic dXNlcmE6ZGlzdHJpY3Q=")
                .contentType("application/octet-stream")
                .accept("application/octet-stream"))
        .andExpect(status().isAccepted());

    JsonLoginResponse loginResponse =
        POST("/auth/login", "{'username':'usera','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    // This means that the user can still log in as normal while the 2FA enrolment is ongoing.
    assertEquals("SUCCESS", loginResponse.getLoginStatus());
    assertEquals("/", loginResponse.getRedirectUrl());
  }

  @Test
  void testLoginWithLockedUser() {
    settingsService.put("keyLockMultipleFailedLogins", true);
    settingsService.clearCurrentSettings();

    User admin = userService.getUserByUsername("admin");
    userService.updateUser(admin);
    userService.registerFailedLogin(admin.getUsername());
    userService.registerFailedLogin(admin.getUsername());
    userService.registerFailedLogin(admin.getUsername());
    userService.registerFailedLogin(admin.getUsername());
    userService.registerFailedLogin(admin.getUsername());

    JsonLoginResponse loginResponse =
        POST("/auth/login", "{'username':'admin','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("ACCOUNT_LOCKED", loginResponse.getLoginStatus());
    assertNull(loginResponse.getRedirectUrl());
  }

  @Test
  void testLoginWithDisabledUser() {
    User admin = userService.getUserByUsername("admin");
    admin.setDisabled(true);
    userService.updateUser(admin);

    JsonLoginResponse loginResponse =
        POST("/auth/login", "{'username':'admin','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("ACCOUNT_DISABLED", loginResponse.getLoginStatus());
    assertNull(loginResponse.getRedirectUrl());
  }

  static Stream<Arguments> credentialsExpiredCases() {
    String email = "admin@dhis2.org";
    return Stream.of(
        arguments("recovery disabled", false, true, true, email, true, "PASSWORD_EXPIRED"),
        arguments(
            "email recovery possible",
            true,
            true,
            true,
            email,
            true,
            "PASSWORD_EXPIRED_EMAIL_RECOVERY"),
        arguments("no email", true, true, true, null, false, "PASSWORD_EXPIRED"),
        arguments("SMTP not configured", true, false, true, email, true, "PASSWORD_EXPIRED"),
        arguments("server base URL unset", true, true, false, email, true, "PASSWORD_EXPIRED"),
        arguments("email unverified", true, true, true, email, false, "PASSWORD_EXPIRED"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("credentialsExpiredCases")
  void testLoginWithCredentialsExpiredUser(
      String description,
      boolean recoveryEnabled,
      boolean smtpConfigured,
      boolean serverBaseUrlSet,
      String email,
      boolean emailVerified,
      String expectedStatus) {
    settingsService.put("credentialsExpires", 1);
    settingsService.put("keyAccountRecovery", recoveryEnabled);
    settingsService.put("keyEmailHostName", smtpConfigured ? "mail.example.com" : "");
    settingsService.put("keyEmailUsername", smtpConfigured ? "noreply" : "");
    settingsService.put("keyEmailPassword", smtpConfigured ? "secret" : "");
    settingsService.clearCurrentSettings();
    configurationProvider
        .getProperties()
        .put(SERVER_BASE_URL.getKey(), serverBaseUrlSet ? "http://localhost:8080" : "");

    User admin = userService.getUserByUsername("admin");
    admin.setEmail(email);
    admin.setVerifiedEmail(emailVerified ? email : null);

    Calendar calendar = Calendar.getInstance();
    calendar.setTime(admin.getPasswordLastUpdated());
    calendar.add(Calendar.MONTH, -2);

    admin.setPasswordLastUpdated(calendar.getTime());
    userService.updateUser(admin);

    JsonLoginResponse loginResponse =
        POST("/auth/login", "{'username':'admin','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals(expectedStatus, loginResponse.getLoginStatus());
    assertNull(loginResponse.getRedirectUrl());
  }

  static Stream<Arguments> expiredPasswordRecoveryPathCases() {
    String shared = "shared@recovery.org";
    return Stream.of(
        arguments("plain username, shared email", "plainuser", shared, true, true),
        arguments("username equal to shared email", shared, shared, true, false),
        arguments(
            "email-shaped username, other email",
            "alice.work@recovery.org",
            "alice@recovery.org",
            false,
            false),
        arguments(
            "email-shaped username equal to unique email",
            "alice@recovery.org",
            "alice@recovery.org",
            false,
            true));
  }

  /**
   * Login may only answer {@code PASSWORD_EXPIRED_EMAIL_RECOVERY} when {@code forgotPassword},
   * which the login app calls with the typed username, finds this account again. The other half,
   * that the user then keeps one working self-service path, is covered in {@code
   * UserAccountControllerTest}.
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("expiredPasswordRecoveryPathCases")
  void testExpiredPasswordLoginStatusFollowsRecoveryLookup(
      String description,
      String username,
      String email,
      boolean emailSharedWithOtherUser,
      boolean expectEmailRecovery) {
    String password = "Str0ng_old_1!";
    settingsService.put("credentialsExpires", 1);
    settingsService.put("keyAccountRecovery", true);
    settingsService.put("keyEmailHostName", "mail.example.com");
    settingsService.put("keyEmailUsername", "noreply");
    settingsService.put("keyEmailPassword", "secret");
    settingsService.clearCurrentSettings();
    configurationProvider.getProperties().put(SERVER_BASE_URL.getKey(), "http://localhost:8080");

    User user = createUserWithAuth(username);
    userService.encodeAndSetPassword(user, password);
    user.setEmail(email);
    user.setVerifiedEmail(email);
    Calendar calendar = Calendar.getInstance();
    calendar.add(Calendar.MONTH, -2);
    user.setPasswordLastUpdated(calendar.getTime());
    userService.updateUser(user);
    if (emailSharedWithOtherUser) {
      User other = createUserWithAuth("sharedmailuser");
      other.setEmail(email);
      userService.updateUser(other);
    }
    clearSecurityContext();

    JsonLoginResponse loginResponse =
        POST("/auth/login", "{'username':'%s','password':'%s'}".formatted(username, password))
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals(
        expectEmailRecovery ? "PASSWORD_EXPIRED_EMAIL_RECOVERY" : "PASSWORD_EXPIRED",
        loginResponse.getLoginStatus());
  }

  @Test
  void testLoginWithAccountExpiredUser() {
    User admin = userService.getUserByUsername("admin");

    Calendar calendar = Calendar.getInstance();
    calendar.setTime(admin.getPasswordLastUpdated());
    calendar.add(Calendar.MONTH, -2);

    admin.setAccountExpiry(calendar.getTime());
    userService.updateUser(admin);

    JsonLoginResponse loginResponse =
        POST("/auth/login", "{'username':'admin','password':'district'}")
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);

    assertEquals("ACCOUNT_EXPIRED", loginResponse.getLoginStatus());
    assertNull(loginResponse.getRedirectUrl());
  }

  /**
   * Verifies that {@code POST /api/auth/updatePassword} is part of the unauthenticated {@code
   * permitAll} allowlist in {@link
   * org.hisp.dhis.webapi.security.config.DhisWebApiWebSecurityConfig}: a user with an expired
   * password is by definition not logged in, so the endpoint must be reachable anonymously. It is
   * safe to expose because {@link org.hisp.dhis.user.UserAccountService#updateExpiredPassword} only
   * proceeds for an expired account whose current password is supplied correctly.
   *
   * <p>The request is issued with raw {@code mvc.perform(...)} (not the {@code POST(...)} helper,
   * which would attach the admin session) so the real filter chain is evaluated anonymously. The
   * body omits the passwords, so the endpoint short-circuits with 400 (required fields) before any
   * user lookup, which proves it was reached; a 302 redirect to the login page would mean it is not
   * on the allowlist.
   */
  @Test
  void testUpdatePasswordReachableWithoutAuthentication() throws Exception {
    clearSecurityContext();

    mvc.perform(
            post("/api/auth/updatePassword")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(
            content()
                .string(containsString("Username, old password and new password are required")));
  }

  @Test
  void testSessionGetsCreated() {
    userService.invalidateAllSessions();

    HttpResponse response = POST("/auth/login", "{'username':'admin','password':'district'}");
    assertNotNull(response);

    assertEquals(1, sessionRegistry.getAllPrincipals().size());
    UserDetails actual = (UserDetails) sessionRegistry.getAllPrincipals().get(0);

    assertNotNull(actual);
    assertEquals("admin", actual.getUsername());
  }

  private void loginWith2FACode(String code) {
    JsonLoginResponse ok2FaCodeResponse =
        POST(
                "/auth/login",
                "{'username':'admin','password':'district','twoFactorCode':'%s'}".formatted(code))
            .content(HttpStatus.OK)
            .as(JsonLoginResponse.class);
    assertEquals("SUCCESS", ok2FaCodeResponse.getLoginStatus());
    assertEquals("/", ok2FaCodeResponse.getRedirectUrl());
  }
}
