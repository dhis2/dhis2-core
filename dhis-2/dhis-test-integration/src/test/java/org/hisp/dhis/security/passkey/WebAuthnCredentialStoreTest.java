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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.persistence.PersistenceException;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.common.UID;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.hisp.dhis.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.annotation.Transactional;

/**
 * Runs against the tables as the migration creates them.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Transactional
class WebAuthnCredentialStoreTest extends PostgresIntegrationTestBase {

  private static final String MIGRATION =
      "org/hisp/dhis/db/migration/2.44/V2_44_41__add_webauthn_credential_tables.sql";

  @Autowired private WebAuthnCredentialStore store;
  @Autowired private JdbcTemplate jdbcTemplate;

  private User alice;
  private User bob;

  @BeforeEach
  void setUp() {
    alice = createAndAddUser("alice");
    bob = createAndAddUser("bob");
  }

  @Test
  @DisplayName("Running the migration again keeps the existing passkeys")
  void migrationIsIdempotent() {
    save(credential(alice, "Laptop"));

    assertDoesNotThrow(
        () ->
            jdbcTemplate.execute(
                (java.sql.Connection connection) -> {
                  ScriptUtils.executeSqlScript(connection, new ClassPathResource(MIGRATION));
                  return null;
                }));

    assertEquals(1, rowCount("webauthn_credential", alice));
  }

  @Test
  void savesAndLoadsAllValues() {
    WebAuthnCredential saved = credential(alice, "Laptop");
    saved.setSignatureCount(4_294_967_295L);
    saved.setAaguid(UUID.fromString("08987058-cadc-4b81-b6e1-30de50dcbe96"));
    saved.setTransports("internal,hybrid");
    saved.setCredentialId(new byte[1023]);
    saved.setLastUsed(new Date(1_000));
    saved.setBackupEligible(true);
    save(saved);
    entityManager.clear();

    WebAuthnCredential loaded = store.getByCredentialId(new byte[1023]);

    assertNotNull(loaded);
    assertAll(
        () -> assertEquals(saved.getUid(), loaded.getUid()),
        () -> assertEquals(alice.getId(), loaded.getUserId()),
        () -> assertEquals(4_294_967_295L, loaded.getSignatureCount()),
        () -> assertEquals(saved.getAaguid(), loaded.getAaguid()),
        () -> assertEquals("internal,hybrid", loaded.getTransports()),
        () -> assertArrayEquals(saved.getAttestationObject(), loaded.getAttestationObject()),
        () -> assertEquals(1_000, loaded.getLastUsed().getTime()),
        () -> assertEquals(true, loaded.isBackupEligible()),
        () -> assertEquals(false, loaded.isSuspectedClone()));
  }

  @Test
  void findsPasskeyByUidOnlyForItsOwner() {
    WebAuthnCredential credential = save(credential(alice, "Laptop"));

    assertNotNull(store.getByUid(alice.getId(), UID.of(credential.getUid())));
    assertNull(store.getByUid(bob.getId(), UID.of(credential.getUid())));
  }

  @Test
  void countsOnlyPasskeysOfTheUserAndRelyingParty() {
    save(credential(alice, "Laptop"));
    save(credential(alice, "Phone"));
    WebAuthnCredential old = credential(alice, "Before the domain moved");
    old.setRpId("old.example.org");
    save(old);
    save(credential(bob, "Laptop"));

    assertEquals(2, store.countByUser(alice.getId(), "example.org"));
    assertEquals(
        List.of("Laptop", "Phone", "Before the domain moved"),
        store.getByUser(alice.getId()).stream().map(WebAuthnCredential::getLabel).toList());
  }

  @Test
  void deletesOnlyPasskeysOfTheUser() {
    save(credential(alice, "Laptop"));
    save(credential(alice, "Phone"));
    save(credential(bob, "Laptop"));

    assertEquals(2, store.deleteByUser(alice.getId()));
    entityManager.flush();

    assertEquals(0, rowCount("webauthn_credential", alice));
    assertEquals(1, rowCount("webauthn_credential", bob));
  }

  @Test
  @DisplayName("The database refuses the same credential ID for two users")
  void credentialIdIsUnique() {
    WebAuthnCredential first = save(credential(alice, "Laptop"));
    WebAuthnCredential second = credential(bob, "Laptop");
    second.setCredentialId(first.getCredentialId());

    assertThrows(PersistenceException.class, () -> save(second));
  }

  @Test
  @DisplayName("The database refuses the same label twice for a user")
  void labelIsUniquePerUser() {
    save(credential(alice, "Laptop"));
    WebAuthnCredential second = credential(alice, "Laptop");

    assertThrows(PersistenceException.class, () -> save(second));
  }

  @Test
  void findsUserEntityByHandle() {
    addUserEntity(alice, (byte) 1);
    addUserEntity(bob, (byte) 2);
    entityManager.clear();

    byte[] handle = new byte[32];
    handle[0] = 2;
    assertEquals(bob.getId(), store.getUserEntityByHandle(handle).getUserId());
    assertNull(store.getUserEntityByHandle(new byte[32]));
  }

  @Test
  @DisplayName("Deleting the user row removes the passkeys and the user handle")
  void userRowDeletionCascades() {
    addUserEntity(alice, (byte) 1);
    save(credential(alice, "Laptop"));

    jdbcTemplate.update("delete from userrolemembers where userid = ?", alice.getId());
    jdbcTemplate.update("delete from userinfo where userinfoid = ?", alice.getId());

    assertEquals(0, rowCount("webauthn_credential", alice));
    assertEquals(0, rowCount("webauthn_user_entity", alice));
  }

  @Test
  @DisplayName("Deleting a user removes the passkeys, even without the foreign keys")
  void userDeletionRemovesPasskeys() {
    addUserEntity(alice, (byte) 1);
    save(credential(alice, "Laptop"));
    save(credential(bob, "Laptop"));
    jdbcTemplate.execute(
        "alter table webauthn_credential drop constraint fk_webauthn_credential_userinfoid");
    jdbcTemplate.execute(
        "alter table webauthn_user_entity drop constraint fk_webauthn_user_entity_userinfoid");

    userService.deleteUser(alice);
    entityManager.flush();

    assertEquals(0, rowCount("webauthn_credential", alice));
    assertEquals(0, rowCount("webauthn_user_entity", alice));
    assertEquals(1, rowCount("webauthn_credential", bob));
  }

  private int rowCount(String table, User user) {
    return jdbcTemplate.queryForObject(
        "select count(*) from " + table + " where userinfoid = ?", Integer.class, user.getId());
  }

  private void addUserEntity(User user, byte firstByte) {
    WebAuthnUserEntity entity = new WebAuthnUserEntity();
    entity.setUserId(user.getId());
    byte[] handle = new byte[32];
    handle[0] = firstByte;
    entity.setUserHandle(handle);
    entity.setCreated(new Date());
    store.saveUserEntity(entity);
    entityManager.flush();
  }

  private WebAuthnCredential save(WebAuthnCredential credential) {
    store.save(credential);
    entityManager.flush();
    return credential;
  }

  private static WebAuthnCredential credential(User user, String label) {
    WebAuthnCredential credential = new WebAuthnCredential();
    credential.setUid(CodeGenerator.generateUid());
    credential.setUserId(user.getId());
    credential.setCredentialId(CodeGenerator.generateSecureRandomBytes(32));
    credential.setPublicKeyCose(new byte[] {1});
    credential.setAttestationObject(new byte[] {2, 3});
    credential.setUvInitialized(true);
    credential.setRpId("example.org");
    credential.setLabel(label);
    credential.setCreated(new Date());
    return credential;
  }
}
