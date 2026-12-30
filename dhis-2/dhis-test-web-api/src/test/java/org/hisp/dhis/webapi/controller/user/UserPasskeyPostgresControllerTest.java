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

import java.util.List;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.jsontree.JsonMixed;
import org.hisp.dhis.test.config.PostgresTestConfigOverride;
import org.hisp.dhis.test.passkey.PasskeyEmulator;
import org.hisp.dhis.test.webapi.PostgresControllerIntegrationTestBase;
import org.hisp.dhis.user.User;
import org.hisp.dhis.user.UserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests that passkeys stay with the user they belong to, on the tables the migration creates.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Transactional
@ContextConfiguration(classes = UserPasskeyPostgresControllerTest.Config.class)
class UserPasskeyPostgresControllerTest extends PostgresControllerIntegrationTestBase {

  static class Config {
    @Bean
    public PostgresTestConfigOverride postgresTestConfigOverride() {
      PostgresTestConfigOverride override = new PostgresTestConfigOverride();
      override.put(ConfigurationKey.PASSKEYS_ENABLED.getKey(), "on");
      override.put(ConfigurationKey.SERVER_BASE_URL.getKey(), PasskeyTestConfig.ORIGIN);
      return override;
    }
  }

  @Autowired private JdbcTemplate jdbcTemplate;

  private User alice;
  private JsonMixed passkey;
  private String credentialId;

  @BeforeEach
  void registerPasskey() {
    alice = createUserWithAuth("alice");
    signInWithPassword(alice);
    String options = POST("/me/passkeys/options").content().toString();
    String credential = new PasskeyEmulator(PasskeyTestConfig.ORIGIN).create(options);
    credentialId = JsonMixed.of(credential).getString("id").string();
    passkey =
        POST("/me/passkeys", "{\"label\":\"Laptop of Alice\",\"credential\":" + credential + "}")
            .content(HttpStatus.CREATED);
    switchToAdminUser();
    assertEquals(1, rowCount("webauthn_credential", alice));
    assertEquals(1, rowCount("webauthn_user_entity", alice));
  }

  @Test
  void testReplicaHasNoPasskeys() {
    assertStatus(
        HttpStatus.CREATED,
        POST(
            "/users/" + alice.getUid() + "/replica",
            "{'username':'replica','password':'Saf€sEcre1'}"));

    User replica = userService.getUserByUsername("replica");
    assertEquals(0, GET("/users/{uid}/passkeys", replica.getUid()).content().size());
    assertEquals(0, rowCount("webauthn_credential", replica));
    assertEquals(0, rowCount("webauthn_user_entity", replica));
    assertFalse(userService.createUserDetails(replica).hasPasskeys());
    assertEquals(1, rowCount("webauthn_credential", alice));
  }

  @Test
  @DisplayName("Passkeys are not metadata, so they are not exported or synchronized")
  void testNotExported() {
    String metadata = GET("/metadata").content().toString();
    String users = GET("/metadata?users=true&fields=:all").content().toString();
    String user = GET("/users/" + alice.getUid() + "?fields=:all").content().toString();

    for (String response : List.of(metadata, users, user)) {
      assertAll(
          () -> assertTrue(response.contains(alice.getUid())),
          () -> assertFalse(response.contains(passkey.getString("id").string())),
          () -> assertFalse(response.contains(credentialId)),
          () -> assertFalse(response.contains("Laptop of Alice")));
    }
  }

  @Test
  void testDeletedUserLeavesNoPasskeys() {
    assertStatus(HttpStatus.OK, DELETE("/users/" + alice.getUid()));
    manager.flush();

    assertEquals(0, rowCount("webauthn_credential", alice));
    assertEquals(0, rowCount("webauthn_user_entity", alice));
  }

  private int rowCount(String table, User user) {
    return jdbcTemplate.queryForObject(
        "select count(*) from " + table + " where userinfoid = ?", Integer.class, user.getId());
  }

  private void signInWithPassword(User user) {
    UserDetails principal = userService.createUserDetails(user);
    injectSecurityContext(principal);
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                principal,
                null,
                List.of(
                    FactorGrantedAuthority.fromAuthority(
                        FactorGrantedAuthority.PASSWORD_AUTHORITY))));
  }
}
