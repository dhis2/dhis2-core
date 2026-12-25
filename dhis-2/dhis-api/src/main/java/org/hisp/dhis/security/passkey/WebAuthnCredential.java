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

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import jakarta.persistence.UniqueConstraint;
import java.util.Date;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.Type;
import org.hisp.dhis.user.User;

/**
 * A passkey (WebAuthn public key credential) of a {@link User}.
 *
 * <p>Deliberately not metadata: it must never be exported, synchronized or copied with the user.
 *
 * @author Morten Svanæs <msvanaes@dhis2.org>
 */
@Getter
@Setter
@Entity
@Table(
    name = "webauthn_credential",
    uniqueConstraints = @UniqueConstraint(columnNames = {"userinfoid", "label"}))
public class WebAuthnCredential {

  public static final int LABEL_MAX_LENGTH = 100;

  @Id
  @GeneratedValue(strategy = GenerationType.SEQUENCE)
  @Column(name = "webauthn_credentialid")
  private long id;

  /** Identifies the passkey in the API. */
  @Column(name = "uid", nullable = false, updatable = false, unique = true, length = 11)
  private String uid;

  /** Primary key of the {@link User} who owns the passkey. */
  @Column(name = "userinfoid", nullable = false, updatable = false)
  private long userId;

  /** The ID the authenticator gave the credential. */
  @Column(
      name = "credential_id",
      nullable = false,
      updatable = false,
      unique = true,
      columnDefinition = "bytea")
  private byte[] credentialId;

  @Column(name = "public_key_cose", nullable = false, updatable = false, columnDefinition = "bytea")
  private byte[] publicKeyCose;

  /**
   * The highest signature counter seen. Authenticators that synchronize passkeys always send zero.
   */
  @Column(name = "signature_count", nullable = false)
  private long signatureCount;

  @Column(name = "uv_initialized", nullable = false)
  private boolean uvInitialized;

  /** True if the passkey can be synchronized between devices. */
  @Column(name = "backup_eligible", nullable = false)
  private boolean backupEligible;

  /** True if the passkey was synchronized when it was last used. */
  @Column(name = "backup_state", nullable = false)
  private boolean backupState;

  /** Comma separated WebAuthn transports, for example {@code internal,hybrid}. */
  @Column(name = "transports")
  private String transports;

  /** Identifies the authenticator model. Self-declared, therefore only good for display. */
  @Type(type = "pg-uuid")
  @Column(name = "aaguid")
  private UUID aaguid;

  @Column(
      name = "attestation_object",
      nullable = false,
      updatable = false,
      columnDefinition = "bytea")
  private byte[] attestationObject;

  @Column(name = "attestation_client_data_json", updatable = false, columnDefinition = "bytea")
  private byte[] attestationClientDataJson;

  /** The relying party ID the passkey was registered for, it cannot be used for any other. */
  @Column(name = "rp_id", nullable = false, updatable = false)
  private String rpId;

  /** Name chosen by the user. */
  @Column(name = "label", nullable = false, length = LABEL_MAX_LENGTH)
  private String label;

  @Column(name = "created", nullable = false, updatable = false)
  @Temporal(TemporalType.TIMESTAMP)
  private Date created;

  @Column(name = "last_used")
  @Temporal(TemporalType.TIMESTAMP)
  private Date lastUsed;

  /** True if a signature counter went backwards, a sign that the private key was copied. */
  @Column(name = "suspected_clone", nullable = false)
  private boolean suspectedClone;
}
