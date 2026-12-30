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
import java.util.concurrent.TimeUnit;
import org.hisp.dhis.test.config.TestDhisConfigurationProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.testcontainers.containers.GenericContainer;

/**
 * Tests {@link RedisCache#getAndInvalidate(String)} against real servers, because the script in it
 * only runs there. Version 5 is the oldest one DHIS2 is tested with, it has no GETDEL command.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Tag("integration")
class RedisCacheGetAndInvalidateTest {

  @ParameterizedTest
  @ValueSource(strings = {"redis:5.0.5-alpine", "redis:7-alpine"})
  @DisplayName("Only one of many concurrent callers on two nodes gets the value")
  void onlyOneCallerGetsTheValue(String image) throws Exception {
    try (GenericContainer<?> redis = new GenericContainer<>(image).withExposedPorts(6379)) {
      redis.start();
      LettuceConnectionFactory nodeA = connect(redis);
      LettuceConnectionFactory nodeB = connect(redis);
      try {
        Cache<String> cacheA = cache(nodeA);
        Cache<String> cacheB = cache(nodeB);
        cacheA.put("other", "untouched");

        for (int round = 0; round < 20; round++) {
          cacheA.put("key", "value" + round);

          assertEquals(List.of("value" + round), takeConcurrently(List.of(cacheA, cacheB)));
        }

        assertTrue(cacheA.getAndInvalidate("key").isEmpty());
        assertEquals(Optional.of("untouched"), cacheB.getAndInvalidate("other"));
      } finally {
        nodeA.destroy();
        nodeB.destroy();
      }
    }
  }

  private static List<String> takeConcurrently(List<Cache<String>> caches) throws Exception {
    ExecutorService executor = Executors.newFixedThreadPool(8);
    try {
      List<Callable<Optional<String>>> callers = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
        Cache<String> cache = caches.get(i % caches.size());
        callers.add(() -> cache.getAndInvalidate("key"));
      }
      List<String> values = new ArrayList<>();
      for (Future<Optional<String>> result : executor.invokeAll(callers, 30, TimeUnit.SECONDS)) {
        result.get().ifPresent(values::add);
      }
      return values;
    } finally {
      executor.shutdownNow();
    }
  }

  private static LettuceConnectionFactory connect(GenericContainer<?> redis) {
    LettuceConnectionFactory factory =
        new LettuceConnectionFactory(redis.getHost(), redis.getFirstMappedPort());
    factory.afterPropertiesSet();
    factory.start();
    return factory;
  }

  private static Cache<String> cache(LettuceConnectionFactory factory) {
    RedisTemplate<String, Object> template = new RedisTemplate<>();
    template.setConnectionFactory(factory);
    template.setKeySerializer(new StringRedisSerializer());
    template.afterPropertiesSet();
    CacheBuilder<String> builder =
        new ExtendedCacheBuilder<String>(
                template, new TestDhisConfigurationProvider(new Properties()))
            .forRegion("test")
            .expireAfterWrite(1, TimeUnit.MINUTES);
    return new RedisCache<>((ExtendedCacheBuilder<String>) builder);
  }
}
