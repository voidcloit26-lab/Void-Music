#!/usr/bin/env bash
# Build-only; no deployment, no Guardian runtime changes.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
output="${1:?Specify a new absolute output directory}"
case "$output" in /*) ;; *) echo "Absolute output required" >&2; exit 1;; esac
test ! -e "$output"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
pin=621149c4ebaeeea844d6f43098687c73c4d370a3
git init "$work/upstream"
git -C "$work/upstream" fetch --depth 1 https://github.com/android/keyattestation.git "$pin"
git -C "$work/upstream" checkout --detach FETCH_HEAD
test "$(git -C "$work/upstream" rev-parse HEAD)" = "$pin"
cp "$here/VoidVerifier.kt" "$work/upstream/src/main/kotlin/VoidVerifier.kt"
cat >> "$work/upstream/build.gradle.kts" <<'GRADLE'

tasks.register<Copy>("voidVerifierRuntime") {
    dependsOn(tasks.named("jar"))
    from(tasks.named("jar"))
    from(configurations.runtimeClasspath)
    into(layout.buildDirectory.dir("void-verifier-runtime"))
    duplicatesStrategy = DuplicatesStrategy.FAIL
}
GRADLE
(
    cd "$work/upstream"
    ./gradlew --no-daemon test voidVerifierRuntime
)
mkdir "$output"
cp "$work/upstream/build/void-verifier-runtime/"*.jar "$output/"
printf '%s\n' "$pin" > "$output/UPSTREAM_COMMIT.txt"
(
    cd "$output"
    shasum -a 256 ./*.jar > SHA256SUMS.txt
)
echo "Verifier build completed; deployment and real-device evidence remain separate requirements."
