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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.Properties;
import java.util.Set;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.test.config.TestDhisConfigurationProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
class PasskeyRelyingPartyConfigTest {

  private final Properties properties = new Properties();

  @Test
  void shouldBeDisabledByDefault() {
    set(ConfigurationKey.SERVER_BASE_URL, "https://dhis.example.org");

    assertDisabled();
  }

  @ParameterizedTest
  @ValueSource(strings = {"on", "ON", "true", "TRUE"})
  void shouldAcceptAllSpellingsOfEnabled(String value) {
    set(ConfigurationKey.SERVER_BASE_URL, "https://dhis.example.org");
    set(ConfigurationKey.PASSKEYS_ENABLED, value);

    assertTrue(config().isEnabled());
  }

  @Test
  void shouldUseDefaultsFromServerBaseUrl() {
    enable("https://DHIS.example.org:443/dev/");

    PasskeyRelyingPartyConfig config = config();

    assertAll(
        () -> assertTrue(config.isEnabled()),
        () -> assertEquals("dhis.example.org", config.getRpId()),
        () -> assertEquals(Set.of("https://dhis.example.org"), config.getAllowedOrigins()),
        () -> assertNull(config.getRpName()),
        () -> assertEquals(10, config.getMaxPerUser()),
        () -> assertEquals(Duration.ofSeconds(300), config.getStepUpPeriod()));
  }

  @Test
  void shouldUseConfiguredValues() {
    enable("https://ignored.example.net");
    set(ConfigurationKey.PASSKEYS_RP_ID, " Example.org ");
    set(
        ConfigurationKey.PASSKEYS_ALLOWED_ORIGINS,
        "https://dhis.example.org/, https://data.example.org:8443 ,");
    set(ConfigurationKey.PASSKEYS_RP_NAME, "HMIS");
    set(ConfigurationKey.PASSKEYS_MAX_PER_USER, "3");
    set(ConfigurationKey.PASSKEYS_STEP_UP_SECONDS, "60");

    PasskeyRelyingPartyConfig config = config();

    assertAll(
        () -> assertTrue(config.isEnabled()),
        () -> assertEquals("example.org", config.getRpId()),
        () ->
            assertEquals(
                Set.of("https://dhis.example.org", "https://data.example.org:8443"),
                config.getAllowedOrigins()),
        () -> assertEquals("HMIS", config.getRpName()),
        () -> assertEquals(3, config.getMaxPerUser()),
        () -> assertEquals(Duration.ofSeconds(60), config.getStepUpPeriod()));
  }

  @Test
  void shouldAllowHttpOnLocalhost() {
    enable("http://localhost:8080");

    PasskeyRelyingPartyConfig config = config();

    assertTrue(config.isEnabled());
    assertEquals(Set.of("http://localhost:8080"), config.getAllowedOrigins());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "dhis.example.org",
        "http://dhis.example.org",
        "ftp://dhis.example.org",
        "https://10.0.0.4",
        "https://[2001:db8::1]",
        "http://127.0.0.1:8080",
        "https:///dev",
        "not a url"
      })
  void shouldBeDisabledWhenServerBaseUrlIsUnusable(String baseUrl) {
    enable(baseUrl);

    assertDisabled();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "192.168.1.10",
        "::1",
        "https://example.org",
        "example.org:443",
        "example.org/dev"
      })
  void shouldBeDisabledWhenRpIdIsNotADomain(String rpId) {
    enable("https://example.org");
    set(ConfigurationKey.PASSKEYS_RP_ID, rpId);

    assertDisabled();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "https://example.net",
        "https://notexample.org",
        "https://example.org.evil.net",
        "http://dhis.example.org",
        "https://dhis.example.org/dev",
        "https://user@dhis.example.org",
        "https://dhis.example.org?a=b",
        "https://dhis.example.org#a",
        "https://*.example.org",
        "null",
        ",",
        "https://dhis.example.org,https://example.net"
      })
  void shouldBeDisabledWhenAnyOriginIsUnusable(String origins) {
    enable("https://example.org");
    set(ConfigurationKey.PASSKEYS_ALLOWED_ORIGINS, origins);

    assertDisabled();
  }

  @ParameterizedTest
  @CsvSource({
    "PASSKEYS_MAX_PER_USER, 0",
    "PASSKEYS_MAX_PER_USER, ten",
    "PASSKEYS_STEP_UP_SECONDS, -1",
    "PASSKEYS_STEP_UP_SECONDS, 1.5"
  })
  void shouldBeDisabledWhenNumberIsNotPositive(ConfigurationKey key, String value) {
    enable("https://example.org");
    set(key, value);

    assertDisabled();
  }

  private void assertDisabled() {
    PasskeyRelyingPartyConfig config = config();
    assertFalse(config.isEnabled());
    assertEquals("", config.getRpId());
    assertEquals(Set.of(), config.getAllowedOrigins());
  }

  private void enable(String serverBaseUrl) {
    set(ConfigurationKey.PASSKEYS_ENABLED, "on");
    set(ConfigurationKey.SERVER_BASE_URL, serverBaseUrl);
  }

  private void set(ConfigurationKey key, String value) {
    properties.setProperty(key.getKey(), value);
  }

  private PasskeyRelyingPartyConfig config() {
    return new PasskeyRelyingPartyConfig(new TestDhisConfigurationProvider(properties));
  }
}
