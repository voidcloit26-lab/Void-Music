"""Validate protected Android JUnit reports; never build, sign or deploy an APK."""
import argparse
from pathlib import Path
import xml.etree.ElementTree as ET

PACKAGE = "com.mochyy.mochymusic.guardian."
# Build 1308 executed 345 distinct methods; five new post-device-QA methods.
# This is a lower bound, not evidence of executed new Android tests.
MINIMUM_TESTS = 350
REQUIRED = {
    "GuardianAutomaticSyncConsentTest": ("staleWorkCannotRecreateConsent",),
    "AccountDatabasePlanTest": ("keepsCurrentConstructionParameters", "verifiedAccountsUseDistinctNonDestructivePlans", "rejectsUnverifiedLayout"),
    "AccountDeviceScopeTest": ("keepsLegacyIdentity", "isolatesSecondaryIdentity", "deniesInvalidSelections", "deniesMismatchedSubjectAndAccount"),
    "AccountMediaPlanTest": ("namespaceAndSessionTickets",),
    "AccountSettingsPlanTest": ("preservesLegacySettingsAndVault", "secondaryPlansDoNotShareNames", "rejectsUnverifiedSelections", "rejectsRebindingToDifferentStore", "rejectsDifferentVaultRoot", "concurrentBindingChoosesOnlyOne"),
    "AccountStorageNamespaceTest": ("existingOwnerRetainsLegacyStorageAndKey", "additionalAccountsGetDistinctPathsAndKeys", "damagedMarkerAndUnconfirmedClaimFailClosed", "selectionDoesNotAuthorizeDifferentAccount", "persistedOwnerAndEntireLayoutMustMatch", "firstClaimMustBePersistedBeforeUse", "directConstructionAndCopyValidateAccount"),
    "GuardianStartupWorkTest": ("waitsForOwnerAndRechecksAfterIntro",),
    "GuardianWorkFenceTest": ("sessionRevocationInvalidatesQueuedWork", "startupRechecksTicketEvenForSameAccount"),
    "ProtectedMediaPathsTest": ("preflightPreservesExistingMedia",),
    "ReleaseCheckClockTest": ("conservativeRounding", "ageBoundary", "rejectsBackwardOrNegativeClock", "rejectsInvalidAndOverflowedEpoch", "rejectsExpiryAtInstallerBoundary"),
    "SecretPreferencesSessionTest": ("staleSnapshotsAndWritesCannotCrossSession",),
    "SyncConsentRecordTest": ("legacyPathsStayUnchanged", "foreignOrUnknownOwnerCannotSelectConsentFile", "legacyRecordRoundTripsAndRejectsWrongAccount", "malformedAndNoncanonicalRecordsFailClosed"),
}


ADDITIONAL_REQUIRED = {
    "com.mochyy.mochymusic.playback.ProgressWakeupTest": ("signalBeforeWaitIsNotLost", "hiddenUiDoesNotKeepPollerWaitingForPlayerEvent"),
    "com.mochyy.mochymusic.discord.NativeImageChoiceTest": ("everyLegacyChoiceMapsToAvailableNativeOption", "nativeImageChoicesPreserveStaticArtAndFallbackSafely"),
    "com.mochyy.mochymusic.discord.NativePresenceMapperTest": ("nativeTrackFallbackUsesOnlySafePublicCovers",),
}


def verify(directory):
    files = sorted(Path(directory).glob("TEST-*.xml"))
    if not files:
        raise ValueError("No Android JUnit reports found")
    seen = set()
    for file in files:
        root = ET.parse(file).getroot()
        if root.tag != "testsuite":
            raise ValueError(f"Unexpected report format: {file.name}")
        cases = root.findall("testcase")
        if int(root.attrib["tests"]) != len(cases):
            raise ValueError(f"Test count mismatch: {file.name}")
        if any(int(root.attrib[k]) != 0 for k in ("failures", "errors", "skipped")):
            raise ValueError(f"Failure, error or skipped test: {file.name}")
        for case in cases:
            if any(case.find(tag) is not None for tag in ("failure", "error", "skipped")):
                raise ValueError(f"Unsuccessful testcase: {file.name}")
            class_name = case.attrib.get("classname", "")
            name = case.attrib.get("name", "").removesuffix("()")
            identity = (class_name, name)
            if not class_name or not name or identity in seen:
                raise ValueError(f"Missing or duplicate test identity: {file.name}")
            seen.add(identity)
    required = {(PACKAGE + name, method) for name, methods in REQUIRED.items() for method in methods}
    required.update((name, method) for name, methods in ADDITIONAL_REQUIRED.items() for method in methods)
    missing = sorted(required - seen)
    if missing:
        raise ValueError("Missing mandatory tests: " + ", ".join(f"{c}.{m}" for c, m in missing))
    if len(seen) < MINIMUM_TESTS:
        raise ValueError(f"Only {len(seen)} distinct tests; expected at least {MINIMUM_TESTS}")
    return len(seen), len(required)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("report_directory")
    args = parser.parse_args()
    try:
        total, required = verify(args.report_directory)
    except (OSError, ValueError, KeyError, ET.ParseError) as exc:
        parser.exit(1, f"Android QA report gate failed: {exc}\n")
    print(f"PASS: {total} distinct Android tests, {required} mandatory methods, zero failures/errors/skips")


if __name__ == "__main__":
    main()
