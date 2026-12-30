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

import javax.annotation.Nonnull;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.springframework.security.web.webauthn.api.AuthenticatorAssertionResponse;
import org.springframework.security.web.webauthn.api.AuthenticatorAttestationResponse;
import org.springframework.security.web.webauthn.api.PublicKeyCredential;
import org.springframework.security.web.webauthn.jackson.WebauthnJacksonModule;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads and writes the WebAuthn JSON types as browsers expect them ({@code
 * PublicKeyCredential.parseCreationOptionsFromJSON()} and {@code PublicKeyCredential.toJSON()}).
 *
 * <p>Spring only ships a supported Jackson 3 module for these types. The mapper is kept in this
 * class so that the rest of DHIS2 stays on Jackson 2.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class PasskeyJson {

  private static final JsonMapper MAPPER =
      JsonMapper.builder().addModule(new WebauthnJacksonModule()).build();

  private static final TypeReference<PublicKeyCredential<AuthenticatorAttestationResponse>>
      ATTESTATION = new TypeReference<>() {};

  private static final TypeReference<PublicKeyCredential<AuthenticatorAssertionResponse>>
      ASSERTION = new TypeReference<>() {};

  /** Writes creation or request options. */
  @Nonnull
  static String write(@Nonnull Object options) {
    return MAPPER.writeValueAsString(options);
  }

  /**
   * Reads the result of {@code navigator.credentials.create()}.
   *
   * @throws tools.jackson.core.JacksonException when the JSON is not such a credential
   */
  static PublicKeyCredential<AuthenticatorAttestationResponse> readAttestation(
      @Nonnull String json) {
    return MAPPER.readValue(json, ATTESTATION);
  }

  /**
   * Reads the result of {@code navigator.credentials.get()}.
   *
   * @throws tools.jackson.core.JacksonException when the JSON is not such a credential
   */
  static PublicKeyCredential<AuthenticatorAssertionResponse> readAssertion(@Nonnull String json) {
    return MAPPER.readValue(json, ASSERTION);
  }
}
