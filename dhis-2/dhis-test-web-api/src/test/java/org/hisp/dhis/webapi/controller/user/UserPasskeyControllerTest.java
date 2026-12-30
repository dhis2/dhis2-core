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
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Date;
import java.util.List;
import java.util.Map;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonList;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.message.MessageSender;
import org.hisp.dhis.outboundmessage.OutboundMessage;
import org.hisp.dhis.security.oidc.DhisOidcUser;
import org.hisp.dhis.security.passkey.WebAuthnCredential;
import org.hisp.dhis.security.passkey.WebAuthnCredentialStore;
import org.hisp.dhis.test.passkey.PasskeyEmulator;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests {@link UserPasskeyController}, the emails about changed passkeys and how passkeys show in
 * the {@link UserTwoFactorAuditController}.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Transactional
@ActiveProfiles("impersonate-user-test")
@ContextConfiguration(classes = PasskeyTestConfig.class)
class UserPasskeyControllerTest extends H2ControllerIntegrationTestBase {

  @Autowired private WebAuthnCredentialStore credentialStore;
  @Autowired private SessionRegistry sessionRegistry;
  @Autowired private MessageSender emailMessageSender;

  private User alice;

  @BeforeEach
  void setUpUser() {
    alice = createUserWithAuth("alice");
    alice.setEmail("alice@example.org");
    userService.updateUser(alice);
    switchToAdminUser();
    emailMessageSender.clearMessages();
  }

  @AfterEach
  void tearDown() {
    emailMessageSender.clearMessages();
    sessionRegistry.removeSessionInformation("session-of-alice");
  }

  @Test
  void testList() {
    addPasskey(alice, "Laptop", "dhis.example.org");
    addPasskey(alice, "Before the domain moved", "old.example.org");

    JsonList<JsonObject> passkeys = GET(passkeysOf(alice)).content().asList(JsonObject.class);

    assertEquals(
        List.of("Laptop", "Before the domain moved"),
        passkeys.toList(passkey -> passkey.getString("label").string()));
    assertEquals(
        List.of(true, false),
        passkeys.toList(passkey -> passkey.getBoolean("usableOnThisServer").booleanValue()));
  }

  @Test
  void testResetAll() {
    addPasskey(alice, "Laptop", "dhis.example.org");
    addPasskey(alice, "Phone", "dhis.example.org");
    signInAlice();

    assertStatus(HttpStatus.OK, DELETE(passkeysOf(alice)));

    assertEquals(0, GET(passkeysOf(alice)).content().size());
    assertTrue(sessionRegistry.getSessionInformation("session-of-alice").isExpired());
    assertEmail("An administrator removed one or more passkeys");
  }

  @Test
  void testResetOne() {
    String laptop = addPasskey(alice, "Laptop", "dhis.example.org");
    addPasskey(alice, "Phone", "dhis.example.org");
    signInAlice();

    assertStatus(HttpStatus.OK, DELETE(passkeysOf(alice) + "/" + laptop));

    assertEquals(1, GET(passkeysOf(alice)).content().size());
    assertTrue(sessionRegistry.getSessionInformation("session-of-alice").isExpired());
    assertEmail("An administrator removed one or more passkeys");
    assertStatus(HttpStatus.NOT_FOUND, DELETE(passkeysOf(alice) + "/" + laptop));
  }

  @Test
  void testReset_OnlyForOthers() {
    addPasskey(getAdminUser(), "Laptop", "dhis.example.org");

    assertStatus(HttpStatus.FORBIDDEN, DELETE(passkeysOf(getAdminUser())));
    assertEquals(1, GET(passkeysOf(getAdminUser())).content().size());
  }

  @Test
  void testWithoutPermission() {
    String laptop = addPasskey(alice, "Laptop", "dhis.example.org");
    switchToNewUser("bob", "F_USER_VIEW");

    assertStatus(HttpStatus.FORBIDDEN, GET(passkeysOf(alice)));
    assertStatus(HttpStatus.FORBIDDEN, DELETE(passkeysOf(alice)));
    assertStatus(HttpStatus.FORBIDDEN, DELETE(passkeysOf(alice) + "/" + laptop));

    switchToAdminUser();
    assertEquals(1, GET(passkeysOf(alice)).content().size());
  }

  @Test
  void testUnknownUser() {
    assertStatus(HttpStatus.NOT_FOUND, GET("/users/" + CodeGenerator.generateUid() + "/passkeys"));
  }

