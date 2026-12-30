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
package org.hisp.dhis.security.passkey;

import static org.hisp.dhis.security.twofa.TwoFactorAuthService.TWO_FACTOR_AUTH_REQUIRED_RESTRICTION_NAME;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.springframework.security.core.authority.FactorGrantedAuthority.BEARER_AUTHORITY;
import static org.springframework.security.core.authority.FactorGrantedAuthority.PASSWORD_AUTHORITY;
import static org.springframework.security.core.authority.FactorGrantedAuthority.WEBAUTHN_AUTHORITY;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.stream.Stream;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.hisp.dhis.cache.Cache;
import org.hisp.dhis.cache.CacheProvider;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.feedback.ErrorCode;
import org.hisp.dhis.feedback.FeedbackException;
import org.hisp.dhis.feedback.ForbiddenException;
import org.hisp.dhis.feedback.NotFoundException;
import org.hisp.dhis.jsontree.JsonMixed;
import org.hisp.dhis.jsontree.JsonObject;
import org.hisp.dhis.security.Authorities;
import org.hisp.dhis.security.ForwardedIpAwareWebAuthenticationDetails;
import org.hisp.dhis.security.apikey.ApiTokenAuthenticationToken;
import org.hisp.dhis.security.basic.HttpBasicWebAuthenticationDetails;
import org.hisp.dhis.security.passkey.PasskeyChallenge.Ceremony;
import org.hisp.dhis.security.twofa.TwoFactorType;
import org.hisp.dhis.setting.SystemSettings;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.hisp.dhis.test.cache.TestCache;
import org.hisp.dhis.test.config.TestDhisConfigurationProvider;
import org.hisp.dhis.test.passkey.PasskeyEmulator;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.hisp.dhis.user.UserRole;
import org.hisp.dhis.user.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.webauthn.api.Bytes;

