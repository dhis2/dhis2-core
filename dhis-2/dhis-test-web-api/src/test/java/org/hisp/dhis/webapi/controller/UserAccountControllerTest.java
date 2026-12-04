/*
 * Copyright (c) 2004-2022, University of Oslo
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
package org.hisp.dhis.webapi.controller;

import static org.hisp.dhis.test.webapi.Assertions.assertWebMessage;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.Calendar;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.common.auth.RegistrationParams;
import org.hisp.dhis.common.auth.UserInviteParams;
import org.hisp.dhis.common.auth.UserRegistrationParams;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.message.MessageSender;
import org.hisp.dhis.organisationunit.OrganisationUnit;
import org.hisp.dhis.outboundmessage.OutboundMessage;
import org.hisp.dhis.security.PasswordManager;
import org.hisp.dhis.setting.SystemSettingsService;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.test.webapi.json.domain.JsonUser;
import org.hisp.dhis.user.User;
import org.hisp.dhis.util.DateUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Slf4j
@Transactional
class UserAccountControllerTest extends H2ControllerIntegrationTestBase {

  @Autowired private MessageSender emailMessageSender;
  @Autowired private SystemSettingsService settingsService;
  @Autowired private PasswordManager passwordEncoder;
  @Autowired private DhisConfigurationProvider configurationProvider;

  private String superUserRoleUid;

  @BeforeEach
  final void setupHere() {
    emailMessageSender.clearMessages();
    configurationProvider
        .getProperties()
        .put(ConfigurationKey.SERVER_BASE_URL.getKey(), "http://localhost:8080");
  }

  @AfterEach
  void afterEach() {
    emailMessageSender.clearMessages();
    settingsService.put("keyAccountRecovery", false);
    settingsService.put("credentialsExpires", 0);
    settingsService.put("keyEmailHostName", "");
    settingsService.put("keyEmailUsername", "");
    settingsService.clearCurrentSettings();
  }

  @Test
  @DisplayName("Happy path for forgot password with username as input")
  void testResetPasswordOkUsername() {
    settingsService.put("keyAccountRecovery", true);
    User user = switchToNewUser("testA");
    clearSecurityContext();
    sendForgotPasswordRequest(user.getUsername());
    doAndCheckPasswordResetWithUser(user);
  }

  @Test
  @DisplayName("Happy path for forgot password with email as input")
  void testResetPasswordOkEmail() {
    settingsService.put("keyAccountRecovery", true);
    User user = switchToNewUser("testB");
    clearSecurityContext();
    sendForgotPasswordRequest(user.getEmail());
    doAndCheckPasswordResetWithUser(user);
  }

  @Test
  @DisplayName(
      "Send wrong/non-existent email, should return OK to avoid email enumeration and not send any email")
  void testResetPasswordWrongEmail() {
    settingsService.put("keyAccountRecovery", true);
    clearSecurityContext();
    sendForgotPasswordRequest("wrong@email.com");
    assertTrue(emailMessageSender.getAllMessages().isEmpty());
  }

  @Test
  @DisplayName(
      "Send wrong/non-existent username, should return OK to avoid username enumeration and not send any email")
  void testResetPasswordWrongUsername() {
    settingsService.put("keyAccountRecovery", true);
    clearSecurityContext();
    sendForgotPasswordRequest("wrong");
    List<OutboundMessage> allMessages = emailMessageSender.getAllMessages();
    assertTrue(allMessages.isEmpty());
  }

  @Test
  @DisplayName(
      "Send non-unique email, should return OK to avoid username enumeration and not send any email")
  void testResetPasswordNonUniqueEmail() {
    settingsService.put("keyAccountRecovery", true);

    switchToAdminUser();
    User userA = createUserWithAuth("userA");
    userA.setEmail("same@email.no");
    User userB = createUserWithAuth("userB");
    userB.setEmail("same@email.no");

    clearSecurityContext();
    sendForgotPasswordRequest("wrong");
    List<OutboundMessage> allMessages = emailMessageSender.getAllMessages();
    assertTrue(allMessages.isEmpty());
  }

  @Test
  @DisplayName(
      "Try to reset password for external auth user, should return OK to avoid username enumeration and not send any email")
  void testResetPasswordExternalAuthUser() {
    settingsService.put("keyAccountRecovery", true);
    clearSecurityContext();
    User user = switchToNewUser("testC");
    user.setExternalAuth(true);
    userService.updateUser(user);

    sendForgotPasswordRequest("testC");
    List<OutboundMessage> allMessages = emailMessageSender.getAllMessages();
    assertTrue(allMessages.isEmpty());
  }

  @Test
  void testResetPasswordNoBaseUrl() {
    configurationProvider.getProperties().put(ConfigurationKey.SERVER_BASE_URL.getKey(), "");
    settingsService.put("keyAccountRecovery", true);
    clearSecurityContext();
    POST("/auth/forgotPassword", "{'emailOrUsername':'%s'}".formatted("userA"))
        .content(HttpStatus.CONFLICT);
  }

  private void doAndCheckPasswordResetWithUser(User user) {
    String token = fetchTokenInSentEmail(user);
    String newPassword = "Abxf123###...";
    POST("/auth/passwordReset", "{'newPassword':'%s', 'token':'%s'}".formatted(newPassword, token))
        .content(HttpStatus.OK);

    User updatedUser = userService.getUserByUsername(user.getUsername());
    boolean passwordMatch = passwordEncoder.matches(newPassword, updatedUser.getPassword());

    assertTrue(passwordMatch);
  }

  @Test
  @DisplayName("Expired user changes password via auth/updatePassword and it is persisted")
  void testUpdatePasswordExpiredOk() {
    String oldPassword = "Str0ng_old_1!";
    String newPassword = "Str0ng_new_1!";
    // Recovery off (default) keeps the emailless path; pin explicitly against suite order.
    settingsService.put("keyAccountRecovery", false);
    settingsService.clearCurrentSettings();
    User user = createExpiredUser("expireda", oldPassword);
    clearSecurityContext();

    assertWebMessage(
        "OK",
        200,
        "OK",
        "Password updated",
        POST(
                "/auth/updatePassword",
                "{'username':'%s','oldPassword':'%s','newPassword':'%s'}"
                    .formatted(user.getUsername(), oldPassword, newPassword))
            .content(HttpStatus.OK));

    User updated = userService.getUserByUsername(user.getUsername());
    assertTrue(passwordEncoder.matches(newPassword, updated.getPassword()));
    // The account is no longer expired, so the frontend's follow-up auth/login will succeed.
    assertTrue(userService.userNonExpired(updated));
  }

  /**
   * Templates with whitespace at the edges, written as JSON string content: trailing, leading,
   * both, tab and non-breaking space.
   */
  static Stream<String> edgeWhitespaceJsonTemplates() {
    return Stream.of("%s ", " %s", " %s ", "\\t%s\\t", "\\u00a0%s\\u00a0");
  }

  @ParameterizedTest
  @MethodSource("edgeWhitespaceJsonTemplates")
  void testUpdatePasswordIgnoresEdgeWhitespaceInUsername(String template) {
    String oldPassword = "Str0ng_old_1!";
    String newPassword = "Str0ng_new_1!";
    User user = createExpiredUser(uniqueUsername(), oldPassword);
    clearSecurityContext();

    POST(
            "/auth/updatePassword",
            "{'username':'%s','oldPassword':'%s','newPassword':'%s'}"
                .formatted(template.formatted(user.getUsername()), oldPassword, newPassword))
        .content(HttpStatus.OK);

    User updated = userService.getUserByUsername(user.getUsername());
    assertTrue(passwordEncoder.matches(newPassword, updated.getPassword()));
  }

  @ParameterizedTest
  @MethodSource("edgeWhitespaceJsonTemplates")
  void testResetPasswordIgnoresEdgeWhitespaceInUsername(String template) {
    settingsService.put("keyAccountRecovery", true);
    User user = switchToNewUser(uniqueUsername());
    clearSecurityContext();

    sendForgotPasswordRequest(template.formatted(user.getUsername()));

    assertMessageSendTo(user.getEmail());
  }

  @ParameterizedTest
  @MethodSource("edgeWhitespaceJsonTemplates")
  void testResetPasswordIgnoresEdgeWhitespaceInEmail(String template) {
    settingsService.put("keyAccountRecovery", true);
    User user = switchToNewUser(uniqueUsername());
    clearSecurityContext();

    sendForgotPasswordRequest(template.formatted(user.getEmail()));

    assertMessageSendTo(user.getEmail());
  }

  /**
   * Space characters a stored email can start with: the email validator accepts them, so user
   * writes can store them, while the edge whitespace strip removes them.
   */
  @ParameterizedTest
  @ValueSource(strings = {"\u00a0", "\u2007", "\u3000"})
  void testResetPasswordWithExactEmailStoredWithLeadingSpaceCharacter(String prefix) {
    settingsService.put("keyAccountRecovery", true);
    User user = switchToNewUser(uniqueUsername());
    storeEmail(user, prefix + user.getEmail());
    clearSecurityContext();

    sendForgotPasswordRequest(user.getEmail());

    assertMessageSendTo(user.getEmail());
  }

  @Test
  void testResetPasswordPrefersExactEmailOverStrippedEmail() {
    settingsService.put("keyAccountRecovery", true);
    User plain = switchToNewUser(uniqueUsername());
    User padded = switchToNewUser(uniqueUsername());
    storeEmail(padded, "\u00a0" + plain.getEmail());
    clearSecurityContext();

    sendForgotPasswordRequest(padded.getEmail());
    assertMessageSendTo(padded.getEmail());
    assertTrue(emailMessageSender.getMessagesByEmail(plain.getEmail()).isEmpty());

    sendForgotPasswordRequest(plain.getEmail() + " ");
    assertMessageSendTo(plain.getEmail());
  }

  /** Stores {@code email} as the email of {@code user} without the email syntax check. */
  private void storeEmail(User user, String email) {
    user.setEmail(email);
    userService.updateUser(user);
  }

  /**
   * Templates for usernames stored with whitespace at the edges, as raw characters: trailing,
   * leading and non-breaking space. Rows from before the username syntax check (2.38) and paths
   * that skip the check can hold such usernames.
   */
  static Stream<String> storedEdgeWhitespaceTemplates() {
    return Stream.of("%s ", " %s", "\u00a0%s");
  }

  @ParameterizedTest
  @MethodSource("storedEdgeWhitespaceTemplates")
  void testUpdatePasswordWithExactUsernameStoredWithEdgeWhitespace(String template) {
    String oldPassword = "Str0ng_old_1!";
    String newPassword = "Str0ng_new_1!";
    User user = createExpiredUser(template.formatted(uniqueUsername()), oldPassword);
    clearSecurityContext();

    POST(
            "/auth/updatePassword",
            "{'username':'%s','oldPassword':'%s','newPassword':'%s'}"
                .formatted(user.getUsername(), oldPassword, newPassword))
        .content(HttpStatus.OK);

    User updated = userService.getUserByUsername(user.getUsername());
    assertTrue(passwordEncoder.matches(newPassword, updated.getPassword()));
  }

  @ParameterizedTest
  @MethodSource("storedEdgeWhitespaceTemplates")
  void testResetPasswordWithExactUsernameStoredWithEdgeWhitespace(String template) {
    settingsService.put("keyAccountRecovery", true);
    User user = createUserStoredAs(template.formatted(uniqueUsername()));
    clearSecurityContext();

    sendForgotPasswordRequest(user.getUsername());

    assertMessageSendTo(user.getEmail());
  }

  @Test
  void testResetPasswordPrefersExactUsernameOverStrippedUsername() {
    settingsService.put("keyAccountRecovery", true);
    User plain = switchToNewUser(uniqueUsername());
    User padded = createUserStoredAs(" " + plain.getUsername());
    clearSecurityContext();

    sendForgotPasswordRequest(padded.getUsername());
    assertMessageSendTo(padded.getEmail());
    assertTrue(emailMessageSender.getMessagesByEmail(plain.getEmail()).isEmpty());

    sendForgotPasswordRequest(plain.getUsername() + " ");
    assertMessageSendTo(plain.getEmail());
  }

  /**
   * Creates a user with a valid username and email, then stores {@code storedUsername} as its
   * username without the username syntax check.
   */
  private User createUserStoredAs(String storedUsername) {
    User user = switchToNewUser(uniqueUsername());
    user.setUsername(storedUsername);
    userService.updateUser(user);
    return user;
  }

  /** A fresh username per test, so the per-user recovery lockout never carries over. */
  private static String uniqueUsername() {
    return "user" + CodeGenerator.generateUid().toLowerCase();
  }

  @Test
  @DisplayName(
      "Expired user with email recovery available cannot use auth/updatePassword (must use email)")
  void testUpdatePasswordExpiredEmailRecoveryRequired() {
    String oldPassword = "Str0ng_old_1!";
    String newPassword = "Str0ng_new_1!";
    User user = createExpiredUser("expiredemail", oldPassword);
    // createUserWithAuth sets email username@dhis2.org; verify it and enable recovery + email
    // settings so validateRestore succeeds (FakeMessageSender is always configured in tests).
    user.setVerifiedEmail(user.getEmail());
    userService.updateUser(user);
    settingsService.put("keyAccountRecovery", true);
    settingsService.put("keyEmailHostName", "mail.example.com");
    settingsService.put("keyEmailUsername", "noreply");
    settingsService.put("keyEmailPassword", "secret");
    settingsService.clearCurrentSettings();
    clearSecurityContext();

    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Password must be reset using email recovery for this account",
        POST(
                "/auth/updatePassword",
                "{'username':'%s','oldPassword':'%s','newPassword':'%s'}"
                    .formatted(user.getUsername(), oldPassword, newPassword))
            .content(HttpStatus.CONFLICT));

    User updated = userService.getUserByUsername(user.getUsername());
    assertTrue(passwordEncoder.matches(oldPassword, updated.getPassword()));
    assertFalse(userService.userNonExpired(updated));
  }

  static Stream<Arguments> expiredOldPasswordPathCases() {
    return Stream.of(
        arguments("no email", null, false, "http://localhost:8080"),
        arguments("unverified email", "expiredold@dhis2.org", false, "http://localhost:8080"),
        arguments("server base URL unset", "expiredold@dhis2.org", true, ""));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("expiredOldPasswordPathCases")
  @DisplayName("Expired user keeps auth/updatePassword when email recovery cannot complete")
  void testUpdatePasswordExpiredOldPasswordPathOk(
      String description, String email, boolean emailVerified, String serverBaseUrl) {
    String oldPassword = "Str0ng_old_1!";
    String newPassword = "Str0ng_new_1!";
    User user = createExpiredUser("expiredold", oldPassword);
    user.setEmail(email);
    user.setVerifiedEmail(emailVerified ? email : null);
    userService.updateUser(user);
    configurationProvider
        .getProperties()
        .put(ConfigurationKey.SERVER_BASE_URL.getKey(), serverBaseUrl);
    settingsService.put("keyAccountRecovery", true);
    settingsService.put("keyEmailHostName", "mail.example.com");
    settingsService.put("keyEmailUsername", "noreply");
    settingsService.put("keyEmailPassword", "secret");
    settingsService.clearCurrentSettings();
    clearSecurityContext();

    assertWebMessage(
        "OK",
        200,
        "OK",
        "Password updated",
        POST(
                "/auth/updatePassword",
                "{'username':'%s','oldPassword':'%s','newPassword':'%s'}"
                    .formatted(user.getUsername(), oldPassword, newPassword))
            .content(HttpStatus.OK));

    User updated = userService.getUserByUsername(user.getUsername());
    assertTrue(passwordEncoder.matches(newPassword, updated.getPassword()));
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
   * The login app sends the typed username to {@code forgotPassword}. When email recovery is the
   * required path (old-password change refused), that request must send the reset mail; otherwise
   * the old-password change must work, so the account is never locked out of self-service.
   */
  @ParameterizedTest(name = "{0}")
  @MethodSource("expiredPasswordRecoveryPathCases")
  @DisplayName("Expired user keeps one working path: reset mail by username or old-password change")
  void testExpiredPasswordKeepsWorkingRecoveryPath(
      String description,
      String username,
      String email,
      boolean emailSharedWithOtherUser,
      boolean expectEmailRecovery) {
    String oldPassword = "Str0ng_old_1!";
    String newPassword = "Str0ng_new_1!";
    User user = createExpiredUser(username, oldPassword);
    user.setEmail(email);
    user.setVerifiedEmail(email);
    userService.updateUser(user);
    if (emailSharedWithOtherUser) {
      User other = createUserWithAuth("sharedmailuser");
      other.setEmail(email);
      userService.updateUser(other);
    }
    settingsService.put("keyAccountRecovery", true);
    settingsService.put("keyEmailHostName", "mail.example.com");
    settingsService.put("keyEmailUsername", "noreply");
    settingsService.put("keyEmailPassword", "secret");
    settingsService.clearCurrentSettings();
    clearSecurityContext();

    sendForgotPasswordRequest(username);
    HttpStatus updateStatus =
        POST(
                "/auth/updatePassword",
                "{'username':'%s','oldPassword':'%s','newPassword':'%s'}"
                    .formatted(username, oldPassword, newPassword))
            .status();

    if (expectEmailRecovery) {
      assertEquals(1, emailMessageSender.getAllMessages().size());
      assertEquals(1, emailMessageSender.getMessagesByEmail(email).size());
      assertEquals(HttpStatus.CONFLICT, updateStatus);
    } else {
      assertTrue(emailMessageSender.getAllMessages().isEmpty());
      assertEquals(HttpStatus.OK, updateStatus);
      User updated = userService.getUserByUsername(username);
      assertTrue(passwordEncoder.matches(newPassword, updated.getPassword()));
    }
  }

  @Test
  @DisplayName("Non-expired account is rejected only when the correct password is supplied")
  void testUpdatePasswordNonExpired() {
    String oldPassword = "Str0ng_old_1!";
    User user = createUserWithAuth("nonexpired");
    userService.encodeAndSetPassword(user, oldPassword);
    userService.updateUser(user);
    clearSecurityContext();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Account is not expired",
        POST(
                "/auth/updatePassword",
                "{'username':'%s','oldPassword':'%s','newPassword':'Str0ng_new_1!'}"
                    .formatted(user.getUsername(), oldPassword))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName(
      "Non-expired account with wrong password gets the generic message, not the expiry hint")
  void testUpdatePasswordNonExpiredWrongPasswordIsGeneric() {
    User user = createUserWithAuth("nonexpiredwrong");
    userService.encodeAndSetPassword(user, "Str0ng_old_1!");
    userService.updateUser(user);
    clearSecurityContext();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Invalid username or password",
        POST(
                "/auth/updatePassword",
                "{'username':'%s','oldPassword':'WR0ng_pw_9!','newPassword':'Str0ng_new_1!'}"
                    .formatted(user.getUsername()))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Wrong old password is rejected with a generic message")
  void testUpdatePasswordWrongOldPassword() {
    User user = createExpiredUser("expiredb", "Str0ng_old_1!");
    clearSecurityContext();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Invalid username or password",
        POST(
                "/auth/updatePassword",
                "{'username':'%s','oldPassword':'WR0ng_pw_9!','newPassword':'Str0ng_new_1!'}"
                    .formatted(user.getUsername()))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Unknown username is rejected with the same generic message (no enumeration)")
  void testUpdatePasswordUnknownUser() {
    clearSecurityContext();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Invalid username or password",
        POST(
                "/auth/updatePassword",
                "{'username':'no_such_user','oldPassword':'x','newPassword':'Str0ng_new_1!'}")
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Missing fields are rejected")
  void testUpdatePasswordMissingFields() {
    clearSecurityContext();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Username, old password and new password are required",
        POST("/auth/updatePassword", "{'username':'admin'}").content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("New password equal to username is rejected")
  void testUpdatePasswordEqualToUsername() {
    String oldPassword = "Str0ng_old_1!";
    User user = createExpiredUser("expiredc", oldPassword);
    clearSecurityContext();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Password cannot be equal to username",
        POST(
                "/auth/updatePassword",
                "{'username':'%s','oldPassword':'%s','newPassword':'%s'}"
                    .formatted(user.getUsername(), oldPassword, user.getUsername()))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Weak new password is rejected by the password policy")
  void testUpdatePasswordWeakNewPassword() {
    String oldPassword = "Str0ng_old_1!";
    User user = createExpiredUser("expiredd", oldPassword);
    clearSecurityContext();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Password must have at least one digit",
        POST(
                "/auth/updatePassword",
                "{'username':'%s','oldPassword':'%s','newPassword':'tester-dhis'}"
                    .formatted(user.getUsername(), oldPassword))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("New password equal to the old password is rejected")
  void testUpdatePasswordSameAsOld() {
    String oldPassword = "Str0ng_old_1!";
    User user = createExpiredUser("expirede", oldPassword);
    clearSecurityContext();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "New password must be different from the old password",
        POST(
                "/auth/updatePassword",
                "{'username':'%s','oldPassword':'%s','newPassword':'%s'}"
                    .formatted(user.getUsername(), oldPassword, oldPassword))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Repeated wrong-password attempts are throttled via the recovery lockout")
  void testUpdatePasswordLocksAfterRepeatedFailures() {
    settingsService.put("keyLockMultipleFailedLogins", true);
    settingsService.clearCurrentSettings();
    User user = createUserWithAuth("bruteforce");
    clearSecurityContext();

    String body =
        "{'username':'%s','oldPassword':'WR0ng_pw_9!','newPassword':'Str0ng_new_1!'}"
            .formatted(user.getUsername());

    // RECOVER_MAX_ATTEMPTS = 5: the first 6 attempts still reach the generic password error,
    // the next one is rejected as locked (403).
    for (int i = 0; i < 6; i++) {
      assertEquals(HttpStatus.BAD_REQUEST, POST("/auth/updatePassword", body).status());
    }
    assertEquals(HttpStatus.FORBIDDEN, POST("/auth/updatePassword", body).status());
  }

  /**
   * Creates a persisted user whose password is {@code password} but whose password-last-updated
   * date is 2 months in the past, combined with a 1-month credential-expiry policy, so the account
   * counts as expired for {@link org.hisp.dhis.user.UserService#userNonExpired(User)}.
   */
  private User createExpiredUser(String username, String password) {
    settingsService.put("credentialsExpires", 1);
    settingsService.clearCurrentSettings();

    User user = createUserWithAuth(username);
    userService.encodeAndSetPassword(user, password);

    Calendar calendar = Calendar.getInstance();
    calendar.add(Calendar.MONTH, -2);
    user.setPasswordLastUpdated(calendar.getTime());
    userService.updateUser(user);
    return user;
  }

  @Test
  @DisplayName("Self registration is allowed when no errors")
  void selfRegIsAllowed() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Created",
        201,
        "OK",
        "Account created",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getUserRegParams(new UserInviteParams())))
            .content(HttpStatus.CREATED));
  }

  @Test
  @DisplayName("Self registration completes and user org unit is correct")
  void regCompleteAndUserConfigOk() {
    disableRecaptcha();
    OrganisationUnit organisationUnit = enableSelfRegistration();

    assertWebMessage(
        "Created",
        201,
        "OK",
        "Account created",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getUserRegParams(new UserInviteParams())))
            .content(HttpStatus.CREATED));

    JsonUser user = GET("/me").content(HttpStatus.OK).as(JsonUser.class);
    assertEquals(organisationUnit.getUid(), user.getOrganisationUnits().get(0).getId());
    assertEquals(
        superUserRoleUid, user.getArray("userRoles").getObject(0).getString("id").string());
  }

  @Test
  @DisplayName("Self registration error when username is null")
  void selfRegUsernameNull() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Username is not specified or invalid",
        POST("/auth/registration", renderService.toJsonAsString(getRegParamsWithUsername(null)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Self registration error when username exists")
  void selfRegUsernameExists() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Username is not specified or invalid",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(
                    getRegParamsWithUsername(getAdminUser().getUsername())))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Self registration error when username invalid")
  void selfRegUsernameInvalid() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Username is not specified or invalid",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getRegParamsWithUsername("..invalid username ..")))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Self registration error when first name null")
  void selfRegFirstNameNull() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "First name is not specified or invalid",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getRegParamsWithFirstName(null, RegType.SELF_REG)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Self registration error when first name too long")
  void selfRegFirstNameTooLong() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "First name is not specified or invalid",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(
                    getRegParamsWithFirstName(StringUtils.repeat('a', 81), RegType.SELF_REG)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Self registration succeeds with single character first name")
  void selfRegSingleCharFirstName() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Created",
        201,
        "OK",
        "Account created",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getRegParamsWithFirstName("A", RegType.SELF_REG)))
            .content(HttpStatus.CREATED));
  }

  @Test
  @DisplayName("Self registration succeeds with single character surname")
  void selfRegSingleCharSurname() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Created",
        201,
        "OK",
        "Account created",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getRegParamsWithSurname("A", RegType.SELF_REG)))
            .content(HttpStatus.CREATED));
  }

  @Test
  @DisplayName("Self registration error when surname null")
  void selfRegSurnameNull() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Surname is not specified or invalid",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getRegParamsWithSurname(null, RegType.SELF_REG)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Self registration error when surname name too long")
  void selfRegSurnameTooLong() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Surname is not specified or invalid",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(
                    getRegParamsWithSurname(StringUtils.repeat('a', 81), RegType.SELF_REG)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @ParameterizedTest
  @MethodSource("passwordData")
  @DisplayName("Self registration error when invalid password data")
  void selfRegInvalidPassword(String input, String expectedError) {
    disableRecaptcha();
    enableSelfRegistration();
    POST("/systemSettings/maxPasswordLength", "72").content(HttpStatus.OK);
    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        expectedError,
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getRegParamsWithPassword(input, RegType.SELF_REG)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Self registration error when null email")
  void selfRegNullEmail() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Email is not specified or invalid",
        POST("/auth/registration", renderService.toJsonAsString(getRegParamsWithEmail(null)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Self registration error when invalid email")
  void selfRegInvalidEmail() {
    disableRecaptcha();
    enableSelfRegistration();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Email is not specified or invalid",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getRegParamsWithEmail("invalidEmail")))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Self registration error when not enabled")
  void selfRegNotEnabled() {
    disableRecaptcha();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "User self registration is not allowed",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getUserRegParams(new UserInviteParams())))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Self registration error when recaptcha enabled and null input")
  void selfRegRecaptcha() {
    settingsService.put("keySelfRegistrationNoRecaptcha", false);

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Recaptcha validation failed.",
        POST(
                "/auth/registration",
                renderService.toJsonAsString(getRegParamsWithRecaptcha(null, RegType.SELF_REG)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Invite registration completes and user can check 'me' endpoint")
  void inviteCompleteAndUsernameOk() {
    disableRecaptcha();
    // setup user as admin
    User adminCreatedUser = getAdminCreatedUser();
    POST("/users", renderService.toJsonAsString(adminCreatedUser)).content(HttpStatus.CREATED);

    switchContextToUser(adminCreatedUser);
    GET("/me").content(HttpStatus.OK);

    User samewisegamgee = userService.getUserByUsername("samewisegamgee");
    samewisegamgee.setIdToken("idToken");
    samewisegamgee.setRestoreToken("$2a$10$fScYIKiJx6sBWBm/U0QgR.fPlLJeMXOu0CmuharO7v5XVOSZRZ.p.");
    samewisegamgee.setRestoreExpiry(DateUtils.getDate(2040, 11, 22, 4, 20));
    userService.updateUser(samewisegamgee);

    assertWebMessage(
        "OK",
        200,
        "OK",
        "Account updated",
        POST("/auth/invite", renderService.toJsonAsString(getInviteRegistrationForm()))
            .content(HttpStatus.OK));

    JsonUser user = GET("/me").content(HttpStatus.OK).as(JsonUser.class);
    assertEquals("samewisegamgee", user.getUsername());
  }

  @Test
  @DisplayName("Invite registration error when first name is null")
  void inviteRegFirstNameNull() {
    disableRecaptcha();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "First name is not specified or invalid",
        POST(
                "/auth/invite",
                renderService.toJsonAsString(getRegParamsWithFirstName(null, RegType.INVITE)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Invite registration error when surname is null")
  void inviteRegSurnameNull() {
    disableRecaptcha();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Surname is not specified or invalid",
        POST(
                "/auth/invite",
                renderService.toJsonAsString(getRegParamsWithSurname(null, RegType.INVITE)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Invite registration error when first name too long")
  void inviteRegFirstNameTooLong() {
    disableRecaptcha();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "First name is not specified or invalid",
        POST(
                "/auth/invite",
                renderService.toJsonAsString(
                    getRegParamsWithFirstName(StringUtils.repeat('a', 81), RegType.INVITE)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Invite registration error when surname name too long")
  void inviteRegSurnameTooLong() {
    disableRecaptcha();

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Surname is not specified or invalid",
        POST(
                "/auth/invite",
                renderService.toJsonAsString(
                    getRegParamsWithSurname(StringUtils.repeat('a', 81), RegType.INVITE)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @ParameterizedTest
  @MethodSource("passwordData")
  @DisplayName("Invite registration error when invalid password data")
  void inviteRegInvalidPassword(String password, String expectedError) {
    disableRecaptcha();
    POST("/systemSettings/maxPasswordLength", "72").content(HttpStatus.OK);
    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        expectedError,
        POST(
                "/auth/invite",
                renderService.toJsonAsString(getRegParamsWithPassword(password, RegType.INVITE)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Invite registration error when recaptcha enabled and null input")
  void inviteRegRecaptcha() {
    settingsService.put("keySelfRegistrationNoRecaptcha", false);

    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "Recaptcha validation failed.",
        POST(
                "/auth/invite",
                renderService.toJsonAsString(getRegParamsWithRecaptcha(null, RegType.INVITE)))
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  @DisplayName("Email is automatically verified when accepting an invitation")
  void testEmailVerificationOnInviteAcceptance() {
    disableRecaptcha();
    // Create a user as an admin
    User adminCreatedUser = getAdminCreatedUser();
    POST("/users", renderService.toJsonAsString(adminCreatedUser)).content(HttpStatus.CREATED);

    User invitedUser = userService.getUserByUsername("samewisegamgee");

    // Verify email is not verified before accepting invitation
    assertNull(
        invitedUser.getVerifiedEmail(), "Email should not be verified before accepting invitation");
    assertFalse(invitedUser.isEmailVerified(), "User's email should not be marked as verified");

    // Configure for invitation acceptance
    invitedUser.setIdToken("idToken");
    invitedUser.setRestoreToken("$2a$10$fScYIKiJx6sBWBm/U0QgR.fPlLJeMXOu0CmuharO7v5XVOSZRZ.p.");
    invitedUser.setRestoreExpiry(DateUtils.getDate(2040, 11, 22, 4, 20));
    invitedUser.setEmail("samewisegamgee@dhis2.org");
    userService.updateUser(invitedUser);

    // Accept the invitation
    assertWebMessage(
        "OK",
        200,
        "OK",
        "Account updated",
        POST("/auth/invite", renderService.toJsonAsString(getInviteRegistrationForm()))
            .content(HttpStatus.OK));

    // Verify that the email is now verified after accepting the invitation
    User updatedUser = userService.getUserByUsername("samewisegamgee");
    assertNotNull(
        "Email should be verified after accepting invitation", updatedUser.getVerifiedEmail());
    assertEquals(
        updatedUser.getEmail(),
        updatedUser.getVerifiedEmail(),
        "Verified email should match the user's email");
    assertTrue(updatedUser.isEmailVerified(), "User's email should be marked as verified");
  }

  private OrganisationUnit enableSelfRegistration() {
    OrganisationUnit selfRegOrgUnit = createOrganisationUnit("test org 123");
    manager.save(selfRegOrgUnit);
    getAdminUser().addOrganisationUnit(selfRegOrgUnit);

    superUserRoleUid = getAdminUser().getUserRoles().iterator().next().getUid();
    POST("/configuration/selfRegistrationRole", superUserRoleUid).content(HttpStatus.NO_CONTENT);
    POST("/configuration/selfRegistrationOrgUnit", selfRegOrgUnit.getUid())
        .content(HttpStatus.NO_CONTENT);
    return selfRegOrgUnit;
  }

  private void disableRecaptcha() {
    settingsService.put("keySelfRegistrationNoRecaptcha", true);
  }

  private static Stream<Arguments> passwordData() {
    return Stream.of(
        arguments(null, "Password is not specified"),
        arguments("tester-dhis", "Password must have at least one digit"),
        arguments("samewisegamgee1", "Password must have at least one upper case"),
        arguments("SAMEWISEGAMGEE1", "Password must have at least one lower case"),
        arguments("samewisegamgeE1", "Password must have at least one special character"),
        arguments("samewisegamgeE1@", "Username/Email must not be a part of password"),
        arguments("samewise@dhis2.orG1@", "Username/Email must not be a part of password"),
        arguments("sA1@", "Password must have at least 8, and at most 72 characters"),
        arguments("sAdmin1@", "Password must not have any generic word"));
  }

  private void sendForgotPasswordRequest(String emailOrUsername) {
    POST("/auth/forgotPassword", "{'emailOrUsername':'%s'}".formatted(emailOrUsername))
        .content(HttpStatus.OK);
  }

  private String fetchTokenInSentEmail(User user) {
    OutboundMessage message = assertMessageSendTo(user.getEmail());
    Pattern pattern = Pattern.compile("\\?token=(.*?)\\n");
    Matcher matcher = pattern.matcher(message.getText());
    String token = "";
    if (matcher.find()) {
      token = matcher.group(1);
    }
    assertFalse(token.isEmpty());
    return token;
  }

  private OutboundMessage assertMessageSendTo(String email) {
    List<OutboundMessage> messagesByEmail = emailMessageSender.getMessagesByEmail(email);
    assertFalse(messagesByEmail.isEmpty());
    return messagesByEmail.get(0);
  }

  private RegistrationParams getUserRegParams(RegistrationParams userParams) {
    userParams.setUsername("samewisegamgee");
    userParams.setFirstName("samewise");
    userParams.setSurname("gamgee");
    userParams.setPassword("Test123!");
    userParams.setEmail("samewise@dhis2.org");
    userParams.setRecaptchaResponse("recaptcha response");
    return userParams;
  }

  private UserInviteParams getInviteRegistrationForm() {
    UserInviteParams regParams = (UserInviteParams) getUserRegParams(new UserInviteParams());
    // this Base64 encoded string needs to start with 'ID' for this invited user test
    // it's part of the recaptcha validation in RestoreOptions#getRestoreOptions
    // this unencoded string is 'idToken:IDrestoreToken'
    regParams.setToken("aWRUb2tlbjpJRHJlc3RvcmVUb2tlbg==");
    return regParams;
  }

  private RegistrationParams getRegParamsWithUsername(String username) {
    RegistrationParams selfRegistrationParams = getUserRegParams(new UserRegistrationParams());
    selfRegistrationParams.setUsername(username);
    return selfRegistrationParams;
  }

  private RegistrationParams getRegParamsWithFirstName(String firstName, RegType regType) {
    RegistrationParams regParams = getUserRegParams(getParamsFromType(regType));
    regParams.setFirstName(firstName);
    return regParams;
  }

  private RegistrationParams getRegParamsWithSurname(String surname, RegType regType) {
    RegistrationParams regParams = getUserRegParams(getParamsFromType(regType));
    regParams.setSurname(surname);
    return regParams;
  }

  private RegistrationParams getRegParamsWithPassword(String password, RegType regType) {
    RegistrationParams regParams = getUserRegParams(getParamsFromType(regType));
    regParams.setPassword(password);
    return regParams;
  }

  private RegistrationParams getRegParamsWithEmail(String email) {
    RegistrationParams regParams = getUserRegParams(new UserRegistrationParams());
    regParams.setEmail(email);
    return regParams;
  }

  private RegistrationParams getRegParamsWithRecaptcha(String recaptcha, RegType regType) {
    RegistrationParams regParams = getUserRegParams(getParamsFromType(regType));
    regParams.setRecaptchaResponse(recaptcha);
    return regParams;
  }

  private User getAdminCreatedUser() {
    User user = new User();
    user.setUid("Uid00000001");
    user.setName("samewise gamgee");
    user.setUsername("samewisegamgee");
    user.setFirstName("samwise");
    user.setSurname("gamgee");
    user.setPassword("Test123!");
    user.setUserRoles(getAdminUser().getUserRoles());
    user.setIdToken("idToken");
    // This hashed string (when matched with raw password) needs to match the password that the
    // invited user will pass when completing their invited registration.
    // Use passwordEncoder.encode("Test123!") in debug to get the expected hash
    user.setRestoreToken("$2a$10$fScYIKiJx6sBWBm/U0QgR.fPlLJeMXOu0CmuharO7v5XVOSZRZ.p.");
    user.setRestoreExpiry(DateUtils.getDate(2040, 11, 22, 4, 20));
    return user;
  }

  private RegistrationParams getParamsFromType(RegType regParamsType) {
    return switch (regParamsType) {
      case SELF_REG -> new UserRegistrationParams();
      case INVITE -> new UserInviteParams();
    };
  }

  enum RegType {
    SELF_REG,
    INVITE
  }
}
