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
package org.hisp.dhis.webapi.controller.user;

import static org.hisp.dhis.http.HttpAssertions.assertStatus;

import org.hisp.dhis.common.CodeGenerator;
import org.hisp.dhis.http.HttpStatus;
import org.hisp.dhis.test.webapi.H2ControllerIntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

/**
 * Passkeys are off by default. Apps use the status 404 to find that out.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Transactional
class MePasskeyDisabledControllerTest extends H2ControllerIntegrationTestBase {

  @Test
  void testAllEndpointsAreNotFound() {
    String uid = CodeGenerator.generateUid();

    assertStatus(HttpStatus.NOT_FOUND, GET("/me/passkeys"));
    assertStatus(HttpStatus.NOT_FOUND, POST("/me/passkeys/options"));
    assertStatus(HttpStatus.NOT_FOUND, POST("/me/passkeys", "{'label':'a','credential':{}}"));
    assertStatus(HttpStatus.NOT_FOUND, PUT("/me/passkeys/" + uid + "/label", "{'label':'a'}"));
    assertStatus(HttpStatus.NOT_FOUND, DELETE("/me/passkeys/" + uid));
    assertStatus(HttpStatus.NOT_FOUND, POST("/me/reauthenticate/password", "{'password':'a'}"));
    assertStatus(HttpStatus.NOT_FOUND, POST("/me/reauthenticate/passkey/options"));
    assertStatus(HttpStatus.NOT_FOUND, POST("/me/reauthenticate/passkey", "{}"));
    String user = createUserWithAuth("alice").getUid();
    assertStatus(HttpStatus.NOT_FOUND, GET("/users/" + user + "/passkeys"));
    assertStatus(HttpStatus.NOT_FOUND, DELETE("/users/" + user + "/passkeys"));
    assertStatus(HttpStatus.NOT_FOUND, DELETE("/users/" + user + "/passkeys/" + uid));
  }
}
