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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.hisp.dhis.test.webapi.AuthenticationApiTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Tests that the CSP violation notice script is served through the Spring Security filter chain to
 * logged-in users only.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
class CspViolationNoticeSecurityTest extends AuthenticationApiTestBase {
  private static final String SCRIPT_PATH = "/api/security/csp/violation-notice.js";

  @Test
  void anonymousScriptRequest_isRedirectedToLogin() throws Exception {
    clearSecurityContext();

    MockHttpServletResponse response =
        mvc.perform(get(SCRIPT_PATH).header("Accept", "*/*").header("Sec-Fetch-Dest", "script"))
            .andReturn()
            .getResponse();

    assertEquals(302, response.getStatus());
    assertEquals("/login/", response.getRedirectedUrl());
  }

  @Test
  void anonymousXhrRequest_isUnauthorized() throws Exception {
    clearSecurityContext();

    MockHttpServletResponse response =
        mvc.perform(get(SCRIPT_PATH).header("X-Requested-With", "XMLHttpRequest"))
            .andReturn()
            .getResponse();

    assertEquals(401, response.getStatus());
  }

  @Test
  void loggedInUser_getsTheScript_privatelyCached() throws Exception {
    switchToNewUser("csp-notice-user");

    MockHttpServletResponse response =
        mvc.perform(get(SCRIPT_PATH).session(session)).andReturn().getResponse();

    assertEquals(200, response.getStatus());
    assertTrue(response.getContentType().startsWith("application/javascript"));
    assertTrue(response.getContentAsString().contains("dhis2.csp.violation"));
    assertEquals("max-age=3600, private", response.getHeader("Cache-Control"));
  }
}
