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
package org.hisp.dhis.webapi.security.csp.app;

import static org.hisp.dhis.external.conf.ConfigurationKey.CSP_ENABLED;
import static org.hisp.dhis.external.conf.ConfigurationKey.CSP_VIOLATION_NOTICE_ENABLED;

import javax.annotation.CheckForNull;
import lombok.RequiredArgsConstructor;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.setting.SystemSettingsProvider;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/**
 * Builds the script element that loads the CSP violation notice ({@value #SCRIPT_PATH}) first in
 * the {@code <head>} of app HTML pages, while {@code csp.enabled} and {@code
 * csp.violation.notice.enabled} are on. The login app and the global shell app ({@code
 * globalShellAppName}) get no script: they are top-level pages, so no shell above them could show
 * the notice.
 *
 * <p>The element is external and root-relative, so it always loads from the page's own origin,
 * which the app-host policy allows through {@code default-src 'self'} (or {@code script-src 'self'
 * ...}, which every override keeps). It needs no {@code 'unsafe-inline'}, nonce or hash.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Component
@RequiredArgsConstructor
public class CspViolationNotice {
  /** The route of {@link CspViolationNoticeController#script}, below the context path. */
  public static final String SCRIPT_PATH = "/api/security/csp/violation-notice.js";

  /** The key of the login app, served before login at {@code /api/apps/login/**}. */
  private static final String LOGIN_APP_KEY = "login";

  private final DhisConfigurationProvider config;
  private final SystemSettingsProvider settingsProvider;

  /**
   * The script element for an app page, or {@code null} while the notice is switched off or the
   * page is the login page or the global shell.
   *
   * @param contextPath the servlet context path of the request, for example {@code ""} or {@code
   *     /dhis}
   * @param appKey the key of the app the page belongs to
   * @param entrypoint the CSP entrypoint of the page, or {@code null} when it has none
   */
  @CheckForNull
  public String scriptTag(
      @CheckForNull String contextPath, String appKey, @CheckForNull String entrypoint) {
    if (!config.isEnabled(CSP_ENABLED)
        || !config.isEnabled(CSP_VIOLATION_NOTICE_ENABLED)
        || LOGIN_APP_KEY.equals(appKey)
        || appKey.equals(settingsProvider.getCurrentSettings().getGlobalShellAppName())) {
      return null;
    }
    StringBuilder tag = new StringBuilder("<script src=\"");
    tag.append(HtmlUtils.htmlEscape((contextPath == null ? "" : contextPath) + SCRIPT_PATH));
    tag.append("\" data-app=\"").append(HtmlUtils.htmlEscape(appKey)).append('"');
    if (entrypoint != null) {
      tag.append(" data-entrypoint=\"").append(HtmlUtils.htmlEscape(entrypoint)).append('"');
    }
    return tag.append("></script>").toString();
  }
}
