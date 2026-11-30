# Private APK hardware attestation — isolated experiment

This branch is not part of the signed staging candidate. No service route,
existing keystore alias, membership, or stored library has been changed.

The Android helper creates a separate pending P-256 key and obtains its
certificate chain for a server-derived challenge. The Python policy checks
binding to the authenticated account, Clerk session, registered device,
official application signer, verified boot, hardware security level and
possession signatures from both keys. Six unit tests exercise the policy
with synthetic trusted evidence and actual P-256 signatures.

## Integration required before enforcement

- Use a vetted Android Key Attestation certificate verifier, not client flags
  or self-reported root status. Google's guidance recommends its Kotlin
  verifier: https://developer.android.com/privacy-and-security/security-key-attestation
- Independently provision current official trust anchors and enforce the
  published revocation policy, including RKP validity and factory key rules.
  Never use client-supplied roots or trust unvalidated ASN.1 fields.
- Derive the challenge from authenticated server context and a durable,
  expiring nonce. Obtain the existing public key through existing verified
  device proof; compare its fingerprint with the stored registration.
- Consume the nonce, verify current membership and current registered device,
  and register the new key in a single database transaction. Maintain an
  authenticated, recoverable pending/committed state so an interrupted
  response cannot strand the device. Do not erase the legacy key until
  the server confirms rotation and the client has successfully reverified.
- Pin the server verifier dependency and test invalid chains, revocation,
  fake extensions, wrong challenges, replay, concurrent enrollment,
  process death, interrupted rotation and hardware compatibility.
- Test with actual signed, privately installed APKs on supported devices.
  Do not require PLAY_RECOGNIZED for a sideloaded distribution channel.
- Keep enforcement off until compatible-device and recovery behavior is
  confirmed. Local signature checks remain defense in depth, not proof of
  an unmodified client.

The Python adapter contract is not a certificate-chain validator. No
attestation status in this experiment is sufficient to issue a lease.
