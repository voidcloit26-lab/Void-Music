package com.mochyy.mochymusic.ui.screens.update

/** Release policy draft; maintainer must verify provider practices and retention before distribution. */
internal object VoidPolicies {
    val sections = listOf(
        "Terms of Service" to """
            VOID Music is a modified music player maintained by VOID. These terms describe access to the private VOID-hosted services, not restrictions on rights granted by open-source licenses. Invitations are issued at the maintainer's discretion, may have limited redemption slots and may expire before redemption. Access may be granted for a limited membership term or as a complimentary lifetime membership. Limited memberships expire unless renewed; lifetime memberships have no scheduled expiry but do not guarantee perpetual hosting. Access may be suspended or revoked for misuse or security reasons. The proposed annual membership price is USD 3.99, cryptocurrency only, but paid memberships are not currently offered and this app does not collect payments. No uninterrupted service is promised.

            Use the application lawfully and respect the rights of artists, rights holders and external service operators. Do not abuse hosted services, attempt unauthorized access to owner administration, submit another person's credentials or disrupt other users. These service rules do not remove your rights to inspect, modify or redistribute GPL-covered software under its license. You are responsible for the permissions and accounts you choose to connect.
        """.trimIndent(),
        "Privacy and device activation" to """
            Guardian uses a device-generated cryptographic public key, signed challenges and invitation codes to verify access. The server stores a derived device fingerprint, internal activation identifier, activation time and revocation status; invitation records use a keyed digest rather than the original code. Guardian V2 uses Clerk authentication, which may process account identifiers, verified email addresses, session identifiers and authentication factors, depending on the selected sign-in method. Owner administration requires fresh multi-factor authentication. Guardian verifies signed session credentials and device proofs; do not submit passwords or one-time authentication codes to VOID support. The device signing private key is intended to remain in Android Keystore. A signed, time-limited access lease is stored locally and bound to the authorized device and account.

            Hosting and network providers may process IP addresses, timestamps and ordinary request metadata. Guardian activation records are retained for access administration and revocation; no automatic deletion deadline for activation records has been established. Expired or fully redeemed invitations are removed during store operations. Contact the maintainer to request access information, correction or deletion where applicable. Deleting activation information may affect access. This notice describes Guardian specifically and does not claim that every third-party integration has the same data practices.
        """.trimIndent(),
        "Music, connected services and permissions" to """
            Music searches, playback, lyrics, artwork, synchronization and optional integrations may send requests to independent providers. The data involved depends on the feature and provider and can include search terms, track identifiers, network metadata, account information or listening activity. Discord Rich Presence, when enabled, can display listening information to others according to your Discord settings. Connected services operate under their own terms and privacy policies; disable or disconnect integrations you do not want to use.

            The app may store preferences, playback history, library information, cached media and downloads locally. When account synchronization or backup is used, selected library, history or settings data may also be transferred to the Guardian service. Account-bound access is required for these operations. Permissions should be granted only when needed for a feature. Music and artwork remain the property of their respective rights holders. VOID does not guarantee ownership, availability, download rights, catalog coverage or the legality of every external source. Download or share content only where you have permission.
        """.trimIndent(),
        "Access, availability and security" to """
            A valid offline access lease may remain usable while the device is disconnected, subject to its verified expiry and membership conditions. Revocation is not instantaneous offline; online validation is required to learn of server-side revocation. Reboot or loss of trusted local time state may require online verification. Reinstalling the app or clearing its data may remove the device key or local receipt and require assistance or a new invitation. Do not share unused invitation codes unless the maintainer intended them for multiple users.

            Software and hosted services may change or become unavailable. Keep backups of information you wish to retain. To the extent permitted by applicable law, the software is provided without warranties; nothing in these terms excludes rights or remedies that cannot lawfully be excluded. Security protections are not a guarantee against every vulnerability.
        """.trimIndent(),
        "Open-source rights and contact" to """
            VOID Music contains software derived from other open-source projects. Original authors retain their copyrights; VOID claims only its own original contributions and branding. The applicable licenses govern the covered code and take priority over conflicting service terms. Recipients of the APK must be provided corresponding source and build instructions as required by the GPL. Copyright notices and license information are available in this screen. Independent server credentials and private keys are not part of the app source distribution.

            For access assistance, privacy requests, copyright concerns, source requests or security reports, contact the VOID maintainer through the support contact below. Do not send passwords, private signing keys or payment details.
        """.trimIndent(),
    )
    fun fullText(): String = sections.joinToString("\n\n") { (title, body) -> title + "\n\n" + body }
}
