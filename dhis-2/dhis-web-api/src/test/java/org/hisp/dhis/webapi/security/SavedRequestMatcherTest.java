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
package org.hisp.dhis.webapi.security;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

/** Unit tests for {@link SavedRequestMatcher}. */
class SavedRequestMatcherTest {

  private final SavedRequestMatcher matcher = new SavedRequestMatcher();

  @ParameterizedTest
  @ValueSource(
      strings = {
        "/apps/capture",
        "/apps/dashboard/",
        "/api/apps/my-app/index.html",
        "/dhis-web-maintenance/index.html",
        "/api/auth/enrollDevice",
        "/oauth2/authorize"
      })
  void matchesIncludedPaths(String path) {
    assertTrue(matcher.matches(request(path, null)), path);
    assertTrue(matcher.matches(request(path, "document")), path);
  }

  @Test
  void doesNotMatchServiceWorkerUpdateCheck() {
    MockHttpServletRequest request = request("/apps/service-worker.js", "serviceworker");
    request.addHeader(SavedRequestMatcher.HEADER_SERVICE_WORKER, "script");

    assertFalse(matcher.matches(request));
  }

  @Test
  void doesNotMatchServiceWorkerRequestWithoutFetchMetadata() {
    MockHttpServletRequest request = request("/apps/service-worker.js", null);
    request.addHeader(SavedRequestMatcher.HEADER_SERVICE_WORKER, "script");

    assertFalse(matcher.matches(request));
  }

  @Test
  void doesNotMatchServiceWorkerRequestWithOnlyFetchMetadata() {
    assertFalse(matcher.matches(request("/apps/service-worker.js", "serviceworker")));
  }

  @Test
  void stillMatchesServiceWorkerUrlOpenedAsPage() {
    // Unchanged behaviour: only background service worker fetches are excluded
    assertTrue(matcher.matches(request("/apps/service-worker.js", "document")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"/", "/api/me", "/api/system/info", "/login/", "/favicon.ico"})
  void doesNotMatchExcludedPaths(String path) {
    assertFalse(matcher.matches(request(path, "document")), path);
  }

  @Test
  void stripsContextPath() {
    MockHttpServletRequest request = request("/dhis/apps/capture", "document");
    request.setContextPath("/dhis");

    assertTrue(matcher.matches(request));
  }

  private static MockHttpServletRequest request(String uri, String fetchDest) {
    MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
    if (fetchDest != null) {
      request.addHeader(SavedRequestMatcher.HEADER_SEC_FETCH_DEST, fetchDest);
    }
    return request;
  }
}
