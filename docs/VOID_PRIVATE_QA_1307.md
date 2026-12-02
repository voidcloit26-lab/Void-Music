# Private signed QA 1307 — approved single-account scope

Source base fa6e11c048a6e0ed17a7f93be2c0962a1f289c44. The maintainer approved one account per device on December 2, 2026. Secondary registration and switching are excluded from the release. Preserve existing account, library, downloads, key and package. This is the intended next private QA candidate, superseding the unexecuted earlier 1307 configurations. Do not build multiple revisions under versionCode 79.

## Verification
- Local single-owner registration policy: 22/22 executed JVM checks, exact source blob f5360feaf4cb456a7cd4e17dbbe0c8b0f335b32d. Android integration not compiled locally.
- Require 241 Guardian, 60 security, at least 345 distinct Android tests including 36 mandatory methods, 8 maintenance preview and 8 report validator tests; other migration, dependency, resource, lint and artifact checks retained. Expected counts, not passed results.
- Verify package online.voidbot.music, versionCode 79, versionName 8.4.12 build#1307 and permanent signer. No automatic publication or stable update activation.

## Device acceptance
Install in place without clearing data. Check same-account re-login, activation on a clean installation, membership, owner dashboard/MFA, recovery and renewal, denial of another account on the occupied installation, favorites/playlists/history/downloads, cold/warm startup, search/playback/seek/background, Discord artwork/buttons/progress, cloud consent and export/restore, locked notification/service commands and preservation of encrypted settings. Record actual results.

No Android SDK/Gradle or connected Codemagic build control was available locally. Build and device verification pending. Maintenance preview enabled for December 3 08:30 IST; cleanup apply remains off. Public distribution, payment, production deployment and licensing/privacy clearance remain separate release gates.

## Second Codemagic attempt — portable filesystem test correction

User-provided log: dependency audit and disposable PostgreSQL stages completed, Android compilation and unit-test compilation completed, 345 tests executed with exactly one failure at ProtectedMediaPathsTest.kt:17. Release assembly and signing verification not reached. Original exact source/test blobs ded68a5caaa01ed48116d4afc834a21c19ab4b62 / eba904e3bd8c4b7e259a5918c4fd15a1fc564ffe compiled with Kotlin/JVM and a stub JUnit annotation in a local harness. Original test passes with an ordinary temporary root and fails at line 17 when java.io.tmpdir is a symlink, reproducing the reported failure. The test now compares the returned canonical destination to a canonical parent with the original fresh leaf and explicitly exercises an alias for both allowed folders. Every original rejection and preservation assertion remains. Corrected exact test blob e760d24359618064d2f1ccc9a51ea878799c3f9e passed both ordinary-root and aliased-root local runs. Production storage code unchanged; test count unchanged. Full Gradle execution and signing still required. Do not treat local harness as a full Android pass. This is a test-only correction to the unpublished candidate; previous failed attempts produced no verified APK.
