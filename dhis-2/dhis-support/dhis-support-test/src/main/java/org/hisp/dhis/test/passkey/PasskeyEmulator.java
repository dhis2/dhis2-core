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
package org.hisp.dhis.test.passkey;

import com.webauthn4j.converter.util.ObjectConverter;
import com.webauthn4j.data.PublicKeyCredential;
import com.webauthn4j.data.PublicKeyCredentialCreationOptions;
import com.webauthn4j.data.PublicKeyCredentialRequestOptions;
import com.webauthn4j.data.attestation.AttestationObject;
import com.webauthn4j.data.attestation.authenticator.AAGUID;
import com.webauthn4j.data.attestation.authenticator.AuthenticatorData;
import com.webauthn4j.data.client.Origin;
import com.webauthn4j.test.TestDataUtil;
import com.webauthn4j.test.authenticator.webauthn.GetAssertionRequest;
import com.webauthn4j.test.authenticator.webauthn.GetAssertionResponse;
import com.webauthn4j.test.authenticator.webauthn.MakeCredentialRequest;
import com.webauthn4j.test.authenticator.webauthn.MakeCredentialResponse;
import com.webauthn4j.test.authenticator.webauthn.NoneAttestationAuthenticator;
import com.webauthn4j.test.authenticator.webauthn.WebAuthnAuthenticatorAdaptor;
import com.webauthn4j.test.client.AuthenticationEmulationOption;
import com.webauthn4j.test.client.ClientPlatform;
import com.webauthn4j.test.client.RegistrationEmulationOption;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.UUID;
import lombok.Setter;
import lombok.experimental.Accessors;

/**
 * A browser with an authenticator in it, for tests. Takes the options and returns the credentials
 * as the JSON that browsers use.
 *
 * <p>Holds one passkey per user. By default it behaves like a phone that synchronizes passkeys: the
 * user is always verified and the signature counter is always zero. The setters make it misbehave.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Setter
@Accessors(chain = true)
public class PasskeyEmulator {

  public static final UUID AAGUID_VALUE = UUID.fromString("08987058-cadc-4b81-b6e1-30de50dcbe96");

  private static final int FLAGS_OFFSET = 32;

  /** The address the user sees in the browser. */
  private String origin;

  /** Whether the user entered a PIN or used biometrics. */
  private boolean userVerified = true;

  private boolean backupEligible = true;
  private boolean backedUp = true;
  private int signatureCount = 0;

  /** Returned on sign-in instead of the user handle the passkey was created with. */
  private byte[] fakeUserHandle;

  private final ObjectConverter converter = new ObjectConverter();
  private final Authenticator authenticator = new Authenticator();

  public PasskeyEmulator(String origin) {
    this.origin = origin;
  }

  /** Does the same as {@code navigator.credentials.create()}. */
  public String create(String creationOptions) {
    PublicKeyCredentialCreationOptions options =
        converter
            .getJsonMapper()
            .readValue(creationOptions, PublicKeyCredentialCreationOptions.class);
    var credential = browser().create(options);
    return toJson(
        credential,
        """
        "attestationObject":"%s","transports":["internal","hybrid"]"""
            .formatted(encode(credential.getResponse().getAttestationObject())),
        credential.getResponse().getClientDataJSON());
  }

  /** Does the same as {@code navigator.credentials.get()}. */
  public String get(String requestOptions) {
    PublicKeyCredentialRequestOptions options =
        converter
            .getJsonMapper()
            .readValue(requestOptions, PublicKeyCredentialRequestOptions.class);
    var credential = browser().get(options);
    var response = credential.getResponse();
    byte[] userHandle = fakeUserHandle == null ? response.getUserHandle() : fakeUserHandle;
    return toJson(
        credential,
        """
        "authenticatorData":"%s","signature":"%s","userHandle":"%s\""""
            .formatted(
                encode(response.getAuthenticatorData()),
                encode(response.getSignature()),
                encode(userHandle)),
        response.getClientDataJSON());
  }

  private ClientPlatform browser() {
    return new ClientPlatform(
        new Origin(origin), new WebAuthnAuthenticatorAdaptor(authenticator, converter));
  }

  private static String toJson(PublicKeyCredential<?, ?> credential, String response, byte[] data) {
    return """
        {"id":"%1$s","rawId":"%1$s","type":"public-key","authenticatorAttachment":"platform",
         "clientExtensionResults":{},"response":{"clientDataJSON":"%2$s",%3$s}}"""
        .formatted(encode(credential.getRawId()), encode(data), response);
  }

  private static String encode(byte[] bytes) {
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private byte flags() {
    int flags = AuthenticatorData.BIT_UP;
    flags |= userVerified ? AuthenticatorData.BIT_UV : 0;
    flags |= backupEligible ? AuthenticatorData.BIT_BE : 0;
    flags |= backedUp ? AuthenticatorData.BIT_BS : 0;
    return (byte) flags;
  }

  /** The emulator of webauthn4j does not let tests choose the flags and the counter. */
  private class Authenticator extends NoneAttestationAuthenticator {

    Authenticator() {
      super(new AAGUID(AAGUID_VALUE));
    }

    @Override
    public MakeCredentialResponse makeCredential(
        MakeCredentialRequest request, RegistrationEmulationOption option) {
      MakeCredentialResponse response = super.makeCredential(request, option);
      var data = response.getAttestationObject().getAuthenticatorData();
      // There is no signature over the data when the attestation is "none"
      response.setAttestationObject(
          new AttestationObject(
              new AuthenticatorData<>(
                  data.getRpIdHash(),
                  (byte) (flags() | AuthenticatorData.BIT_AT),
                  signatureCount,
                  data.getAttestedCredentialData()),
              response.getAttestationObject().getAttestationStatement()));
      return response;
    }

    @Override
    public GetAssertionResponse getAssertion(
        GetAssertionRequest request, AuthenticationEmulationOption option) {
      GetAssertionResponse response = super.getAssertion(request, option);
      byte[] data = response.getAuthenticatorData();
      ByteBuffer.wrap(data).put(FLAGS_OFFSET, flags()).putInt(FLAGS_OFFSET + 1, signatureCount);
      byte[] signed =
          ByteBuffer.allocate(data.length + request.getHash().length)
              .put(data)
              .put(request.getHash())
              .array();
      response.setAuthenticatorData(data);
      response.setSignature(
          TestDataUtil.calculateSignature(
              lookup(response.getCredentialId()).getPrivateKey(), signed));
      return response;
    }
  }
}
