# Private signed QA 1307 — approved single-account scope

Source base fa6e11c048a6e0ed17a7f93be2c0962a1f289c44. The maintainer approved one account per device on December 2, 2026. Secondary registration and switching are excluded from the release. Preserve existing account, library, downloads, key and package. This is the intended next private QA candidate, superseding the unexecuted earlier 1307 configurations. Do not build multiple revisions under versionCode 79.

## Verification
- Local single-owner registration policy: 22/22 executed JVM checks, exact source blob f5360feaf4cb456a7cd4e17dbbe0c8b0f335b32d. Android integration not compiled locally.
- Require 241 Guardian, 60 security, at least 345 distinct Android tests including 36 mandatory methods, 8 maintenance preview and 8 report validator tests; other migration, dependency, resource, lint and artifact checks retained. Expected counts, not passed results.
- Verify package online.voidbot.music, versionCode 79, versionName 8.4.12 build#1307 and permanent signer. No automatic publication or stable update activation.

## Device acceptance
Install in place without clearing data. Check same-account re-login, activation on a clean installation, membership, owner dashboard/MFA, recovery and renewal, denial of another account on the occupied installation, favorites/playlists/history/downloads, cold/warm startup, search/playback/seek/background, Discord artwork/buttons/progress, cloud consent and export/restore, locked notification/service commands and preservation of encrypted settings. Record actual results.

No Android SDK/Gradle or connected Codemagic build control was available locally. Build and device verification pending. Maintenance preview enabled for December 3 08:30 IST; cleanup apply remains off. Public distribution, payment, production deployment and licensing/privacy clearance remain separate release gates.
