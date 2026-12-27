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
package org.hisp.dhis.security.oauth2.authorization;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.test.integration.PostgresIntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Two consents for the same authorization request can run at the same time. The service methods run
 * in committed transactions here (the test class is not {@code @Transactional}).
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
class Dhis2OAuth2AuthorizationConcurrencyTest extends PostgresIntegrationTestBase {

  @Autowired private Dhis2OAuth2AuthorizationService authorizationService;

  @Autowired private RegisteredClientRepository clientRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private TransactionTemplate transactionTemplate;

  private final String uid = CodeGenerator.generateUid();

  private RegisteredClient registeredClient;

  @BeforeEach
  void setUp() {
    registeredClient =
        RegisteredClient.withId(CodeGenerator.generateUid())
            .clientId("concurrency-test-client-" + UUID.randomUUID())
            .clientName("Concurrency Test Client")
            .clientSecret("concurrency-test-secret")
            .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .redirectUri("https://concurrency-test.example.com/callback")
            .scope("profile")
            .build();
    clientRepository.save(registeredClient);
  }

  /** The authorization and client tables are not emptied between tests and reference userinfo. */
  @AfterEach
  void tearDown() {
    transactionTemplate.executeWithoutResult(
        status -> {
          jdbcTemplate.update("delete from oauth2_authorization where uid = ?", uid);
          jdbcTemplate.update("delete from oauth2_client where uid = ?", registeredClient.getId());
        });
  }

  @Test
  void testAddAttributesKeepsACodeThatIsReplacedConcurrently() throws Exception {
    Instant now = Instant.now();
    authorizationService.save(
        OAuth2Authorization.withRegisteredClient(registeredClient)
            .principalName("user1")
            .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
            .token(new OAuth2AuthorizationCode("first-code", now, now.plusSeconds(300)))
            .id(uid)
            .build());
    Object attributes = authorizationRow().get("attributes");

    CompletableFuture<Void> addAttributes =
        transactionTemplate.execute(
            status -> {
              jdbcTemplate.update(
                  "update oauth2_authorization set authorization_code_value = ? where uid = ?",
                  "second-code",
                  uid);
              CompletableFuture<Void> blocked =
                  CompletableFuture.runAsync(
                      () ->
                          authorizationService.addAttributes(
                              "first-code", Map.of("added", "value")));
              Integer pid = jdbcTemplate.queryForObject("select pg_backend_pid()", Integer.class);
              await().until(() -> isBlockingAnotherTransaction(pid));
              return blocked;
            });
    assertNotNull(addAttributes);
    addAttributes.get(10, TimeUnit.SECONDS);

    Map<String, Object> row = authorizationRow();
    assertEquals("second-code", row.get("authorization_code_value"));
    assertEquals(attributes, row.get("attributes"));
  }

  private Map<String, Object> authorizationRow() {
    return jdbcTemplate.queryForMap(
        "select authorization_code_value, attributes from oauth2_authorization where uid = ?", uid);
  }

  private boolean isBlockingAnotherTransaction(Integer pid) {
    return Boolean.TRUE.equals(
        jdbcTemplate.queryForObject(
            "select exists (select 1 from pg_stat_activity where ? = any(pg_blocking_pids(pid)))",
            Boolean.class,
            pid));
  }
}
