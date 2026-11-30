/*
 * Copyright (c) 2004-2025, University of Oslo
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
package org.hisp.dhis.route;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.UnpooledByteBufAllocator;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.test.config.TestDhisConfigurationProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.NettyDataBuffer;
import org.springframework.core.io.buffer.NettyDataBufferFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

class RouteServiceTest {

  private String protocolUnderTest;

  @BeforeEach
  void beforeEach() {
    String[] protocols = {"http", "https"};
    protocolUnderTest = protocols[new Random().nextInt(protocols.length)];
  }

  @Test
  void testPostConstructThrowsExceptionWhenRouteRemoteServerAllowedEntryHasNonHttpProtocol() {
    Properties properties = new Properties();
    properties.setProperty(
        ConfigurationKey.ROUTE_REMOTE_SERVERS_ALLOWED.getKey(), "ftp://foo.org/");
    DhisConfigurationProvider dhisConfigurationProvider =
        new TestDhisConfigurationProvider(properties);

    RouteService routeService =
        new RouteService(null, null, dhisConfigurationProvider, null, null, null);
    assertThrows(IllegalStateException.class, routeService::postConstruct);
  }

  @Test
  void testCreateRequestUrlDoesNotEscapeUrl() {
    RouteService routeService = new RouteService(null, null, null, null, null, null);
    String upstreamUrl =
        routeService.createRequestUrl(
            UriComponentsBuilder.fromUriString(
                "https://play.im.dhis2.org/stable-2-42-1/api/organisationUnits"),
            Map.of("filter", List.of("id:in:[Rp268JB6Ne4,cDw53Ej8rju]")),
            Map.of());
    assertEquals(
        "https://play.im.dhis2.org/stable-2-42-1/api/organisationUnits?filter=id:in:[Rp268JB6Ne4,cDw53Ej8rju]",
        upstreamUrl);
  }

  @Test
  void testCreateRequestUrlReplacesPlaceholders() {
    RouteService routeService = new RouteService(null, null, null, null, null, null);
    String upstreamUrl =
        routeService.createRequestUrl(
            UriComponentsBuilder.fromUriString(
                "https://play.im.dhis2.org/stable-2-42-1/api/organisationUnits?q={foo}"),
            Map.of("filter", List.of("id:eq:cDw53Ej8rju")),
            Map.of("foo", "bar"));
    assertEquals(
        "https://play.im.dhis2.org/stable-2-42-1/api/organisationUnits?q=bar&filter=id:eq:cDw53Ej8rju",
        upstreamUrl);
  }

  @Test
  void testPostConstructThrowsExceptionWhenRouteRemoteServerAllowedEntryHasUrlPath() {
    Properties properties = new Properties();
    properties.setProperty(
        ConfigurationKey.ROUTE_REMOTE_SERVERS_ALLOWED.getKey(), protocolUnderTest + "://*.org/foo");
    DhisConfigurationProvider dhisConfigurationProvider =
        new TestDhisConfigurationProvider(properties);

    RouteService routeService =
        new RouteService(null, null, dhisConfigurationProvider, null, null, null);
    assertThrows(IllegalStateException.class, routeService::postConstruct);
  }

  @Test
  void testValidateRoutePassesWhenRouteUrlProtocolIsHttpsGivenDefaultRouteRemoteServerAllowedList()
      throws ConflictException {
    Properties properties = new Properties();
    properties.setProperty(
        ConfigurationKey.ROUTE_REMOTE_SERVERS_ALLOWED.getKey(),
        ConfigurationKey.ROUTE_REMOTE_SERVERS_ALLOWED.getDefaultValue());
    DhisConfigurationProvider dhisConfigurationProvider =
        new TestDhisConfigurationProvider(properties);

    RouteService routeService =
        new RouteService(null, null, dhisConfigurationProvider, null, null, null);
    routeService.postConstruct();

    Route route = new Route();
    route.setUrl("https://stub");
    routeService.validateRoute(route);
  }

  @ParameterizedTest
  @CsvSource({
    "172.17.0.1:8080,172.17.0.1:8080/foo/**,true",
    "172.17.0.1:8080,172.17.0.1/foo/**,false",
    "172.17.0.1,172.17.0.1:8080/foo/**,false",
    "172.17.0.1,172.17.0.1/foo/**,true",
    "192.168.*.*,192.169.0.1,false",
    "*.org,stub.com,false",
    "192.168.*.*,192.168.0.1,true",
    "*.org,stub.org,true",
    ",stub,false",
    "*,{stub}.org,false",
    "*,stub.org/{foo},true",
    "*,stub.org?q={foo},true",
  })
  void testValidateRoute(String routeRemoteServersAllowed, String routeUrl, boolean isValid)
      throws ConflictException {
    Properties properties = new Properties();
    properties.setProperty(
        ConfigurationKey.ROUTE_REMOTE_SERVERS_ALLOWED.getKey(),
        protocolUnderTest + "://" + routeRemoteServersAllowed);
    DhisConfigurationProvider dhisConfigurationProvider =
        new TestDhisConfigurationProvider(properties);

    RouteService routeService =
        new RouteService(null, null, dhisConfigurationProvider, null, null, null);
    routeService.postConstruct();

    Route route = new Route();
    route.setUrl(protocolUnderTest + "://" + routeUrl);
    if (isValid) {
      routeService.validateRoute(route);
    } else {
      assertThrows(ConflictException.class, () -> routeService.validateRoute(route));
    }
  }

  @Test
  void testAllowedRequestHeaders() {
    assertTrue(RouteService.ALLOWED_REQUEST_HEADERS.contains("content-type"));
  }

  @Test
  void testEmitResponseBodyReleasesQueuedBuffersWhenSendingToClientFails() {
    NettyDataBufferFactory bufferFactory =
        new NettyDataBufferFactory(new UnpooledByteBufAllocator(false));
    List<NettyDataBuffer> buffers = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      NettyDataBuffer buffer = bufferFactory.allocateBuffer(16);
      buffer.write(("chunk-" + i).getBytes(StandardCharsets.UTF_8));
      buffers.add(buffer);
    }

    AtomicBoolean upstreamCancelled = new AtomicBoolean();
    Sinks.Empty<Void> gate = Sinks.empty();
    Flux<DataBuffer> upstream =
        gate.asMono()
            .thenMany(Flux.<DataBuffer>fromIterable(buffers))
            .doOnCancel(() -> upstreamCancelled.set(true));

    RouteService routeService = new RouteService(null, null, null, null, null, null);
    ResponseBodyEmitter emitter = routeService.emitResponseBody(ResponseEntity.ok(upstream));
    assertNotNull(emitter);

    emitter.complete();
    gate.tryEmitEmpty();

    await()
        .atMost(5, TimeUnit.SECONDS)
        .untilAsserted(
            () -> {
              assertTrue(upstreamCancelled.get(), "failed send did not cancel the upstream");
              for (int i = 0; i < buffers.size(); i++) {
                assertEquals(
                    0,
                    buffers.get(i).getNativeBuffer().refCnt(),
                    "buffer " + i + " was not released");
              }
            });
  }
}
