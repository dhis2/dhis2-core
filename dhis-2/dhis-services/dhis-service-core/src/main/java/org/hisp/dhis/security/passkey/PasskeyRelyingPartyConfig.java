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

import static org.hisp.dhis.external.conf.ConfigurationKey.PASSKEYS_ALLOWED_ORIGINS;
import static org.hisp.dhis.external.conf.ConfigurationKey.PASSKEYS_ENABLED;
import static org.hisp.dhis.external.conf.ConfigurationKey.PASSKEYS_MAX_PER_USER;
import static org.hisp.dhis.external.conf.ConfigurationKey.PASSKEYS_RP_ID;
import static org.hisp.dhis.external.conf.ConfigurationKey.PASSKEYS_RP_NAME;
import static org.hisp.dhis.external.conf.ConfigurationKey.PASSKEYS_STEP_UP_SECONDS;
import static org.hisp.dhis.external.conf.ConfigurationKey.SERVER_BASE_URL;

import com.google.common.net.InetAddresses;
import com.google.common.net.InternetDomainName;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.springframework.stereotype.Component;

/**
 * The WebAuthn relying party as configured in {@code dhis.conf}, validated once at startup.
 *
 * <p>A configuration that browsers would refuse, or that would accept sign-ins from an unrelated
 * site, is logged as an error and turns passkeys off. The CORS allowlist is deliberately not a
 * source of origins: it decides which sites may read API responses, not which may sign users in.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Slf4j
@Getter
@Component
public class PasskeyRelyingPartyConfig {

  private static final Set<String> LOCAL_HOSTS = Set.of("localhost", "127.0.0.1");

  /** True if passkeys are switched on and the relying party is valid. */
  private final boolean enabled;

  /** The relying party ID. Empty if passkeys are not enabled. */
  @Nonnull private final String rpId;

  /** Origins in the form browsers send them. Empty if passkeys are not enabled. */
  @Nonnull private final Set<String> allowedOrigins;

  /** The configured relying party name or null to use the application title. */
  @CheckForNull private final String rpName;

  private final int maxPerUser;

  @Nonnull private final Duration stepUpPeriod;

  public PasskeyRelyingPartyConfig(DhisConfigurationProvider config) {
    boolean valid = false;
    String id = "";
    Set<String> origins = Set.of();
    int max = 0;
    Duration stepUp = Duration.ZERO;
    if (config.isEnabled(PASSKEYS_ENABLED)) {
      try {
        String baseUrl = StringUtils.trimToEmpty(config.getProperty(SERVER_BASE_URL));
        id = resolveRpId(config, baseUrl);
        origins = resolveOrigins(config, baseUrl, id);
        max = positiveNumber(config, PASSKEYS_MAX_PER_USER);
        stepUp = Duration.ofSeconds(positiveNumber(config, PASSKEYS_STEP_UP_SECONDS));
        valid = true;
        log.info("Passkeys are enabled for relying party ID '{}' and origins {}", id, origins);
      } catch (IllegalArgumentException ex) {
        id = "";
        origins = Set.of();
        log.error("Passkeys are disabled because of invalid configuration: {}", ex.getMessage());
      }
    }
    this.enabled = valid;
    this.rpId = id;
    this.allowedOrigins = origins;
    this.rpName = StringUtils.trimToNull(config.getProperty(PASSKEYS_RP_NAME));
    this.maxPerUser = max;
    this.stepUpPeriod = stepUp;
  }

  private static String resolveRpId(DhisConfigurationProvider config, String baseUrl) {
    String id = StringUtils.trimToEmpty(config.getProperty(PASSKEYS_RP_ID));
    if (id.isEmpty()) {
      if (baseUrl.isEmpty()) {
        throw new IllegalArgumentException(
            "%s or %s must be set".formatted(PASSKEYS_RP_ID.getKey(), SERVER_BASE_URL.getKey()));
      }
      id = parseUrl(SERVER_BASE_URL, baseUrl).getHost();
    }
    id = id.toLowerCase(Locale.ROOT);
    if (InetAddresses.isInetAddress(id) || InetAddresses.isUriInetAddress(id)) {
      throw new IllegalArgumentException(
          "relying party ID '%s' is an IP address, a domain name is required".formatted(id));
    }
    if (!InternetDomainName.isValid(id)) {
      throw new IllegalArgumentException(
          "relying party ID '%s' is not a domain name (no scheme, port or path)".formatted(id));
    }
    return id;
  }

  private static Set<String> resolveOrigins(
      DhisConfigurationProvider config, String baseUrl, String rpId) {
    String configured = StringUtils.trimToEmpty(config.getProperty(PASSKEYS_ALLOWED_ORIGINS));
    if (configured.isEmpty()) {
      if (baseUrl.isEmpty()) {
        throw new IllegalArgumentException(
            "%s or %s must be set"
                .formatted(PASSKEYS_ALLOWED_ORIGINS.getKey(), SERVER_BASE_URL.getKey()));
      }
      // The path of the base URL is the context path, which is not part of an origin
      return Set.of(toOrigin(parseUrl(SERVER_BASE_URL, baseUrl), rpId));
    }
    Set<String> origins = new LinkedHashSet<>();
    Arrays.stream(configured.split(","))
        .map(String::trim)
        .filter(StringUtils::isNotEmpty)
        .forEach(origin -> origins.add(toOrigin(parseOrigin(origin), rpId)));
    if (origins.isEmpty()) {
      throw new IllegalArgumentException(PASSKEYS_ALLOWED_ORIGINS.getKey() + " has no origins");
    }
    return Set.copyOf(origins);
  }

  private static URI parseOrigin(String origin) {
    URI uri = parseUrl(PASSKEYS_ALLOWED_ORIGINS, origin);
    boolean hasPath = !StringUtils.isEmpty(uri.getRawPath()) && !"/".equals(uri.getRawPath());
    if (hasPath
        || uri.getRawQuery() != null
        || uri.getRawFragment() != null
        || uri.getRawUserInfo() != null) {
      throw new IllegalArgumentException(
          "origin '%s' must only have a scheme, a host and an optional port".formatted(origin));
    }
    return uri;
  }

  private static URI parseUrl(ConfigurationKey key, String url) {
    try {
      URI uri = new URI(url);
      if (uri.getScheme() != null && uri.getHost() != null) {
        return uri;
      }
    } catch (URISyntaxException ex) {
      // handled below, same as a URL without a host
    }
    throw new IllegalArgumentException("%s has invalid URL '%s'".formatted(key.getKey(), url));
  }

  /** Browsers send origins in lower case and without the default port of the scheme. */
  private static String toOrigin(URI uri, String rpId) {
    String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
    String host = uri.getHost().toLowerCase(Locale.ROOT);
    boolean https = "https".equals(scheme);
    if (!https && !("http".equals(scheme) && LOCAL_HOSTS.contains(host))) {
      throw new IllegalArgumentException("origin '%s' must use https".formatted(uri));
    }
    if (!host.equals(rpId) && !host.endsWith("." + rpId)) {
      throw new IllegalArgumentException(
          "origin '%s' is not on relying party ID '%s' or a subdomain of it".formatted(uri, rpId));
    }
    int port = uri.getPort();
    boolean defaultPort = port == -1 || port == (https ? 443 : 80);
    return scheme + "://" + host + (defaultPort ? "" : ":" + port);
  }

  private static int positiveNumber(DhisConfigurationProvider config, ConfigurationKey key) {
    String value = StringUtils.trimToEmpty(config.getProperty(key));
    try {
      int number = Integer.parseInt(value);
      if (number > 0) {
        return number;
      }
    } catch (NumberFormatException ex) {
      // handled below, same as a number that is not positive
    }
    throw new IllegalArgumentException(
        "%s must be a positive whole number but is '%s'".formatted(key.getKey(), value));
  }
}
