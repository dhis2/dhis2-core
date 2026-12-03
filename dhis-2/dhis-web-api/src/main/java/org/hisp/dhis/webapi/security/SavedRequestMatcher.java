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

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Decides which unauthenticated requests are saved by the request cache, so that the user is
 * redirected back to them after a successful login.
 *
 * <p>Service worker script fetches (for example the browser's background update check of {@code
 * /apps/service-worker.js}) are never saved. Otherwise, when a session has expired, the update
 * check can become the saved request and the user is redirected to the raw service worker script
 * after logging in.
 */
public class SavedRequestMatcher implements RequestMatcher {
  private static final List<Pattern> INCLUDE_PATTERNS =
      List.of(
          Pattern.compile("^/api/apps/.+", Pattern.CASE_INSENSITIVE),
          Pattern.compile("^/apps/.+", Pattern.CASE_INSENSITIVE),
          Pattern.compile("^/dhis-web-.+", Pattern.CASE_INSENSITIVE),
          Pattern.compile("^/api/auth/enrollDevice", Pattern.CASE_INSENSITIVE),
          Pattern.compile("^/oauth2/authorize", Pattern.CASE_INSENSITIVE));

  /** Sent by browsers when fetching a service worker script. */
  static final String HEADER_SERVICE_WORKER = "Service-Worker";

  /** Fetch metadata header describing the destination of the request. */
  static final String HEADER_SEC_FETCH_DEST = "Sec-Fetch-Dest";

  private static boolean isServiceWorkerRequest(HttpServletRequest request) {
    return request.getHeader(HEADER_SERVICE_WORKER) != null
        || "serviceworker".equalsIgnoreCase(request.getHeader(HEADER_SEC_FETCH_DEST));
  }

  @Override
  public boolean matches(HttpServletRequest request) {
    String requestURI = request.getRequestURI().substring(request.getContextPath().length());
    if (INCLUDE_PATTERNS.stream().noneMatch(pattern -> pattern.matcher(requestURI).matches())) {
      return false;
    }

    return !isServiceWorkerRequest(request);
  }
}
