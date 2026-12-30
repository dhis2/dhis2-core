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
package org.hisp.dhis.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.test.config.TestDhisConfigurationProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
class WebauthnChallengeCacheTest {

  private Cache<String> cache;

  @BeforeEach
  void setUp() {
    DhisConfigurationProvider config = new TestDhisConfigurationProvider(new Properties());
    CacheBuilderProvider builders =
        new CacheBuilderProvider() {
          @Override
          public <V> CacheBuilder<V> newCacheBuilder() {
            return new ExtendedCacheBuilder<>(null, config);
          }
        };
    cache =
        new DefaultCacheProvider(builders, new MockEnvironment(), config)
            .createWebauthnChallengeCache();
  }

  @Test
  void shouldReturnValueOnlyOnce() {
    cache.put("challenge", "ceremony");

    assertEquals(Optional.of("ceremony"), cache.getAndInvalidate("challenge"));
    assertTrue(cache.getAndInvalidate("challenge").isEmpty());
    assertTrue(cache.getIfPresent("challenge").isEmpty());
  }

  @Test
  void shouldReturnValueToOnlyOneOfManyThreads() throws Exception {
    ExecutorService executor = Executors.newFixedThreadPool(8);
    try {
      for (int round = 0; round < 200; round++) {
        cache.put("challenge", "ceremony");
        List<Callable<Optional<String>>> callers = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
          callers.add(() -> cache.getAndInvalidate("challenge"));
        }
        int winners = 0;
        for (Future<Optional<String>> result : executor.invokeAll(callers)) {
          winners += result.get().isPresent() ? 1 : 0;
        }
        assertEquals(1, winners);
      }
    } finally {
      executor.shutdownNow();
    }
  }
}
