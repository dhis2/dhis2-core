/*
 * Copyright (c) 2004-2022, University of Oslo
 * All rights reserved.
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 * Redistributions of source code must retain the above copyright notice, this
 * list of conditions and the following disclaimer.
 *
 * Redistributions in binary form must reproduce the above copyright notice,
 * this list of conditions and the following disclaimer in the documentation
 * and/or other materials provided with the distribution.
 * Neither the name of the HISP project nor the names of its contributors may
 * be used to endorse or promote products derived from this software without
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

import static org.hisp.dhis.external.conf.ConfigurationKey.SERVER_BASE_URL;
import static org.hisp.dhis.utils.Assertions.assertContainsOnly;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import java.util.Calendar;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.jsontree.JsonMixed;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.security.PasswordManager;
import org.hisp.dhis.setting.SettingKey;
import org.hisp.dhis.setting.SystemSettingManager;
import org.hisp.dhis.user.User;
import org.hisp.dhis.web.HttpStatus;
import org.hisp.dhis.webapi.DhisControllerIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Tests the {@link AccountController} using (mocked) REST requests.
 *
 * @author Jan Bernitt
 */
class AccountControllerTest extends DhisControllerIntegrationTest {
  private static final String OLD_PASSWORD = "Str0ng_old_1!";
  private static final String NEW_PASSWORD = "Str0ng_new_1!";

  @Autowired private SystemSettingManager systemSettingManager;
  @Autowired private PasswordManager passwordManager;

  private String originalServerBaseUrl;

  @BeforeEach
  void rememberServerBaseUrl() {
    originalServerBaseUrl =
        dhisConfigurationProvider.getProperties().getProperty(SERVER_BASE_URL.getKey());
  }

  @AfterEach
  void afterEach() {
    systemSettingManager.saveSystemSetting(SettingKey.CREDENTIALS_EXPIRES, 0);
    systemSettingManager.saveSystemSetting(SettingKey.ACCOUNT_RECOVERY, false);
    systemSettingManager.saveSystemSetting(SettingKey.EMAIL_HOST_NAME, "");
    systemSettingManager.saveSystemSetting(SettingKey.EMAIL_USERNAME, "");
    systemSettingManager.saveSystemSetting(SettingKey.EMAIL_PASSWORD, "");
    if (originalServerBaseUrl == null) {
      dhisConfigurationProvider.getProperties().remove(SERVER_BASE_URL.getKey());
    } else {
      dhisConfigurationProvider
          .getProperties()
          .put(SERVER_BASE_URL.getKey(), originalServerBaseUrl);
    }
  }