/**
 * Runs the real ceremonies against an emulated browser and authenticator.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@ExtendWith(MockitoExtension.class)
class DefaultPasskeyServiceTest {

  private static final String ORIGIN = "https://dhis.example.org";

  @Mock private UserService userService;
  @Mock private SystemSettingsProvider settingsProvider;
  @Mock private CacheProvider cacheProvider;
  @Mock private PasskeyNotifier notifier;

  private final Properties properties = new Properties();
  private final Cache<Object> challenges = new TestCache<>();
  private final InMemoryWebAuthnCredentialStore store = new InMemoryWebAuthnCredentialStore();
  private final Map<Long, User> users = new HashMap<>();
  private final PasskeyEmulator browser = new PasskeyEmulator(ORIGIN);

  private PasskeyService service;
  private User alice;
  private User bob;

  @BeforeEach
  void setUp() {
    properties.setProperty(ConfigurationKey.PASSKEYS_ENABLED.getKey(), "on");
    properties.setProperty(ConfigurationKey.SERVER_BASE_URL.getKey(), ORIGIN);
    alice = addUser(1, "alice");
    bob = addUser(2, "bob");
    lenient().when(settingsProvider.getCurrentSettings()).thenReturn(SystemSettings.of(Map.of()));
    lenient().when(cacheProvider.createWebauthnChallengeCache()).thenReturn(challenges);
    lenient().when(userService.getUser(anyLong())).then(i -> users.get(i.<Long>getArgument(0)));
    lenient()
        .when(userService.getUser(anyString()))
        .then(i -> findUser(user -> user.getUid().equals(i.getArgument(0))));
    lenient()
        .when(userService.getUserByUsername(anyString()))
        .then(i -> findUser(user -> user.getUsername().equals(i.getArgument(0))));
    service = createService();
  }

  @Nested
  class Registration {

    @Test
    void optionsAskForVerifiedDiscoverableCredential() throws Exception {
      Passkey first = register(alice, "Laptop");

      JsonObject options = JsonMixed.of(service.startRegistration(signedIn(alice)));

      JsonObject selection = options.getObject("authenticatorSelection");
      byte[] handle =
          Base64.getUrlDecoder().decode(options.getObject("user").getString("id").string());
      byte[] credentialId = store.getByUid(1, first.id()).getCredentialId();
      assertAll(
          () -> assertEquals("required", selection.getString("residentKey").string()),
          () -> assertEquals("required", selection.getString("userVerification").string()),
          () -> assertEquals("none", options.getString("attestation").string()),
          () -> assertEquals("dhis.example.org", options.getObject("rp").getString("id").string()),
          () -> assertEquals("DHIS 2", options.getObject("rp").getString("name").string()),
          () -> assertEquals("alice", options.getObject("user").getString("name").string()),
          () ->
              assertEquals(
                  "Alice Tester", options.getObject("user").getString("displayName").string()),
          () -> assertEquals(32, handle.length, "random handle, not the uid or username"),
          () -> assertEquals(300_000, options.getNumber("timeout").intValue()),
          () -> assertEquals(1, options.getArray("excludeCredentials").size()),
          () ->
              assertEquals(
                  new Bytes(credentialId).toBase64UrlString(),
                  options.getArray("excludeCredentials").getObject(0).getString("id").string()));
    }

    @Test
    void relyingPartyNameCanBeConfigured() throws Exception {
      properties.setProperty(ConfigurationKey.PASSKEYS_RP_NAME.getKey(), "HMIS");
      service = createService();

      JsonObject options = JsonMixed.of(service.startRegistration(signedIn(alice)));

      assertEquals("HMIS", options.getObject("rp").getString("name").string());
    }

    @Test
    void storesPasskey() throws Exception {
      Passkey passkey = register(alice, "  Laptop ");

      WebAuthnCredential stored = store.getByUid(1, passkey.id());
      assertAll(
          () -> assertEquals("Laptop", passkey.label()),
          () -> assertEquals(List.of("hybrid", "internal"), passkey.transports()),
          () -> assertEquals(PasskeyEmulator.AAGUID_VALUE, passkey.aaguid()),
          () -> assertTrue(passkey.backupEligible()),
          () -> assertTrue(passkey.backupState()),
          () -> assertTrue(passkey.usableOnThisServer()),
          () -> assertFalse(passkey.suspectedClone()),
          () -> assertNull(passkey.lastUsed()),
          () -> assertEquals("dhis.example.org", stored.getRpId()),
          () -> assertTrue(stored.isUvInitialized()),
          () -> assertEquals(List.of(passkey), service.getPasskeys(details(alice))),
          () -> assertEquals(List.of(), service.getPasskeys(details(bob))));
    }

    @ParameterizedTest
    @ValueSource(
        strings = {
          "https://evil.example.net",
          "http://dhis.example.org",
          "https://dhis.example.org:8443",
          "https://sub.dhis.example.org"
        })
    void refusesOtherOrigin(String origin) throws Exception {
      String options = service.startRegistration(signedIn(alice));

      assertRegistrationFails(browser.setOrigin(origin).create(options));
    }

    @Test
    void refusesOtherRelyingParty() throws Exception {
      String options = service.startRegistration(signedIn(alice));

      assertRegistrationFails(
          browser.create(options.replace("\"id\":\"dhis.example.org\"", "\"id\":\"example.org\"")));
    }

    @Test
    void refusesUnverifiedUser() throws Exception {
      String options = service.startRegistration(signedIn(alice));

      assertRegistrationFails(browser.setUserVerified(false).create(options));
    }

    @Test
    void refusesUsedChallenge() throws Exception {
      String options = service.startRegistration(signedIn(alice));
      service.finishRegistration(signedIn(alice), browser.create(options), "Laptop");

      String second = new PasskeyEmulator(ORIGIN).create(options);

      assertCode(
          ErrorCode.E3055,
          ConflictException.class,
          () -> service.finishRegistration(signedIn(alice), second, "Phone"));
      assertEquals(1, store.getCount());
    }

    @Test
    void refusesExpiredChallenge() throws Exception {
      String options = service.startRegistration(signedIn(alice));
      String challenge = JsonMixed.of(options).getString("challenge").string();
      challenges.put(
          challenge,
          new PasskeyChallenge(
              Ceremony.REGISTRATION,
              "dhis.example.org",
              1,
              Instant.now().minus(Duration.ofSeconds(301))));

      assertRegistrationFails(browser.create(options));
    }

    @Test
    void refusesChallengeOfOtherUser() throws Exception {
      String options = service.startRegistration(signedIn(bob));

      assertRegistrationFails(browser.create(options));
    }

    @Test
    void refusesChallengeOfOtherCeremony() throws Exception {
      register(alice, "Phone");
      String challenge =
          JsonMixed.of(service.startReauthentication(signedIn(alice)))
              .getString("challenge")
              .string();
      String options = service.startRegistration(signedIn(alice));
      String mixed =
          options.replace(JsonMixed.of(options).getString("challenge").string(), challenge);

      assertCode(
          ErrorCode.E3055,
          ConflictException.class,
          () ->
              service.finishRegistration(
                  signedIn(alice), new PasskeyEmulator(ORIGIN).create(mixed), "Laptop"));
    }

    @Test
    void refusesInventedChallenge() throws Exception {
      String options = service.startRegistration(signedIn(alice));
      challenges.invalidateAll();

      assertRegistrationFails(browser.create(options));
    }

    @Test
    void refusesCredentialOfOtherUser() throws Exception {
      String options = service.startRegistration(signedIn(alice));
      String credential = browser.create(options);
      service.finishRegistration(signedIn(alice), credential, "Laptop");
      // same credential with a challenge that is valid for bob
      challenges.put(
          JsonMixed.of(options).getString("challenge").string(),
          new PasskeyChallenge(Ceremony.REGISTRATION, "dhis.example.org", 2, Instant.now()));

      assertCode(
          ErrorCode.E3055,
          ConflictException.class,
          () -> service.finishRegistration(signedIn(bob), credential, "Laptop"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "null", "[]", "{}", "not json", "{\"rawId\":\"!\"}"})
    void refusesMalformedCredential(String credential) {
      assertRegistrationFails(credential);
    }

    @Test
    void labelMustBeUniqueForUserAndCanBeCorrected() throws Exception {
      register(alice, "Laptop");
      register(bob, "Laptop");
      String options = service.startRegistration(signedIn(alice));
      String credential = new PasskeyEmulator(ORIGIN).create(options);

      assertCode(
          ErrorCode.E3056,
          ConflictException.class,
          () -> service.finishRegistration(signedIn(alice), credential, " Laptop "));
      assertNotNull(service.finishRegistration(signedIn(alice), credential, "Phone"));
    }

    @ParameterizedTest
    @CsvSource({"'',E4000", "'   ',E4000", ",E4000"})
    void labelMustNotBeBlank(String label, ErrorCode expected) {
      assertCode(
          expected,
          BadRequestException.class,
          () -> service.finishRegistration(signedIn(alice), "{}", label));
    }

    @Test
    void labelMustNotBeTooLong() throws Exception {
      assertCode(
          ErrorCode.E4001,
          BadRequestException.class,
          () -> service.finishRegistration(signedIn(alice), "{}", "x".repeat(101)));
      assertEquals("x".repeat(100), register(alice, " " + "x".repeat(100)).label());
    }

    @Test
    void numberOfPasskeysIsLimited() throws Exception {
      properties.setProperty(ConfigurationKey.PASSKEYS_MAX_PER_USER.getKey(), "2");
      service = createService();
      register(alice, "1");
      String options = service.startRegistration(signedIn(alice));
      register(alice, "2");

      assertCode(
          ErrorCode.E3057,
          ConflictException.class,
          () -> service.startRegistration(signedIn(alice)));
      String third = new PasskeyEmulator(ORIGIN).create(options);
      assertCode(
          ErrorCode.E3057,
          ConflictException.class,
          () -> service.finishRegistration(signedIn(alice), third, "3"));
      assertNotNull(service.startRegistration(signedIn(bob)));
    }

    private void assertRegistrationFails(String credential) {
      assertCode(
          ErrorCode.E3055,
          ConflictException.class,
          () -> service.finishRegistration(signedIn(alice), credential, "Laptop"));
      assertEquals(0, store.getCount());
    }
  }

  @Nested
  class Reauthentication {

    @Test
    void renewsPasskeyFactor() throws Exception {
      register(alice, "Laptop");
      Authentication old = signedIn(alice, PASSWORD_AUTHORITY, Duration.ofHours(1));
      assertCode(ErrorCode.E3054, ForbiddenException.class, () -> service.startRegistration(old));

      Authentication renewed =
          service.finishReauthentication(old, browser.get(service.startReauthentication(old)));

      assertNotNull(service.startRegistration(renewed));
      assertEquals(old.getPrincipal(), renewed.getPrincipal());
      assertEquals(old.getClass(), renewed.getClass());
      assertTrue(renewed.getAuthorities().containsAll(old.getAuthorities()));
      assertNotNull(service.getPasskeys(details(alice)).get(0).lastUsed());
    }

    @Test
    void optionsAskForVerifiedPasskeyOfTheUser() throws Exception {
      Passkey passkey = register(alice, "Laptop");
      register(bob, "Laptop");

      JsonObject options = JsonMixed.of(service.startReauthentication(signedIn(alice)));

      byte[] credentialId = store.getByUid(1, passkey.id()).getCredentialId();
      assertEquals("required", options.getString("userVerification").string());
      assertEquals("dhis.example.org", options.getString("rpId").string());
      assertEquals(
          List.of(new Bytes(credentialId).toBase64UrlString()),
          options
              .getList("allowCredentials", JsonObject.class)
              .toList(c -> c.getString("id").string()));
    }

    @Test
    void refusesPasskeyOfOtherUser() throws Exception {
      register(alice, "Laptop");
      PasskeyEmulator browserOfBob = new PasskeyEmulator(ORIGIN);
      service.finishRegistration(
          signedIn(bob), browserOfBob.create(service.startRegistration(signedIn(bob))), "Laptop");
      String challenge = challengeOf(service.startReauthentication(signedIn(alice)));

      String assertion = browserOfBob.get(requestOptions(challenge));

      assertReauthenticationFails(assertion);
    }

    @Test
    void refusesUserHandleOfOtherUser() throws Exception {
      register(alice, "Laptop");
      register(bob, "Laptop");
      String options = service.startReauthentication(signedIn(alice));

      assertReauthenticationFails(
          browser.setFakeUserHandle(store.getUserEntity(2).getUserHandle()).get(options));
    }

    @Test
    void refusesOtherOrigin() throws Exception {
      register(alice, "Laptop");
      String options = service.startReauthentication(signedIn(alice));

      assertReauthenticationFails(browser.setOrigin("https://example.org").get(options));
    }

    @Test
    void refusesUnverifiedUser() throws Exception {
      register(alice, "Laptop");
      String options = service.startReauthentication(signedIn(alice));

      assertReauthenticationFails(browser.setUserVerified(false).get(options));
    }

    @Test
    void refusesUsedChallenge() throws Exception {
      register(alice, "Laptop");
      String assertion = browser.get(service.startReauthentication(signedIn(alice)));
      service.finishReauthentication(signedIn(alice), assertion);

      assertReauthenticationFails(assertion);
    }

    @Test
    void refusesWrongSignature() throws Exception {
      Passkey passkey = register(alice, "Laptop");
      String assertion = browser.get(service.startReauthentication(signedIn(alice)));
      String signature =
          JsonMixed.of(assertion).getObject("response").getString("signature").string();
      char other = signature.charAt(20) == 'A' ? 'B' : 'A';

      assertReauthenticationFails(
          assertion.replace(
              signature, signature.substring(0, 20) + other + signature.substring(21)));
      assertFalse(store.getByUid(1, passkey.id()).isSuspectedClone());
    }

    @Test
    @DisplayName("A passkey registered before the domain name changed does not work")
    void refusesPasskeyOfOtherRelyingParty() throws Exception {
      Passkey passkey = register(alice, "Laptop");
      String options = service.startReauthentication(signedIn(alice));
      store.getByUid(1, passkey.id()).setRpId("old.example.org");

      assertReauthenticationFails(browser.get(options));
      assertFalse(service.getPasskeys(details(alice)).get(0).usableOnThisServer());
      assertEquals(
          0,
          JsonMixed.of(service.startReauthentication(signedIn(alice)))
              .getArray("allowCredentials")
              .size());
    }

    @Test
    @DisplayName("Counter is compared with the last use, not only with the registration")
    void refusesDecreasingCounter() throws Exception {
      browser.setSignatureCount(1);
      Passkey passkey = register(alice, "Security key");
      reauthenticate(10);
      WebAuthnCredential stored = store.getByUid(1, passkey.id());
      assertEquals(10, stored.getSignatureCount());
      Date lastUsed = stored.getLastUsed();

      String assertion =
          browser.setSignatureCount(5).get(service.startReauthentication(signedIn(alice)));

      assertReauthenticationFails(assertion);
      assertTrue(service.getPasskeys(details(alice)).get(0).suspectedClone());
      assertEquals(10, stored.getSignatureCount());
      assertEquals(lastUsed, stored.getLastUsed());
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 7, 10})
    @DisplayName("Counter that is not above the one at registration is refused as well")
    void refusesCounterNotAboveRegistration(int count) throws Exception {
      browser.setSignatureCount(10);
      Passkey passkey = register(alice, "Security key");

      String assertion =
          browser.setSignatureCount(count).get(service.startReauthentication(signedIn(alice)));

      assertReauthenticationFails(assertion);
      assertTrue(store.getByUid(1, passkey.id()).isSuspectedClone());
      assertEquals(10, store.getByUid(1, passkey.id()).getSignatureCount());
    }

    @Test
    @DisplayName("Synchronized passkeys always have counter zero")
    void acceptsCounterThatStaysZero() throws Exception {
      Passkey passkey = register(alice, "Phone");
      reauthenticate(0);
      reauthenticate(0);

      assertFalse(store.getByUid(1, passkey.id()).isSuspectedClone());
    }

    @Test
    void acceptsCounterAboveSignedIntegers() throws Exception {
      Passkey passkey = register(alice, "Security key");
      reauthenticate(Integer.MAX_VALUE);
      reauthenticate(Integer.MIN_VALUE);

      assertEquals(2_147_483_648L, store.getByUid(1, passkey.id()).getSignatureCount());
    }

    @Test
    void updatesBackupState() throws Exception {
      browser.setBackedUp(false);
      register(alice, "Phone");
      assertFalse(service.getPasskeys(details(alice)).get(0).backupState());

      browser.setBackedUp(true);
      reauthenticate(0);

      assertTrue(service.getPasskeys(details(alice)).get(0).backupState());
    }

    @Test
    void passwordRenewsPasswordFactor() throws Exception {
      Authentication old = signedIn(alice, PASSWORD_AUTHORITY, Duration.ofHours(1));

      assertNotNull(service.startRegistration(service.finishPasswordReauthentication(old)));
    }

    private void reauthenticate(int signatureCount) throws Exception {
      browser.setSignatureCount(signatureCount);
      service.finishReauthentication(
          signedIn(alice), browser.get(service.startReauthentication(signedIn(alice))));
    }

    private void assertReauthenticationFails(String assertion) {
      assertCode(
          ErrorCode.E3060,
          ForbiddenException.class,
          () -> service.finishReauthentication(signedIn(alice), assertion));
    }
  }

  @Nested
  class Management {

    @Test
    void renamesPasskey() throws Exception {
      Passkey laptop = register(alice, "Laptop");
      register(alice, "Phone");

      service.renamePasskey(signedIn(alice), laptop.id(), " Work laptop ");
      service.renamePasskey(signedIn(alice), laptop.id(), "Work laptop");

      assertEquals("Work laptop", store.getByUid(1, laptop.id()).getLabel());
      assertCode(
          ErrorCode.E3056,
          ConflictException.class,
          () -> service.renamePasskey(signedIn(alice), laptop.id(), "Phone"));
      assertCode(
          ErrorCode.E4000,
          BadRequestException.class,
          () -> service.renamePasskey(signedIn(alice), laptop.id(), " "));
    }

    @Test
    void passkeyOfOtherUserIsNotFound() throws Exception {
      UID passkey = register(bob, "Laptop").id();

      assertThrows(
          NotFoundException.class, () -> service.renamePasskey(signedIn(alice), passkey, "Mine"));
      assertThrows(NotFoundException.class, () -> service.deletePasskey(signedIn(alice), passkey));
      assertEquals("Laptop", store.getByUid(2, passkey).getLabel());
    }

    @Test
    void unrestrictedUserCanDeleteLastPasskey() throws Exception {
      service.deletePasskey(signedIn(alice), register(alice, "Laptop").id());

      assertEquals(0, store.getCount());
    }

    @Test
    void userWhoNeedsPasskeyCanNotDeleteTheLastOne() throws Exception {
      Passkey laptop = register(alice, "Laptop");
      Passkey phone = register(alice, "Phone");
      requireTwoFactors(alice);

      service.deletePasskey(signedInWithPasskey(alice), laptop.id());

      assertCode(
          ErrorCode.E3059,
          ConflictException.class,
          () -> service.deletePasskey(signedInWithPasskey(alice), phone.id()));
      assertEquals(1, store.getCount());
    }

    @ParameterizedTest
    @CsvSource({"TOTP_ENABLED,true", "EMAIL_ENABLED,true", "ENROLLING_TOTP,false"})
    void otherSecondFactorAllowsToDeleteTheLastOne(TwoFactorType type, boolean allowed)
        throws Throwable {
      Passkey laptop = register(alice, "Laptop");
      requireTwoFactors(alice);
      alice.setTwoFactorType(type);

      Executable delete = () -> service.deletePasskey(signedInWithPasskey(alice), laptop.id());

      if (allowed) {
        delete.execute();
      } else {
        assertCode(ErrorCode.E3059, ConflictException.class, delete);
      }
      assertEquals(allowed ? 0 : 1, store.getCount());
    }

    @Test
    @DisplayName("Passkeys of another relying party neither count nor are protected")
    void unusablePasskeysDoNotCount() throws Exception {
      Passkey old = register(alice, "Old");
      Passkey usable = register(alice, "New");
      store.getByUid(1, old.id()).setRpId("old.example.org");
      requireTwoFactors(alice);

      assertCode(
          ErrorCode.E3059,
          ConflictException.class,
          () -> service.deletePasskey(signedInWithPasskey(alice), usable.id()));
      service.deletePasskey(signedInWithPasskey(alice), old.id());
      assertEquals(1, store.getCount());
    }
  }

  @Nested
  class Access {

    @Test
    void nothingIsFoundWhenDisabled() throws Exception {
      Passkey passkey = register(alice, "Laptop");
      properties.setProperty(ConfigurationKey.PASSKEYS_ENABLED.getKey(), "off");
      service = createService();

      for (Executable call : allCalls(signedIn(alice), passkey.id())) {
        assertThrows(NotFoundException.class, call);
      }
      assertThrows(NotFoundException.class, () -> service.getPasskeys(details(alice)));
    }

    @Test
    void externalUsersAreRefused() {
      alice.setExternalAuth(true);

      for (Executable call : allCalls(signedIn(alice), UID.generate())) {
        assertCode(ErrorCode.E3058, ConflictException.class, call);
      }
    }

    static Stream<String> notInteractive() {
      return Stream.of("basic", "token", "jwt", "anonymous", "noFactor", "impersonated", "other");
    }

    @ParameterizedTest
    @MethodSource("notInteractive")
    void onlyInteractiveSessionsAreAccepted(String kind) {
      UserDetails user = details(alice);
      List<GrantedAuthority> password = List.of(factor(PASSWORD_AUTHORITY, Duration.ZERO));
      Authentication authentication =
          switch (kind) {
            case "basic" -> {
              var basic = UsernamePasswordAuthenticationToken.authenticated(user, null, password);
              basic.setDetails(new HttpBasicWebAuthenticationDetails(new MockHttpServletRequest()));
              yield basic;
            }
            case "token" -> new ApiTokenAuthenticationToken(null, user);
            case "jwt" ->
                new JwtAuthenticationToken(
                    Jwt.withTokenValue("t").header("alg", "none").claim("sub", "alice").build(),
                    List.of(factor(BEARER_AUTHORITY, Duration.ZERO)));
            case "anonymous" ->
                new AnonymousAuthenticationToken(
                    "key", "anonymous", List.of(new SimpleGrantedAuthority("ANONYMOUS")));
            case "noFactor" ->
                UsernamePasswordAuthenticationToken.authenticated(user, null, List.of());
            case "other" ->
                UsernamePasswordAuthenticationToken.authenticated("alice", "", password);
            case "impersonated" ->
                UsernamePasswordAuthenticationToken.authenticated(
                    user,
                    null,
                    List.of(
                        factor(PASSWORD_AUTHORITY, Duration.ZERO),
                        new SimpleGrantedAuthority(
                            Authorities.F_PREVIOUS_IMPERSONATOR_AUTHORITY.name())));
            default -> throw new IllegalArgumentException(kind);
          };

      for (Executable call : allCalls(authentication, UID.generate())) {
        assertCode(ErrorCode.E1006, ForbiddenException.class, call);
      }
    }

    @ParameterizedTest
    @CsvSource({
      "PASSWORD,    290, true",
      "PASSWORD,    310, false",
      "WEBAUTHN,    290, true",
      "WEBAUTHN,    310, false",
      "OTT,         0,   false"
    })
    void changesNeedRecentSignIn(String factor, long secondsAgo, boolean allowed) throws Exception {
      UID passkey = register(alice, "Laptop").id();
      List<GrantedAuthority> authorities = new ArrayList<>();
      authorities.add(factor(PASSWORD_AUTHORITY, Duration.ofHours(2)));
      authorities.add(factor("FACTOR_" + factor, Duration.ofSeconds(secondsAgo)));
      Authentication current =
          UsernamePasswordAuthenticationToken.authenticated(details(alice), null, authorities);

      for (Executable change : changes(current, passkey)) {
        if (allowed) {
          assertNotStepUp(change);
        } else {
          assertCode(ErrorCode.E3054, ForbiddenException.class, change);
        }
      }
    }

    @ParameterizedTest
    @CsvSource({
      // required, second factor, sign in with, accepted
      "false, NOT_ENABLED,   PASSWORD, true",
      "false, TOTP_ENABLED,  PASSWORD, true",
      "true,  TOTP_ENABLED,  PASSWORD, true",
      "true,  EMAIL_ENABLED, PASSWORD, true",
      "true,  NOT_ENABLED,   PASSWORD, false",
      "true,  NOT_ENABLED,   WEBAUTHN, true",
      "true,  TOTP_ENABLED,  WEBAUTHN, true"
    })
    @DisplayName("Confirming the identity needs what signing in needs")
    void stepUpFollowsSignInPolicy(
        boolean required, TwoFactorType type, String factor, boolean accepted) {
      if (required) requireTwoFactors(alice);
      alice.setTwoFactorType(type);
      Authentication current = signedIn(alice, "FACTOR_" + factor, Duration.ZERO);

      if (accepted) {
        assertNotStepUp(() -> service.startRegistration(current));
      } else {
        assertCode(
            ErrorCode.E3054, ForbiddenException.class, () -> service.startRegistration(current));
        assertCode(
            ErrorCode.E3061,
            ForbiddenException.class,
            () -> service.checkPasswordReauthentication(current));
        assertCode(
            ErrorCode.E3061,
            ForbiddenException.class,
            () -> service.finishPasswordReauthentication(current));
      }
    }

    private List<Executable> changes(Authentication current, UID passkey) {
      return List.of(
          () -> service.startRegistration(current),
          () -> service.finishRegistration(current, "{}", "Other"),
          () -> service.renamePasskey(current, passkey, "Other"),
          () -> service.deletePasskey(current, passkey));
    }

    private List<Executable> allCalls(Authentication current, UID passkey) {
      List<Executable> calls = new ArrayList<>(changes(current, passkey));
      calls.add(() -> service.startReauthentication(current));
      calls.add(() -> service.finishReauthentication(current, "{}"));
      calls.add(() -> service.checkPasswordReauthentication(current));
      calls.add(() -> service.finishPasswordReauthentication(current));
      return calls;
    }

    private static void assertNotStepUp(Executable call) {
      try {
        call.execute();
      } catch (Throwable ex) {
        assertEquals(ErrorCode.E3055, ((FeedbackException) ex).getCode());
      }
    }
  }

  @Nested
  class Admin {

    @BeforeEach
    void allowAdmin() {
      lenient()
          .when(userService.canCurrentUserCanModify(any(), any(), any()))
          .then(i -> i.<UserDetails>getArgument(0).getUsername().equals("alice"));
    }

    @Test
    void listsPasskeysOfOtherUser() throws Exception {
      Passkey passkey = register(bob, "Laptop");

      assertEquals(List.of(passkey), service.getPasskeys(details(alice), uid(bob)));
      assertThrows(
          NotFoundException.class, () -> service.getPasskeys(details(alice), UID.generate()));
      assertThrows(ForbiddenException.class, () -> service.getPasskeys(details(bob), uid(alice)));
    }

    @Test
    void resetsAllPasskeysAndEndsSessions() throws Exception {
      register(bob, "Laptop");
      register(bob, "Phone");
      register(alice, "Laptop");

      service.resetPasskeys(details(alice), uid(bob));

      assertEquals(0, store.getByUser(2).size());
      assertEquals(1, store.getByUser(1).size());
      verify(userService).invalidateUserSessions("bob");
      verify(notifier).notifyUser(bob, PasskeyNotifier.Change.RESET);
    }

    @Test
    void resetsOnePasskeyAndEndsSessions() throws Exception {
      Passkey laptop = register(bob, "Laptop");
      Passkey phone = register(bob, "Phone");
      Passkey own = register(alice, "Laptop");

      service.resetPasskey(details(alice), uid(bob), laptop.id());

      assertEquals(List.of(phone), service.getPasskeys(details(bob)));
      verify(userService).invalidateUserSessions("bob");
      verify(notifier).notifyUser(bob, PasskeyNotifier.Change.RESET);
      assertThrows(
          NotFoundException.class, () -> service.resetPasskey(details(alice), uid(bob), own.id()));
    }

    @Test
    @DisplayName("The last passkey of a user who needs one can be reset, for lost devices")
    void resetsLastPasskeyOfRestrictedUser() throws Exception {
      register(bob, "Laptop");
      requireTwoFactors(bob);

      service.resetPasskeys(details(alice), uid(bob));

      assertEquals(0, store.getCount());
    }

    @Test
    void nothingHappensWithoutPasskeys() throws Exception {
      service.resetPasskeys(details(alice), uid(bob));

      verify(userService, never()).invalidateUserSessions(any());
      verify(notifier, never()).notifyUser(any(), any());
    }

    @Test
    void refusesOwnPasskeysAndUsersThatCanNotBeModified() throws Exception {
      UID passkeyOfAlice = register(alice, "Laptop").id();

      for (User admin : List.of(alice, bob)) {
        assertThrows(
            ForbiddenException.class, () -> service.resetPasskeys(details(admin), uid(alice)));
        assertThrows(
            ForbiddenException.class,
            () -> service.resetPasskey(details(admin), uid(alice), passkeyOfAlice));
      }
      assertEquals(1, store.getCount());
      verify(userService, never()).invalidateUserSessions(any());
    }

    @Test
    void nothingIsFoundWhenDisabled() {
      properties.setProperty(ConfigurationKey.PASSKEYS_ENABLED.getKey(), "off");
      service = createService();

      assertThrows(NotFoundException.class, () -> service.getPasskeys(details(alice), uid(bob)));
      assertThrows(NotFoundException.class, () -> service.resetPasskeys(details(alice), uid(bob)));
      assertThrows(
          NotFoundException.class,
          () -> service.resetPasskey(details(alice), uid(bob), UID.generate()));
    }

    private static UID uid(User user) {
      return UID.of(user.getUid());
    }
  }

  @Test
  void userIsNotifiedOfAddedAndRemovedPasskeys() throws Exception {
    Passkey passkey = register(alice, "Laptop");
    verify(notifier).notifyUser(alice, PasskeyNotifier.Change.ADDED);

    assertThrows(
        ConflictException.class, () -> service.finishRegistration(signedIn(alice), "{}", "Phone"));
    service.renamePasskey(signedIn(alice), passkey.id(), "Work");
    verifyNoMoreInteractions(notifier);

    service.deletePasskey(signedIn(alice), passkey.id());
    verify(notifier).notifyUser(alice, PasskeyNotifier.Change.REMOVED);
  }

  @Nested
  class AuditLog {

    private final List<String> lines = new ArrayList<>();
    private final Logger logger = (Logger) LogManager.getLogger(PasskeyAuditLog.class);
    private final AbstractAppender appender =
        new AbstractAppender("passkeys", null, null, true, Property.EMPTY_ARRAY) {
          @Override
          public void append(LogEvent event) {
            lines.add(event.getMessage().getFormattedMessage());
          }
        };

    @BeforeEach
    void setUp() {
      appender.start();
      logger.addAppender(appender);
      logger.setLevel(Level.INFO);
      lenient().when(userService.canCurrentUserCanModify(any(), any(), any())).thenReturn(true);
    }

    @AfterEach
    void tearDown() {
      logger.removeAppender(appender);
      appender.stop();
      SecurityContextHolder.clearContext();
    }

    @Test
    void logsChangesByOwner() throws Exception {
      signInFrom("10.0.0.7");
      String uid = register(alice, "Laptop\nAuthentication event").id().getValue();
      service.renamePasskey(signedIn(alice), UID.of(uid), "Work");
      service.renamePasskey(signedIn(alice), UID.of(uid), "Work");
      service.deletePasskey(signedIn(alice), UID.of(uid));

      String details = "; username: alice; passkey: " + uid + "; ip: 10.0.0.7";
      assertEquals(
          List.of(
              "Authentication event: PasskeyRegistered" + details,
              "Authentication event: PasskeyRenamed" + details,
              "Authentication event: PasskeyDeleted" + details),
          lines);
    }

    @Test
    void logsEachPasskeyResetByAdmin() throws Exception {
      Passkey laptop = register(bob, "Laptop");
      Passkey phone = register(bob, "Phone");
      Passkey key = register(bob, "Security key");
      lines.clear();

      service.resetPasskey(details(alice), UID.of(bob.getUid()), key.id());
      service.resetPasskeys(details(alice), UID.of(bob.getUid()));

      assertEquals(
          Stream.of(key, laptop, phone)
              .map(
                  passkey ->
                      "Authentication event: PasskeyReset; username: bob; passkey: "
                          + passkey.id()
                          + "; admin: alice")
              .toList(),
          lines);
    }

    @Test
    void logsCounterAnomalyAndFailures() throws Exception {
      String options = service.startRegistration(signedIn(alice));
      String forged = browser.setOrigin("https://evil.example.net").create(options);
      assertThrows(
          ConflictException.class,
          () -> service.finishRegistration(signedIn(alice), forged, "Laptop"));
      assertEquals(1, lines.size());
      assertTrue(
          lines
              .get(0)
              .startsWith(
                  "Authentication event: PasskeyRegistrationFailed; username: alice; exception: "),
          lines.get(0));

      browser.setOrigin(ORIGIN).setSignatureCount(9);
      Passkey passkey = register(alice, "Security key");
      lines.clear();
      String assertion =
          browser.setSignatureCount(3).get(service.startReauthentication(signedIn(alice)));
      assertThrows(
          ForbiddenException.class,
          () -> service.finishReauthentication(signedIn(alice), assertion));

      assertEquals(
          List.of(
              "Authentication event: PasskeyCounterAnomaly; username: alice; passkey: "
                  + passkey.id()
                  + "; counter: 3; last counter: 9",
              "Authentication event: PasskeyReauthenticationFailed; username: alice;"
                  + " exception: signature counter did not increase"),
          lines);
    }

    @Test
    @DisplayName("Client data in an exception message or header can not start a new log line")
    void removesLineBreaks() {
      signInFrom("10.0.0.7\r\nforged");

      PasskeyAuditLog.log(
          PasskeyAuditLog.Event.PASSKEY_REGISTRATION_FAILED, alice, "exception: bad\nforged");

      assertEquals(
          List.of(
              "Authentication event: PasskeyRegistrationFailed; username: alice;"
                  + " exception: badforged; ip: 10.0.0.7forged"),
          lines);
    }

    private void signInFrom(String ip) {
      UsernamePasswordAuthenticationToken authentication =
          UsernamePasswordAuthenticationToken.authenticated("alice", null, List.of());
      authentication.setDetails(
          new ForwardedIpAwareWebAuthenticationDetails("127.0.0.1", null, ip));
      SecurityContextHolder.getContext().setAuthentication(authentication);
    }
  }

  private PasskeyService createService() {
    PasskeyRelyingPartyConfig relyingParty =
        new PasskeyRelyingPartyConfig(new TestDhisConfigurationProvider(properties));
    PasskeyCeremonies ceremonies =
        new PasskeyCeremonies(
            relyingParty,
            new PasskeyChallengeStore(cacheProvider),
            store,
            new DhisPublicKeyCredentialUserEntityRepository(store, userService),
            new DhisUserCredentialRepository(store, relyingParty),
            settingsProvider);
    return new DefaultPasskeyService(
        relyingParty,
        new PasskeyStepUpPolicy(relyingParty),
        ceremonies,
        store,
        userService,
        notifier);
  }

  /** The first passkey is kept in the shared browser, later ones in browsers of their own. */
  private Passkey register(User user, String label) throws Exception {
    PasskeyEmulator emulator =
        user == alice && store.getByUser(1).isEmpty() ? browser : new PasskeyEmulator(ORIGIN);
    Authentication current =
        PasskeyStepUpPolicy.isPasskeyRequired(user) ? signedInWithPasskey(user) : signedIn(user);
    String options = service.startRegistration(current);
    return service.finishRegistration(current, emulator.create(options), label);
  }

  private static String challengeOf(String options) {
    return JsonMixed.of(options).getString("challenge").string();
  }

  private static String requestOptions(String challenge) {
    return """
        {"challenge":"%s","rpId":"dhis.example.org","userVerification":"required"}"""
        .formatted(challenge);
  }

  private static <T extends FeedbackException> void assertCode(
      ErrorCode expected, Class<T> type, Executable call) {
    assertEquals(expected, assertThrows(type, call).getCode());
  }

  private static Authentication signedIn(User user) {
    return signedIn(user, PASSWORD_AUTHORITY, Duration.ZERO);
  }

  private static Authentication signedInWithPasskey(User user) {
    return signedIn(user, WEBAUTHN_AUTHORITY, Duration.ZERO);
  }

  private static Authentication signedIn(User user, String factor, Duration ago) {
    return UsernamePasswordAuthenticationToken.authenticated(
        details(user), null, List.of(factor(factor, ago)));
  }

  private static GrantedAuthority factor(String factor, Duration ago) {
    return FactorGrantedAuthority.withAuthority(factor).issuedAt(Instant.now().minus(ago)).build();
  }

  private static UserDetails details(User user) {
    return UserDetails.fromUserDontLoadOrgUnits(user);
  }

  private static void requireTwoFactors(User user) {
    UserRole role = new UserRole();
    role.setRestrictions(Set.of(TWO_FACTOR_AUTH_REQUIRED_RESTRICTION_NAME));
    user.setUserRoles(Set.of(role));
  }

  private User addUser(long id, String username) {
    User user = new User();
    user.setId(id);
    user.setUid(CodeGenerator.generateUid());
    user.setUsername(username);
    user.setFirstName(username.substring(0, 1).toUpperCase() + username.substring(1));
    user.setSurname("Tester");
    users.put(id, user);
    return user;
  }

  private User findUser(java.util.function.Predicate<User> filter) {
    return users.values().stream().filter(filter).findFirst().orElse(null);
  }
}