  @Test
  @DisplayName("Users get an email when they add and remove a passkey, without its label")
  void testEmailOnOwnChanges() {
    UserDetails principal = userService.createUserDetails(alice);
    injectSecurityContext(principal);
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                principal,
                null,
                List.of(
                    FactorGrantedAuthority.fromAuthority(
                        FactorGrantedAuthority.PASSWORD_AUTHORITY))));
    String options = POST("/me/passkeys/options").content().toString();
    String credential = new PasskeyEmulator(PasskeyTestConfig.ORIGIN).create(options);

    String uid =
        POST("/me/passkeys", "{\"label\":\"<b>Laptop</b>\",\"credential\":" + credential + "}")
            .content(HttpStatus.CREATED)
            .getString("id")
            .string();
    assertFalse(assertEmail("A passkey was added to your account").contains("Laptop"));

    emailMessageSender.clearMessages();
    assertStatus(HttpStatus.OK, DELETE("/me/passkeys/" + uid));
    assertEmail("A passkey was removed from your account");
  }

  @Test
  @DisplayName("A usable passkey counts as two-factor authentication")
  void testTwoFactorAudit() {
    JsonObject before = GET("/users/twoFactor/summary").content();
    addPasskey(alice, "Laptop", "dhis.example.org");
    addPasskey(alice, "Phone", "dhis.example.org");
    addPasskey(getAdminUser(), "Before the domain moved", "old.example.org");

    JsonObject after = GET("/users/twoFactor/summary").content();

    assertAll(
        () -> assertEquals(0, before.getNumber("withPasskeys").intValue()),
        () -> assertEquals(1, after.getNumber("withPasskeys").intValue()),
        () -> assertEquals(1, difference("enabled", before, after)),
        () -> assertEquals(-1, difference("disabled", before, after)),
        () -> assertEquals(0, difference("byType.NOT_ENABLED", before, after)),
        () -> assertEquals(0, difference("privileged.withAllAuthorityMissing2FA", before, after)));
    assertEquals(List.of("alice"), auditedUsers("ENABLED"));
    assertFalse(auditedUsers("DISABLED").contains("alice"));
    assertTrue(auditedUsers("DISABLED").contains("admin"));

    addPasskey(getAdminUser(), "Laptop", "dhis.example.org");
    assertEquals(
        -1,
        difference(
            "privileged.withAllAuthorityMissing2FA",
            before,
            GET("/users/twoFactor/summary").content()));
  }

  @Test
  @DisplayName("The principal knows if the user has a passkey for this server")
  void testUserDetails() {
    assertFalse(userService.createUserDetails(alice).hasPasskeys());

    addPasskey(alice, "Before the domain moved", "old.example.org");
    addPasskey(getAdminUser(), "Laptop", "dhis.example.org");
    assertFalse(userService.createUserDetails(alice).hasPasskeys());

    addPasskey(alice, "Laptop", "dhis.example.org");
    UserDetails details = userService.createUserDetails(alice);
    assertTrue(details.hasPasskeys());
    assertTrue(new DhisOidcUser(details, Map.of("sub", "alice"), "sub", null).hasPasskeys());
  }

  @Test
  void testReplicaHasNoPasskeys() {
    addPasskey(alice, "Laptop", "dhis.example.org");

    assertStatus(
        HttpStatus.CREATED,
        POST(
            "/users/" + alice.getUid() + "/replica",
            "{'username':'replica','password':'Saf€sEcre1'}"));

    User replica = userService.getUserByUsername("replica");
    assertEquals(0, GET(passkeysOf(replica)).content().size());
    assertFalse(userService.createUserDetails(replica).hasPasskeys());
    assertEquals(1, GET(passkeysOf(alice)).content().size());
  }

  @Test
  @DisplayName("Passkeys are not metadata, so they are not exported or synchronized")
  void testNotExported() {
    String uid = addPasskey(alice, "Laptop of Alice", "dhis.example.org");

    String metadata = GET("/metadata").content().toString();
    String user = GET("/users/" + alice.getUid() + "?fields=:all").content().toString();
    String schemas = GET("/schemas?fields=klass").content().toString();

    assertTrue(metadata.contains(alice.getUid()));
    for (String response : List.of(metadata, user)) {
      assertFalse(response.contains(uid));
      assertFalse(response.contains("Laptop of Alice"));
    }
    assertTrue(schemas.contains(User.class.getName()));
    assertFalse(schemas.contains(WebAuthnCredential.class.getName()));
  }

  private static int difference(String property, JsonObject before, JsonObject after) {
    return after.getNumber(property).intValue() - before.getNumber(property).intValue();
  }

  private List<String> auditedUsers(String status) {
    JsonList<JsonObject> users =
        GET("/users/twoFactor?status=" + status).content().getList("users", JsonObject.class);
    users.forEach(
        user ->
            assertEquals(status.equals("ENABLED"), user.getBoolean("hasPasskeys").booleanValue()));
    return users.toList(user -> user.getString("username").string());
  }

  private String assertEmail(String text) {
    List<OutboundMessage> messages = emailMessageSender.getMessagesByEmail("alice@example.org");
    assertEquals(1, messages.size());
    assertTrue(messages.get(0).getText().contains(text), messages.get(0).getText());
    assertTrue(messages.get(0).getSubject().startsWith("Your passkeys were changed for "));
    return messages.get(0).getText();
  }

  private void signInAlice() {
    sessionRegistry.registerNewSession("session-of-alice", userService.createUserDetails(alice));
  }

  private static String passkeysOf(User user) {
    return "/users/" + user.getUid() + "/passkeys";
  }

  private String addPasskey(User user, String label, String rpId) {
    WebAuthnCredential credential = new WebAuthnCredential();
    credential.setUid(CodeGenerator.generateUid());
    credential.setUserId(user.getId());
    credential.setCredentialId(CodeGenerator.generateSecureRandomBytes(32));
    credential.setPublicKeyCose(new byte[] {1});
    credential.setAttestationObject(new byte[] {1});
    credential.setUvInitialized(true);
    credential.setRpId(rpId);
    credential.setLabel(label);
    credential.setCreated(new Date());
    credentialStore.save(credential);
    manager.flush();
    return credential.getUid();
  }
}
