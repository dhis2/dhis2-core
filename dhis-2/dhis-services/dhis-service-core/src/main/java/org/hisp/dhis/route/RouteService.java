/*
 * Copyright (c) 2004-2023, University of Oslo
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

import static org.hisp.dhis.config.HibernateEncryptionConfig.AES_128_STRING_ENCRYPTOR;

import io.netty.handler.timeout.ReadTimeoutException;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URL;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.annotation.Nonnull;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hisp.dhis.artemis.audit.Audit;
import org.hisp.dhis.artemis.audit.AuditManager;
import org.hisp.dhis.artemis.audit.AuditableEntity;
import org.hisp.dhis.audit.AuditScope;
import org.hisp.dhis.audit.AuditType;
import org.hisp.dhis.commons.util.TextUtils;
import org.hisp.dhis.external.conf.ConfigurationKey;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.feedback.BadGatewayException;
import org.hisp.dhis.feedback.BadRequestException;
import org.hisp.dhis.feedback.ConflictException;
import org.hisp.dhis.user.UserDetails;
import org.jasypt.encryption.pbe.PBEStringCleanablePasswordEncryptor;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.http.client.reactive.ClientHttpConnector;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyEmitter;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriTemplate;
import org.springframework.web.util.UriUtils;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.netty.http.client.HttpClientRequest;

/**
 * @author Morten Olav Hansen
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class RouteService {
  private static final String HEADER_X_FORWARDED_USER = "X-Forwarded-User";

  private static final Pattern HTTP_OR_HTTPS_PATTERN = Pattern.compile("^(https?:).*");

  private final ApplicationContext applicationContext;

  private final RouteStore routeStore;

  private final DhisConfigurationProvider configuration;

  @Qualifier(AES_128_STRING_ENCRYPTOR)
  private final PBEStringCleanablePasswordEncryptor encryptor;

  private final ClientHttpConnector clientHttpConnector;

  private DataBufferFactory dataBufferFactory;

  private WebClient webClient;

  private final AuditManager auditManager;

  protected static final Set<String> ALLOWED_REQUEST_HEADERS =
      Set.of(
          "accept",
          "accept-encoding",
          "accept-language",
          "x-requested-with",
          "user-agent",
          "cache-control",
          "content-type",
          "if-match",
          "if-modified-since",
          "if-none-match",
          "if-range",
          "if-unmodified-since",
          "x-forwarded-for",
          "x-forwarded-host",
          "x-forwarded-port",
          "x-forwarded-proto",
          "x-forwarded-prefix",
          "forwarded",
          "range");

  private static final Set<String> ALLOWED_RESPONSE_HEADERS =
      Set.of(
          "content-encoding",
          "content-language",
          "content-length",
          "content-type",
          "expires",
          "cache-control",
          "last-modified",
          "etag",
          "content-range",
          "accept-ranges");

  private final List<String> allowedRouteRegexRemoteServers = new ArrayList<>();

  @PostConstruct
  public void postConstruct() {
    String routeRemoteServersAllowed =
        configuration.getProperty(ConfigurationKey.ROUTE_REMOTE_SERVERS_ALLOWED).strip();
    if (!routeRemoteServersAllowed.isEmpty()) {
      for (String host : routeRemoteServersAllowed.split(",")) {
        validateHost(host);
        allowedRouteRegexRemoteServers.add(TextUtils.createRegexFromGlob(host));
      }
    }

    webClient = WebClient.builder().clientConnector(clientHttpConnector).build();
    dataBufferFactory = new DefaultDataBufferFactory();
  }

  protected void validateHost(String host) {
    if (!(HTTP_OR_HTTPS_PATTERN.matcher(host).matches())) {
      throw new IllegalStateException(
          "Allowed route URL scheme must be either http or https: " + host);
    }
    if (host.startsWith("http:")) {
      log.warn("Allowed route URL is insecure: {}. You should change the protocol to HTTPS", host);
    }
    if (host.equals("https://*")) {
      log.warn(
          "Default allowed route URL {} is vulnerable to server-side request forgery (SSRF) attacks. You should further restrict the default allowed route URL such that it contains no wildcards",
          host);
    } else if (host.contains("*")) {
      log.warn(
          "Allowed route URL is vulnerable to server-side request forgery (SSRF) attacks: {}. You should further restrict the allowed route URL such that it contains no wildcards",
          host);
    }

    URL url;
    try {
      url = new URL(host);
    } catch (MalformedURLException e) {
      throw new IllegalStateException(e);
    }
    if (org.apache.commons.lang3.StringUtils.isNotEmpty(url.getPath())) {
      throw new IllegalStateException("Allowed route URL must not have a path: " + host);
    }
  }

  /**
   * Retrieves a {@link Route} by UID or code, where the authentication secrets will be decrypted.
   * The route UID or code can be passed as route identifier. Returns null if the route does not
   * exist.
   *
   * @param id the route UID or code.
   * @return {@link Route}.
   */
  public Route getRoute(@Nonnull String id) {
    Route route = routeStore.getByUidNoAcl(id);

    if (route == null) {
      route = routeStore.getByCodeNoAcl(id);
    }

    if (route == null || route.isDisabled()) {
      return null;
    }

    return route;
  }

  protected boolean isRouteUrlAllowed(URL routeUrl) {
    String origin = getOrigin(routeUrl);
    for (String regexRemoteServer : allowedRouteRegexRemoteServers) {
      if (origin.matches(regexRemoteServer)) {
        return true;
      }
    }
    return false;
  }

  protected String getOrigin(URL url) {
    return url.getProtocol()
        + "://"
        + url.getHost()
        + (url.getPort() > -1 ? ":" + url.getPort() : "");
  }

  public void validateRoute(Route route) throws ConflictException {
    URL url;
    try {
      url = new URL(route.getUrl());
    } catch (MalformedURLException e) {
      throw new ConflictException("Malformed route URL");
    }

    if (!(url.getProtocol().equalsIgnoreCase("http")
        || url.getProtocol().equalsIgnoreCase("https"))) {
      throw new ConflictException("Route URL scheme must be either http or https");
    }

    if (!new UriTemplate(getOrigin(url)).getVariableNames().isEmpty()) {
      throw new ConflictException("Placeholders are only permitted in the route URL path or query");
    }

    if (!isRouteUrlAllowed(url)) {
      throw new ConflictException(
          "Route URL is not permitted. Ask your DHIS2 server administrator to allow it");
    }

    if (route.getResponseTimeoutSeconds() < 1 || route.getResponseTimeoutSeconds() > 60) {
      throw new ConflictException(
          "Route response timeout must be greater than 0 seconds and less than or equal to 60 seconds");
    }
  }

  /**
   * Executes the given route and returns the response from the target API.
   *
   * @param route the {@link Route}.
   * @param userDetails the {@link UserDetails} of the current user.
   * @param subPath the sub path.
   * @param request the {@link HttpServletRequest}.
   * @return an {@link ResponseEntity}.
   * @throws IOException
   * @throws BadRequestException
   */
  public ResponseEntity<ResponseBodyEmitter> execute(
      Route route, UserDetails userDetails, Optional<String> subPath, HttpServletRequest request)
      throws BadGatewayException {

    try {
      validateRoute(route);
    } catch (ConflictException e) {
      log.error(e.getMessage(), e);
      throw new BadGatewayException("An unexpected error occurred");
    }

    UriComponentsBuilder uriComponentsBuilder = createRequestPathBuilder(route, subPath);
    MultiValueMap<String, String> queryParams = getQueryParams(request);
    Map<String, String> placeholderQueryParams = getPlaceholderQueryParams(route, queryParams);
    Map<String, List<String>> upstreamQueryParams =
        queryParams.entrySet().stream()
            .filter(
                q ->
                    !q.getKey().startsWith("_")
                        || !placeholderQueryParams.containsKey(q.getKey().substring(1)))
            .collect(
                Collectors.toMap(
                    Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));
    HttpHeaders headers = filterRequestHeaders(request);
    applyAuthScheme(route, headers, upstreamQueryParams);
    route.getHeaders().forEach(headers::add);
    addForwardedUserHeader(userDetails, headers);

    String upstreamUrl =
        createRequestUrl(
            uriComponentsBuilder.cloneBuilder(), upstreamQueryParams, placeholderQueryParams);

    HttpMethod httpMethod =
        Objects.requireNonNullElse(HttpMethod.valueOf(request.getMethod()), HttpMethod.GET);
    WebClient.RequestHeadersSpec<?> requestHeadersSpec =
        buildRequestSpec(headers, httpMethod, upstreamUrl, route, request);

    String upstreamUrlLog =
        uriComponentsBuilder.buildAndExpand(placeholderQueryParams).toUriString();

    log.debug(
        "Sending '{}' '{}' with route '{}' ('{}')",
        httpMethod,
        upstreamUrlLog,
        route.getName(),
        route.getUid());

    ResponseEntity<Flux<DataBuffer>> responseEntityFlux =
        retrieve(requestHeadersSpec, httpMethod, upstreamUrlLog, route.getUid(), userDetails);

    log.debug(
        "Request '{}' '{}' responded with status '{}' for route '{}' ('{}')",
        httpMethod,
        upstreamUrlLog,
        responseEntityFlux.getStatusCode(),
        route.getName(),
        route.getUid());

    return new ResponseEntity<>(
        emitResponseBody(responseEntityFlux),
        filterResponseHeaders(responseEntityFlux.getHeaders()),
        responseEntityFlux.getStatusCode());
  }

  protected Map<String, String> getPlaceholderQueryParams(
      Route route, MultiValueMap<String, String> queryParams) throws BadGatewayException {
    List<String> placeholders = new UriTemplate(route.getBaseUrl()).getVariableNames();
    Map<String, String> placeholderQueryParams =
        queryParams.entrySet().stream()
            .filter(
                q ->
                    q.getKey().startsWith("_")
                        && q.getKey().length() > 1
                        && placeholders.contains(q.getKey().substring(1)))
            .map(q -> Map.entry(q.getKey().substring(1), q.getValue().get(0)))
            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
    for (String placeholder : placeholders) {
      if (!placeholderQueryParams.containsKey(placeholder)
          || placeholderQueryParams.get(placeholder).isBlank()) {
        throw new BadGatewayException("Missing or blank value for placeholder: " + placeholder);
      }
    }

    List<String> pathVariableNames =
        new UriTemplate(UriComponentsBuilder.fromUriString(route.getBaseUrl()).build().getPath())
            .getVariableNames();
    for (String pathVariableName : pathVariableNames) {
      String variableValue = placeholderQueryParams.get(pathVariableName);
      if (variableValue.equals("..") || variableValue.equals(".")) {
        throw new BadGatewayException("Invalid value for placeholder: " + variableValue);
      }
    }

    return UriUtils.encodeUriVariables(placeholderQueryParams);
  }

  protected ResponseEntity<Flux<DataBuffer>> retrieve(
      WebClient.RequestHeadersSpec<?> requestHeadersSpec,
      HttpMethod httpMethod,
      String upstreamUrlLog,
      String routeId,
      UserDetails userDetails) {
    WebClient.ResponseSpec responseSpec =
        requestHeadersSpec
            .retrieve()
            .onStatus(httpStatusCode -> true, clientResponse -> Mono.empty());

    Audit.AuditBuilder auditBuilder =
        Audit.builder()
            .auditScope(AuditScope.API)
            .createdBy(userDetails.getUsername())
            .auditType(AuditType.SECURITY)
            .data("");

    RouteRunApiAuditEntry auditEntry = new RouteRunApiAuditEntry();
    auditEntry.setSource("Route Run");
    auditEntry.setRouteId(routeId);
    auditEntry.setHttpMethod(httpMethod.name());
    auditEntry.setUpstreamUrl(upstreamUrlLog);

    return responseSpec
        .toEntityFlux(DataBuffer.class)
        .onErrorReturn(
            throwable -> throwable.getCause() instanceof ReadTimeoutException,
            new ResponseEntity<>(HttpStatus.GATEWAY_TIMEOUT))
        .doOnError(
            throwable -> {
              auditEntry.setSuccessful(false);
              AuditableEntity auditableEntity =
                  new AuditableEntity(RouteRunApiAuditEntry.class, auditEntry);
              Audit audit =
                  auditBuilder
                      .createdAt(LocalDateTime.now())
                      .attributes(
                          auditManager.collectAuditAttributes(
                              auditEntry, RouteRunApiAuditEntry.class))
                      .auditableEntity(auditableEntity)
                      .build();
              auditManager.send(audit);
            })
        .doOnSuccess(
            fluxResponseEntity -> {
              auditEntry.setSuccessful(true);
              AuditableEntity auditableEntity =
                  new AuditableEntity(RouteRunApiAuditEntry.class, auditEntry);
              Audit audit =
                  auditBuilder
                      .createdAt(LocalDateTime.now())
                      .attributes(
                          auditManager.collectAuditAttributes(
                              auditEntry, RouteRunApiAuditEntry.class))
                      .auditableEntity(auditableEntity)
                      .build();
              auditManager.send(audit);
            })
        .block();
  }

  protected UriComponentsBuilder createRequestPathBuilder(Route route, Optional<String> subPath)
      throws BadGatewayException {
    UriComponentsBuilder uriComponentsBuilder =
        UriComponentsBuilder.fromUriString(route.getBaseUrl());
    uriComponentsBuilder.path(getSubPath(route, subPath));

    return uriComponentsBuilder;
  }

  protected String createRequestUrl(
      UriComponentsBuilder uriComponentsBuilder,
      Map<String, List<String>> upstreamQueryParams,
      Map<String, String> placeholderQueryParams) {
    for (Map.Entry<String, List<String>> queryParameter : upstreamQueryParams.entrySet()) {
      uriComponentsBuilder =
          uriComponentsBuilder.queryParam(queryParameter.getKey(), queryParameter.getValue());
    }

    return uriComponentsBuilder.buildAndExpand(placeholderQueryParams).toUriString();
  }

  protected WebClient.RequestHeadersSpec<?> buildRequestSpec(
      HttpHeaders headers,
      HttpMethod httpMethod,
      String targetUri,
      Route route,
      HttpServletRequest request)
      throws BadGatewayException {

    WebClient.RequestBodySpec requestBodySpec =
        webClient
            .method(httpMethod)
            .uri(uriBuilder -> URI.create(targetUri))
            .httpRequest(
                clientHttpRequest -> {
                  Object nativeRequest = clientHttpRequest.getNativeRequest();
                  if (nativeRequest instanceof HttpClientRequest httpClientRequest) {
                    httpClientRequest.responseTimeout(
                        Duration.ofSeconds(route.getResponseTimeoutSeconds()));
                  }
                });

    WebClient.RequestHeadersSpec<?> requestHeadersSpec;
    if (request instanceof MultipartHttpServletRequest) {
      requestHeadersSpec = buildMultipartUpstreamRequestHeaderSpec(request, requestBodySpec);
    } else {
      requestHeadersSpec = buildUpstreamRequestHeaderSpec(request, requestBodySpec);
    }

    for (Map.Entry<String, List<String>> header : headers.headerSet()) {
      requestHeadersSpec =
          requestHeadersSpec.header(header.getKey(), header.getValue().toArray(new String[0]));
    }

    return requestHeadersSpec;
  }

  protected WebClient.RequestHeadersSpec<?> buildUpstreamRequestHeaderSpec(
      HttpServletRequest request, WebClient.RequestBodySpec requestBodySpec)
      throws BadGatewayException {
    try {
      Flux<DataBuffer> requestBodyFlux =
          DataBufferUtils.read(
                  new InputStreamResource(request.getInputStream()), dataBufferFactory, 8192)
              .doOnNext(DataBufferUtils.releaseConsumer());
      return requestBodySpec.body(requestBodyFlux, DataBuffer.class);
    } catch (IOException e) {
      log.error(e.getMessage(), e);
      throw new BadGatewayException("An error occurred while processing the request");
    }
  }

  protected WebClient.RequestHeadersSpec<?> buildMultipartUpstreamRequestHeaderSpec(
      HttpServletRequest request, WebClient.RequestBodySpec requestBodySpec)
      throws BadGatewayException {
    try {
      MultipartBodyBuilder multipartBodyBuilder = new MultipartBodyBuilder();
      for (Part part : request.getParts()) {
        multipartBodyBuilder.asyncPart(
            part.getName(),
            DataBufferUtils.read(
                new InputStreamResource(part.getInputStream()), dataBufferFactory, 8192),
            DataBuffer.class);
      }

      for (Map.Entry<String, MultipartFile> file :
          ((MultipartHttpServletRequest) request).getFileMap().entrySet()) {
        MultipartBodyBuilder.PartBuilder partBuilder =
            multipartBodyBuilder.asyncPart(
                file.getKey(),
                DataBufferUtils.read(file.getValue().getResource(), dataBufferFactory, 8192),
                DataBuffer.class);
        if (file.getValue().getContentType() != null) {
          partBuilder.contentType(MediaType.valueOf(file.getValue().getContentType()));
        }
        if (file.getValue().getOriginalFilename() != null) {
          partBuilder.filename(file.getValue().getOriginalFilename());
        }
      }

      return requestBodySpec.body(BodyInserters.fromMultipartData(multipartBodyBuilder.build()));
    } catch (Exception e) {
      log.error(e.getMessage(), e);
      throw new BadGatewayException("An error occurred while processing the request");
    }
  }

  protected MultiValueMap<String, String> getQueryParams(HttpServletRequest request) {
    if (request.getQueryString() != null && !request.getQueryString().isEmpty()) {
      return UriComponentsBuilder.fromUriString("?" + request.getQueryString())
          .build()
          .getQueryParams();
    } else {
      return new LinkedMultiValueMap<>();
    }
  }

  protected ResponseBodyEmitter emitResponseBody(
      ResponseEntity<Flux<DataBuffer>> responseEntityFlux) {
    ResponseBodyEmitter responseBodyEmitter =
        new ResponseBodyEmitter(Duration.ofMinutes(5).toMillis());

    if (responseEntityFlux.hasBody()) {
      responseEntityFlux
          .getBody()
          .publishOn(Schedulers.boundedElastic(), 8)
          .doOnDiscard(DataBuffer.class, DataBufferUtils::release)
          .subscribe(
              dataBuffer -> {
                try {
                  byte[] bytes = new byte[dataBuffer.readableByteCount()];
                  dataBuffer.read(bytes);
                  responseBodyEmitter.send(bytes);
                } catch (IOException e) {
                  log.error(e.getMessage(), e);
                  throw new UncheckedIOException(e);
                } finally {
                  DataBufferUtils.release(dataBuffer);
                }
              },
              responseBodyEmitter::completeWithError,
              responseBodyEmitter::complete);
    } else {
      responseBodyEmitter.complete();
    }

    return responseBodyEmitter;
  }

  protected void applyAuthScheme(
      Route route, HttpHeaders headers, Map<String, List<String>> queryParameters)
      throws BadGatewayException {
    if (route.getAuth() != null) {
      try {
        Map<String, List<String>> authHeaders = new LinkedHashMap<>();
        route
            .getAuth()
            .decrypt(encryptor::decrypt)
            .apply(applicationContext, authHeaders, queryParameters);
        authHeaders.forEach((name, values) -> values.forEach(value -> headers.add(name, value)));
      } catch (Exception e) {
        log.error(e.getMessage(), e);
        throw new BadGatewayException("An error occurred during authentication");
      }
    }
  }

  protected String getSubPath(Route route, Optional<String> subPath) throws BadGatewayException {
    if (subPath.isPresent()) {
      if (!route.allowsSubpaths()) {
        throw new BadGatewayException(
            String.format("Route '%s' does not allow sub-paths", route.getId()));
      }
      return subPath.get();
    } else {
      return "";
    }
  }

  /**
   * Adds the user as an HTTP header, if it exists.
   *
   * @param userDetails the {@link UserDetails} of the current user.
   * @param headers the {@link HttpHeaders}.
   */
  private void addForwardedUserHeader(UserDetails userDetails, HttpHeaders headers) {
    if (userDetails != null && StringUtils.hasText(userDetails.getUsername())) {
      log.debug("Route accessed by user: '{}'", userDetails.getUsername());
      headers.add(HEADER_X_FORWARDED_USER, userDetails.getUsername());
    }
  }

  /**
   * Returns the allowed HTTP headers only for the given request.
   *
   * @param request the {@link HttpServletRequest}.
   * @return an {@link HttpHeaders}.
   */
  private HttpHeaders filterRequestHeaders(HttpServletRequest request) {
    return filterHeaders(
        Collections.list(request.getHeaderNames()),
        ALLOWED_REQUEST_HEADERS,
        (String name) -> Collections.list(request.getHeaders(name)));
  }

  /**
   * Returns the allowed HTTP headers only for the given response headers.
   *
   * @param responseHeaders the {@link HttpHeaders}.
   * @return an {@link HttpHeaders}.
   */
  private HttpHeaders filterResponseHeaders(HttpHeaders responseHeaders) {
    return filterHeaders(
        responseHeaders.headerNames(), ALLOWED_RESPONSE_HEADERS, responseHeaders::get);
  }

  /**
   * Filters the given HTTP headers.
   *
   * @param names the header names.
   * @param allowedHeaders the allowed headers.
   * @param valueGetter the function for retrieving the value for a header name.
   * @return an {@link HttpHeaders}.
   */
  private HttpHeaders filterHeaders(
      Iterable<String> names,
      Collection<String> allowedHeaders,
      Function<String, List<String>> valueGetter) {
    HttpHeaders headers = new HttpHeaders();
    names.forEach(
        (String name) -> {
          String lowercaseName = name.toLowerCase();
          if (!allowedHeaders.contains(lowercaseName)) {
            log.debug("Blocked header: '{}'", name);
            return;
          }
          List<String> values = valueGetter.apply(name);
          headers.addAll(name, values);
        });
    return headers;
  }
}
