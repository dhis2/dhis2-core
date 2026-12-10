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
package org.hisp.dhis.webapi.security.csp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.hisp.dhis.appmanager.App;
import org.hisp.dhis.appmanager.AppManager;
import org.hisp.dhis.external.conf.DhisConfigurationProvider;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.setting.SystemSettingsService;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

/**
 * Tests the CSP violation notice: the script core loads first in every app HTML page while CSP is
 * on, so the page can tell the global shell about content the policy blocked.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Transactional
class CspViolationNoticeControllerTest extends H2ControllerIntegrationTestBase {
  private static final String APP_KEY = "notice-app";

  /** Top-level pages that never have a shell above them. */
  private static final List<String> TOP_LEVEL_APP_KEYS = List.of("login", "global-shell");

  private static final String CSP = "Content-Security-Policy";
  private static final String SCRIPT_PATH = "/api/security/csp/violation-notice.js";
  private static final String META = "<head><meta name=\"dhis2-base-url\" content=\"[^\"]*\" />";

  @Autowired private AppManager appManager;
  @Autowired private DhisConfigurationProvider config;
  @Autowired private SystemSettingsService settingsService;

  private final List<String> installedKeys = new ArrayList<>();

  @BeforeEach
  void installApps() throws IOException {
    for (String key : Stream.concat(Stream.of(APP_KEY), TOP_LEVEL_APP_KEYS.stream()).toList()) {
      if (appManager.getApp(key) == null) {
        appManager.installApp(app(key));
        installedKeys.add(key);
      }
    }
    DELETE("/security/csp/apps/" + APP_KEY);
  }

  /** The Spring context is shared with other test classes: leave no installed app behind. */
  @AfterEach
  void uninstallApps() {
    for (String key : installedKeys) {
      App app = appManager.getApp(key);
      if (app != null) {
        appManager.deleteApp(app, true);
      }
    }
  }

  private static File app(String key) throws IOException {
    File zip = Files.createTempFile(key, ".zip").toFile();
    String manifest =
        """
        {"appType":"APP","short_name":"%s","name":"%s","version":"1.0.0",
         "launch_path":"index.html","plugin_launch_path":"plugin.html"}
        """
            .formatted(key, key);
    try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
      for (Map.Entry<String, String> e :
          Map.of(
                  "manifest.webapp", manifest,
                  "index.html", page("app"),
                  "plugin.html", page("plugin"),
                  "help.html", page("help"),
                  "main.js", "console.log(1)")
              .entrySet()) {
        out.putNextEntry(new ZipEntry(e.getKey()));
        out.write(e.getValue().getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
      }
    }
    return zip;
  }

  private static String page(String body) {
    return "<!doctype html><html><head><script src=\"main.js\"></script></head><body>"
        + body
        + "</body></html>";
  }

  private static String noticeTag(String entrypoint) {
    return "<script src=\""
        + SCRIPT_PATH
        + "\" data-app=\""
        + APP_KEY
        + "\" data-entrypoint=\""
        + entrypoint
        + "\"></script>";
  }

  /** The sources the policy allows for script elements: script-src, else default-src. */
  private static List<String> scriptSources(String policy) {
    List<String> scriptSrc = sources(policy, "script-src");
    return scriptSrc.isEmpty() ? sources(policy, "default-src") : scriptSrc;
  }

  private static List<String> sources(String policy, String directive) {
    for (String part : policy.split(";")) {
      String trimmed = part.trim();
      if (trimmed.startsWith(directive + " ")) {
        return List.of(trimmed.substring(directive.length()).trim().split(" "));
      }
    }
    return List.of();
  }

  private void withConfig(String key, String value, Runnable test) {
    Object original = config.getProperties().setProperty(key, value);
    try {
      test.run();
    } finally {
      if (original == null) {
        config.getProperties().remove(key);
      } else {
        config.getProperties().setProperty(key, original.toString());
      }
    }
  }

  // (a) an app page served under CSP loads the notice script first in <head>
  @ParameterizedTest
  @CsvSource({"index.html,app", "plugin.html,plugin", "help.html,*"})
  void appPage_underCsp_loadsNoticeScriptFirstInHead(String page, String entrypoint) {
    String html = GET("/apps/" + APP_KEY + "/" + page).content("text/html");

    // right after <head> and the base URL meta, before the first script of the app
    Pattern expected =
        Pattern.compile(
            META + Pattern.quote(noticeTag(entrypoint)) + "\\s*<script src=\"main\\.js");
    assertTrue(expected.matcher(html).find(), html);
  }

  // the login page and the global shell are top-level pages: no shell above them to tell
  @ParameterizedTest
  @CsvSource({"login,index.html", "login,plugin.html", "global-shell,index.html"})
  void topLevelPages_loadNoNoticeScript(String appKey, String page) {
    String html = GET("/apps/" + appKey + "/" + page).content("text/html");

    assertFalse(html.contains("violation-notice.js"), html);
    assertTrue(Pattern.compile(META + "\\s*<script src=\"main\\.js").matcher(html).find(), html);
  }

  @Test
  void configuredGlobalShellApp_loadsNoNoticeScript() {
    settingsService.put("globalShellAppName", APP_KEY);
    try {
      String html = GET("/apps/" + APP_KEY + "/index.html").content("text/html");
      assertFalse(html.contains("violation-notice.js"), html);
    } finally {
      settingsService.put("globalShellAppName", null);
    }
  }

  @Test
  void nonHtmlResource_isServedUnchanged() {
    assertEquals(
        "console.log(1)", GET("/apps/" + APP_KEY + "/main.js").content("application/javascript"));
  }

  // (b) the notice script is permitted by the policy the page is served with
  @Test
  void noticeScript_isSameOriginAndAllowedByServedPolicy() {
    HttpResponse page = GET("/apps/" + APP_KEY + "/index.html");
    String policy = page.header(CSP);
    String html = page.content("text/html");

    // an external, root-relative script with an empty body: the page's own origin, nothing inline
    assertTrue(html.contains(noticeTag("app")), html);
    List<String> scriptSources = scriptSources(policy);
    assertTrue(scriptSources.contains("'self'"), policy);
    assertFalse(scriptSources.contains("'unsafe-inline'"), policy);
    assertFalse(scriptSources.contains("'strict-dynamic'"), policy);

    // nosniff is set, so the script must be served with a JavaScript MIME type
    HttpResponse script = GET(SCRIPT_PATH);
    assertEquals(HttpStatus.OK, script.status());
    assertTrue(script.header("Content-Type").startsWith("application/javascript"));
  }

  @Test
  void noticeScript_staysAllowed_whenAnOverrideNarrowsScriptSrcToOtherOrigins() {
    PUT(
            "/security/csp/apps/" + APP_KEY,
            """
            {"approvalNote":"test","entrypoints":{
              "app":{"enforced":{"add":{"script-src":["https://cdn.example.org"]}}}}}
            """)
        .content(HttpStatus.OK);

    String policy = GET("/apps/" + APP_KEY + "/index.html").header(CSP);
    assertEquals(List.of("'self'", "https://cdn.example.org"), sources(policy, "script-src"));
  }

  // (c) no notice script when CSP or the notice is switched off
  @ParameterizedTest
  @ValueSource(strings = {"csp.enabled", "csp.violation.notice.enabled"})
  void appPage_hasNoNoticeScript_whenSwitchedOff(String key) {
    withConfig(
        key,
        "off",
        () -> {
          String html = GET("/apps/" + APP_KEY + "/index.html").content("text/html");
          assertFalse(html.contains("violation-notice.js"), html);
          assertTrue(Pattern.compile(META + "\\s*<script src=\"main\\.js").matcher(html).find());
        });
  }

  @ParameterizedTest
  @ValueSource(strings = {"on", "ON", "true", "TRUE"})
  void appPage_hasNoticeScript_forEveryEnabledSpelling(String value) {
    withConfig(
        "csp.violation.notice.enabled",
        value,
        () ->
            assertTrue(
                GET("/apps/" + APP_KEY + "/index.html")
                    .content("text/html")
                    .contains(noticeTag("app"))));
  }

  // (d) the served script posts the documented message, to its own origin only
  @Test
  void noticeScript_postsTheDocumentedMessageToItsOwnOrigin() {
    String script = GET(SCRIPT_PATH).content("application/javascript");

    assertTrue(script.contains("var TYPE = 'dhis2.csp.violation';"), script);
    assertTrue(script.contains("var VERSION = 1;"), script);
    assertTrue(
        script.contains(
            "{ type: TYPE, version: VERSION, app: app, entrypoint: entrypoint,"
                + " directive: directive, blocked: blocked }"),
        script);
    assertTrue(script.contains("target.postMessage(message, origin)"), script);
    assertTrue(script.contains("var origin = window.location.origin;"), script);
    assertTrue(script.contains("event.disposition !== 'enforce'"), script);
    assertFalse(script.contains("documentURI"), script);
    assertFalse(script.contains("sourceFile"), script);
  }
}
