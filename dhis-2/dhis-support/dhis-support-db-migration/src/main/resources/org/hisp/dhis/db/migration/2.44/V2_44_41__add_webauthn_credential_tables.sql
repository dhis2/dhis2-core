-- Passkeys (WebAuthn credentials) of users. DHIS2-19977

-- One row per user that has started to register a passkey. The random handle identifies the user to
-- authenticators, so that they never store the uid or username.
create table if not exists webauthn_user_entity
(
    userinfoid  bigint                      not null,
    user_handle bytea                       not null,
    created     timestamp without time zone not null,

    constraint webauthn_user_entity_pkey primary key (userinfoid),
    constraint uk_webauthn_user_entity_user_handle unique (user_handle),
    constraint fk_webauthn_user_entity_userinfoid foreign key (userinfoid)
        references userinfo (userinfoid) on delete cascade
);

create table if not exists webauthn_credential
(
    webauthn_credentialid        bigint                      not null,
    uid                          character varying(11)       not null,
    userinfoid                   bigint                      not null,
    credential_id                bytea                       not null,
    public_key_cose              bytea                       not null,
    signature_count              bigint                      not null default 0,
    uv_initialized               boolean                     not null,
    backup_eligible              boolean                     not null,
    backup_state                 boolean                     not null,
    transports                   character varying(255),
    aaguid                       uuid,
    attestation_object           bytea                       not null,
    attestation_client_data_json bytea,
    rp_id                        character varying(255)      not null,
    label                        character varying(100)      not null,
    created                      timestamp without time zone not null,
    last_used                    timestamp without time zone,
    suspected_clone              boolean                     not null default false,

    constraint webauthn_credential_pkey primary key (webauthn_credentialid),
    constraint uk_webauthn_credential_uid unique (uid),
    constraint uk_webauthn_credential_credential_id unique (credential_id),
    -- also the index for finding the passkeys of a user
    constraint uk_webauthn_credential_userinfoid_label unique (userinfoid, label),
    constraint fk_webauthn_credential_userinfoid foreign key (userinfoid)
        references userinfo (userinfoid) on delete cascade
);
