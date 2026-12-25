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

import java.time.Duration;
import java.time.Instant;
import javax.annotation.Nonnull;
import org.hisp.dhis.cache.Cache;
import org.hisp.dhis.cache.CacheProvider;
import org.hisp.dhis.security.passkey.PasskeyChallenge.Ceremony;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.stereotype.Component;

/**
 * Keeps the challenges of started ceremonies until they are finished or expire. Every challenge can
 * be used once.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Component
class PasskeyChallengeStore {

  /** How long a user has to finish a ceremony. Same as the expiry of the cache region. */
  static final Duration TIMEOUT = Duration.ofMinutes(5);

  private final Cache<PasskeyChallenge> cache;

  PasskeyChallengeStore(CacheProvider cacheProvider) {
    this.cache = cacheProvider.createWebauthnChallengeCache();
  }

  void add(@Nonnull Bytes challenge, @Nonnull PasskeyChallenge issuedFor) {
    cache.put(challenge.toBase64UrlString(), issuedFor);
  }

  /**
   * Uses up the challenge.
   *
   * @throws PasskeyCeremonyException if the challenge is unknown, used, expired or was issued for
   *     something else
   */
  void use(@Nonnull Bytes challenge, @Nonnull Ceremony ceremony, @Nonnull String rpId, long userId)
      throws PasskeyCeremonyException {
    PasskeyChallenge issuedFor =
        cache
            .getAndInvalidate(challenge.toBase64UrlString())
            .orElseThrow(
                () ->
                    new PasskeyCeremonyException("challenge is unknown, already used or expired"));
    // Local caches may return entries for a moment after they expired
    if (issuedFor.issuedAt().plus(TIMEOUT).isBefore(Instant.now())) {
      throw new PasskeyCeremonyException("challenge is expired");
    }
    if (issuedFor.ceremony() != ceremony
        || issuedFor.userId() != userId
        || !issuedFor.rpId().equals(rpId)) {
      throw new PasskeyCeremonyException("challenge was issued for another purpose");
    }
  }
}
