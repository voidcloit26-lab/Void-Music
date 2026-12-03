# VOID Music V2 release disclosures — draft, not active terms

**Release gate:** Operator and qualified legal review required before commercial access. This draft does not amend the working V1 terms. Fill in the legal operator, support channel, applicable retention periods, data processors and applicable rights before publishing. Confirm that all commercial music and SDK integrations are permitted. Do not accept payments for unauthorized streams or downloads.

## Membership and renewal
- Annual membership is a separately administered VOID service entitlement. No in-app checkout is proposed; before any authorized paid membership, the operator must provide the final price, duration, renewal terms, cancellation/refund process and material limitations directly to the customer. No public offer is confirmed. Early renewal extends an active term; renewal after expiry begins at redemption.
- Payment is manually confirmed by the authorized adult operator. Do not send wallet seed phrases, passwords, private keys, or OTPs. No automatic charges or automatic renewal. Record the quoted amount, permitted network, payment reference, payment confirmation and membership start/end. Publish refunds and error-resolution process before collecting funds.
- Complimentary lifetime access has no scheduled membership end while the service operates. It is not a promise of perpetual service. Access may be suspended for substantiated misuse or security incidents with appropriate notice and review where feasible.
- The intended account flow supports sign-in after expiry, export of retained account metadata, and renewal; verify on the signed candidate. Define a retention/deletion schedule before launch. Do not describe permanent retention unless implemented.

## Authentication and security
- Clerk processes verified sign-in details and sessions. Guardian stores an internal account identifier, pseudonymous linked identity, device public-key fingerprint, membership and keyed recovery/invitation digests. The Android device authentication private key is intended to remain in Android Keystore; the APK distribution signing key is separate. No Clerk secret belongs in the app.
- The intended one-device policy requires successful account recovery or reviewed owner-assisted replacement. Save the recovery code securely; it is rotated upon recovery. Do not share it.
- Signed offline entitlements are bounded to 24 hours or the earlier membership expiry; a reboot may require online re-verification. Revocation of an offline device is not instantaneous. Sign-out clears access as designed but is not account deletion or library erasure; the installation retains the owner binding. Verify actual cache behavior during acceptance.
- Users must approve Android updates. A verified signed release may require an update to access the hosted service. Provide support and recovery options when verification or installation fails.

## Cloud metadata
- Cloud synchronization requires explicit user consent. The basic scope is eligible track IDs, playlist identifiers, names and order, favorites, and theme/repeat/shuffle preferences. Extended backup can also include eligible album and artist identifiers, and separately opted-in listening history (track ID, playback timestamp and played duration). Local audio, filesystem paths, provider tokens, credentials, uploaded tracks, downloaded audio and search history are excluded from these defined VOID metadata payloads. Playlist names and listening history may reveal personal information. Show unsupported entries and resolve conflicts before replacing cloud state.
- Users may export or request correction/deletion of their data. Specify retention for expired accounts, backups, transaction records and logs; retain only what is necessary and legally required.
- Hosting and independent providers may process network metadata and feature-specific information. Identify processors and provide privacy notices and contact channels; do not claim anonymity or absolute security.

## Third parties, availability and remedies
- External catalog, artwork, lyrics and Discord integration availability may change. Use providers only as authorized under their terms and rights-holder permissions. Do not guarantee every song, perpetual uptime, or permission to download.
- Explain refund, extension or other reasonable remedies for a materially unavailable paid service; applicable consumer rights cannot be waived. Avoid blanket no-refund clauses or promises of unlimited liability protection.
- Maintain the GPL notices, corresponding source and build instructions for distributed covered code. Paid hosted membership does not restrict recipients' GPL rights to inspect, modify or redistribute covered software. The operator's original branding and independent service credentials remain separate.
- Adult operator review of applicable Indian consumer, privacy, tax and cryptocurrency obligations is required before accepting payments.

## Open release fields
Legal operator identity; support contact; privacy/retention schedule; licensed provider list; payment terms and settlement verification; refund process; account deletion process; published version/effective date. No live terms or acceptance flow until these are verified.

## Private 1307 QA notice — draft, not a public policy
This build is for the maintainer's private acceptance on a supported ARM64 Android device. It connects to staging, not a production service. Payments and stable update distribution are disabled. Do not treat the candidate as a public subscription product.
- Optional VOID metadata backup is separate from Discord presence. Disabling synchronization is not deletion of existing server copies. The extended library store preserves previously saved listening history on opt-out unless separately cleared; the basic and extended stores retain revisioned empty snapshots after clear to prevent old writes resurrecting data. Clear operations do not constitute deletion of the entire account, membership, security logs, hosting backups or third-party copies.
- Discord presence is off by default in source; public artwork sharing has its own off-by-default control. When enabled, presence can disclose listening details, progress, artwork and configured links to Discord and its viewers. Independent provider features may communicate with their own services. Verify protected-build routing and actual display before public claims.
- The pinned main manifest declares internet, network, notifications, wake/boot, media and connected-device foreground services, local network/multicast, Bluetooth, local audio/storage, microphone, overlay and package-install permissions. These declarations do not establish that every feature uses them or is enabled. Explain the feature-specific need and demonstrate consent, denial behavior and no unnecessary access before release.
- Support community listed by repository: https://discord.gg/marscm. This is not a verified legal/privacy request contact. Confirm responsible operator and private support channel before publication. Do not collect account secrets in public support channels.
- No fixed account deletion period, processor log retention, backup expiry, or statutory response deadline is represented as implemented. Code cleanup is preview-only. The proposed apply job does not erase user accounts or claim history.
