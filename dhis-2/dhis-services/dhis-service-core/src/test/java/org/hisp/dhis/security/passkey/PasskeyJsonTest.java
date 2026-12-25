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
package org.hisp.dhis.security.passkey;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.Set;
import org.hisp.dhis.jsontree.JsonMixed;
import org.junit.jupiter.api.Test;
import org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorTransport;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import tools.jackson.core.JacksonException;

/**
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
class PasskeyJsonTest {

  @Test
  void shouldWriteOptionsInTheFormBrowsersParse() {
    PublicKeyCredentialRequestOptions options =
        PublicKeyCredentialRequestOptions.builder()
            .challenge(new Bytes(new byte[] {(byte) 0xfb, (byte) 0xff, 1}))
            .rpId("dhis2.org")
            .timeout(Duration.ofMinutes(5))
            .userVerification(UserVerificationRequirement.REQUIRED)
            .build();

    JsonMixed json = JsonMixed.of(PasskeyJson.write(options));

    assertEquals("-_8B", json.getString("challenge").string(), "must be base64url, no padding");
    assertEquals(300_000, json.getNumber("timeout").intValue(), "must be milliseconds");
    assertEquals("dhis2.org", json.getString("rpId").string());
    assertEquals("required", json.getString("userVerification").string());
  }

  /** {@code toJSON()} also returns convenience values the server neither needs nor trusts. */
  @Test
  void shouldReadBrowserAttestationWithExtraFields() {
    PublicKeyCredential<AuthenticatorAttestationResponse> credential =
        PasskeyJson.readAttestation(
            """
            {"id":"-_8B","rawId":"-_8B","type":"public-key","authenticatorAttachment":"platform",
             "clientExtensionResults":{"credProps":{"rk":true}},
             "response":{"clientDataJSON":"AQID","attestationObject":"BAUG",
               "transports":["internal","hybrid"],"authenticatorData":"Bwg","publicKey":"CQ",
               "publicKeyAlgorithm":-7}}""");

    assertArrayEquals(new byte[] {(byte) 0xfb, (byte) 0xff, 1}, credential.getRawId().getBytes());
    assertArrayEquals(
        new byte[] {4, 5, 6}, credential.getResponse().getAttestationObject().getBytes());
    assertEquals(
        Set.of(AuthenticatorTransport.INTERNAL, AuthenticatorTransport.HYBRID),
        Set.copyOf(credential.getResponse().getTransports()));
  }

  @Test
  void shouldReadBrowserAssertion() {
    PublicKeyCredential<AuthenticatorAssertionResponse> credential =
        PasskeyJson.readAssertion(
            """
            {"id":"AQ","rawId":"AQ","type":"public-key","clientExtensionResults":{},
             "response":{"clientDataJSON":"AQID","authenticatorData":"BAUG","signature":"Bwg",
               "userHandle":"CQ"}}""");

    assertArrayEquals(new byte[] {7, 8}, credential.getResponse().getSignature().getBytes());
    assertArrayEquals(new byte[] {9}, credential.getResponse().getUserHandle().getBytes());
  }

  @Test
  void shouldRejectMalformedJson() {
    assertThrows(JacksonException.class, () -> PasskeyJson.readAssertion("{\"id\":"));
  }
}