  @Test
  void testRecoverAccount_NotEnabled() {
    User test = switchToNewUser("test");
    switchToSuperuser();
    clearSecurityContext();
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Account recovery is not enabled",
        POST("/account/recovery?username=" + test.getUsername()).content(HttpStatus.CONFLICT));
  }

  @Test
  void testRestoreAccount_InvalidTokenPassword() {
    clearSecurityContext();
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "Account recovery failed",
        POST("/account/restore?token=xyz&password=secret").content(HttpStatus.CONFLICT));
  }

  @Test
  void testRecoverAccount_UsernameNotExist() {
    systemSettingManager.saveSystemSetting(SettingKey.ACCOUNT_RECOVERY, Boolean.TRUE);
    clearSecurityContext();
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "User does not exist: BART",
        POST("/account/recovery?username=BART").content(HttpStatus.CONFLICT));
  }

  @Test
  void testRecoverAccount_NotValidEmail() {
    systemSettingManager.saveSystemSetting(SettingKey.ACCOUNT_RECOVERY, Boolean.TRUE);
    clearSecurityContext();
    assertWebMessage(
        "Conflict",
        409,
        "ERROR",
        "User account does not have a valid email address",
        POST("/account/recovery?username=" + superUser.getUsername()).content(HttpStatus.CONFLICT));
  }

  @Test
  void testRecoverAccount_OK() {
    switchToNewUser("test");
    systemSettingManager.saveSystemSetting(SettingKey.ACCOUNT_RECOVERY, Boolean.TRUE);
    clearSecurityContext();
    POST("/account/recovery?username=test").content(HttpStatus.OK);
  }

  @Test
  void testCreateAccount() {
    systemSettingManager.saveSystemSetting(SettingKey.SELF_REGISTRATION_NO_RECAPTCHA, Boolean.TRUE);
    assertWebMessage(
        "Bad Request",
        400,
        "ERROR",
        "User self registration is not allowed",
        POST("/account?username=test&firstName=fn&surname=sn&password=Pass%23%23%23123663&email=test@example.com&phoneNumber=0123456789&employer=em")
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  void testUpdatePassword_NonExpired() {
    assertMessage(
        "status",
        "NON_EXPIRED",
        "Account is not expired, redirecting to login.",
        POST("/account/password?username=admin&oldPassword=xyz&password=abc")
            .content(HttpStatus.BAD_REQUEST));
  }

  @Test
  void testUpdatePassword_ExpiredEmailRecoveryRequired() {
    User user = createExpiredUser("expiredmail");
    enableEmailRecovery("http://localhost:8080");
    clearSecurityContext();

    assertMessage(
        "status",
        "EMAIL_RECOVERY_REQUIRED",
        "Password must be reset using email recovery for this account",
        POST(updatePasswordUrl(user.getUsername())).content(HttpStatus.BAD_REQUEST));

    User updated = userService.getUserByUsername(user.getUsername());
    assertTrue(passwordManager.matches(OLD_PASSWORD, updated.getPassword()));
    assertFalse(userService.userNonExpired(updated));
  }

  @Test
  void testUpdatePassword_WrongOldPasswordDoesNotRevealEmailRecovery() {
    createExpiredUser("expiredwrong");
    enableEmailRecovery("http://localhost:8080");
    clearSecurityContext();

    assertMessage(
        "status",
        "NON_MATCHING_PASSWORD",
        "Old password is wrong, please correct and try again.",
        POST("/account/password?username=expiredwrong&oldPassword=WR0ng_pw_9!&password="
                + NEW_PASSWORD)
            .content(HttpStatus.BAD_REQUEST));
  }

  static Stream<Arguments> expiredOldPasswordPathCases() {
    return Stream.of(
        arguments("no email", null, "http://localhost:8080"),
        arguments("server base URL unset", "expiredold@dhis2.org", ""));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("expiredOldPasswordPathCases")
  void testUpdatePassword_ExpiredOldPasswordPathOk(
      String description, String email, String serverBaseUrl) {
    User user = createExpiredUser("expiredold");
    user.setEmail(email);
    userService.updateUser(user);
    enableEmailRecovery(serverBaseUrl);
    clearSecurityContext();

    assertMessage(
        "status",
        "OK",
        "Account was updated.",
        POST(updatePasswordUrl(user.getUsername())).content(HttpStatus.OK));

    User updated = userService.getUserByUsername(user.getUsername());
    assertTrue(passwordManager.matches(NEW_PASSWORD, updated.getPassword()));
  }

  @Test
  void testValidateUserNameGet_UserNameAvailable() {
    assertMessage(
        "response", "success", "", GET("/account/username?username=abcd").content(HttpStatus.OK));
  }

  @Test
  void testValidateUserNameGet_UserNameTaken() {
    assertMessage(
        "response",
        "error",
        "Username is already taken",
        GET("/account/username?username=admin").content(HttpStatus.OK));
  }

  @Test
  void testValidateUserNamePost_UserNameAvailable() {
    assertMessage(
        "response",
        "success",
        "",
        POST("/account/validateUsername?username=abcd").content(HttpStatus.OK));
  }

  @Test
  void testValidateUserNamePost_UserNameTaken() {
    assertMessage(
        "response",
        "error",
        "Username is already taken",
        POST("/account/validateUsername?username=admin").content(HttpStatus.OK));
  }

  @Test
  void testValidatePasswordGet_PasswordValid() {
    assertMessage(
        "response",
        "success",
        "",
        GET("/account/password?password=Sup€rSecre1").content(HttpStatus.OK));
  }

  @Test
  void testValidatePasswordGet_PasswordNotValid() {
    assertMessage(
        "response",
        "error",
        "Password must have at least 8, and at most 72 characters",
        GET("/account/password?password=xyz").content(HttpStatus.OK));
  }

  @Test
  void testValidatePasswordPost_PasswordValid() {
    assertMessage(
        "response",
        "success",
        "",
        POST("/account/validatePassword?password=Sup€rSecre1").content(HttpStatus.OK));
  }

  @Test
  void testValidatePasswordPost_PasswordNotValid() {
    assertMessage(
        "response",
        "error",
        "Password must have at least 8, and at most 72 characters",
        POST("/account/validatePassword?password=xyz").content(HttpStatus.OK));
  }

  @Test
  void testGetLinkedAccounts() {
    createUserWithAuth("usera");
    createUserWithAuth("userb");

    String openId = "email@provider.com";
    List<User> allUsers = userService.getAllUsers();
    for (User user : allUsers) {
      user.setOpenId(openId);
      userService.updateUser(user);
    }

    JsonMixed response = GET("/account/linkedAccounts").content(HttpStatus.OK);
    JsonList<JsonObject> users = response.getList("users", JsonObject.class);
    assertEquals(4, users.size());
  }

  private User createExpiredUser(String username) {
    systemSettingManager.saveSystemSetting(SettingKey.CREDENTIALS_EXPIRES, 1);

    User user = createUserWithAuth(username);
    userService.encodeAndSetPassword(user, OLD_PASSWORD);
    Calendar calendar = Calendar.getInstance();
    calendar.add(Calendar.MONTH, -2);
    user.setPasswordLastUpdated(calendar.getTime());
    userService.updateUser(user);
    return user;
  }

  /** Recovery and SMTP settings with which a reset mail could be sent (given base URL). */
  private void enableEmailRecovery(String serverBaseUrl) {
    systemSettingManager.saveSystemSetting(SettingKey.ACCOUNT_RECOVERY, true);
    systemSettingManager.saveSystemSetting(SettingKey.EMAIL_HOST_NAME, "mail.example.com");
    systemSettingManager.saveSystemSetting(SettingKey.EMAIL_USERNAME, "noreply");
    systemSettingManager.saveSystemSetting(SettingKey.EMAIL_PASSWORD, "secret");
    dhisConfigurationProvider.getProperties().put(SERVER_BASE_URL.getKey(), serverBaseUrl);
  }

  private static String updatePasswordUrl(String username) {
    return "/account/password?username=%s&oldPassword=%s&password=%s"
        .formatted(username, OLD_PASSWORD, NEW_PASSWORD);
  }

  private static void assertMessage(String key, String value, String message, JsonMixed response) {
    assertContainsOnly(Set.of(key, "message"), response.names());
    assertEquals(value, response.getString(key).string());
    assertEquals(message, response.getString("message").string());
  }
}
