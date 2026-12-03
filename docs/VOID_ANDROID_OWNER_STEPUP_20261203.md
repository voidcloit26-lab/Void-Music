# Android production owner step-up candidate

Production builds only: existing owner dashboard requests send the short-lived, memory-only X-VOID-Owner-Session header with a fresh Clerk JWT; unlock uses the six-digit independent authenticator code. Lock explicitly invalidates the server token; leaving the screen clears local verification. Generation fencing prevents a completed unlock from restoring a token after disposal. No failed mutation is automatically retried. Existing private/staging builds retain the Clerk MFA flow. No app layout redesign, no stored authenticator seed or owner token, no changes to normal membership sign-in.

Full Android SDK compilation and device testing remain pending. Required tests: same-session success, wrong/replayed codes, session switch/signout, screen disposal while unlock runs, 5-minute expiry, lock and replay, owner code creation/cancel/renewal, network outage. No APK or live service was generated in this source change.
