#!/bin/sh
# Fails unless the iOS and Android pins name the same SQLite release.
#
# Each platform's tests compare the engine with its own runtime constants.
# Comparing the constants across platforms catches a bump to only one side.
# Verify the AAR bytes as well so a changed digest in the lock is caught here.
set -eu

if [ "$#" -gt 1 ]; then
    echo "usage: check-pins.sh [path-to-aar]" >&2
    exit 2
fi

root=$(dirname "$0")/..
lock=$root/curlew-sqlite.lock.json
swift=$root/ios/CurlewSQLiteIdentity.swift
kotlin=$root/android/curlewsqlite/src/main/kotlin/com/curlewlabs/sqlite/CurlewSQLiteIdentity.kt

failed=0

# The single value `sed -n <script>` prints from a file, or a failure naming it.
one() {
    found=$(sed -n "$2" "$1")
    if [ "$(printf '%s\n' "$found" | grep -c .)" -ne 1 ]; then
        echo "check-pins: $1 does not declare $3 exactly once" >&2
        exit 1
    fi
    printf '%s\n' "$found"
}

prefix=$(jq -er '.archive.strip_prefix' "$lock")
amalgamation=${prefix#sqlite-amalgamation-}
case $amalgamation in
'' | *[!0-9]*)
    echo "check-pins: $lock names the archive directory $prefix, not sqlite-amalgamation-<release>" >&2
    exit 1
    ;;
esac
# Command substitution strips trailing newlines that Gradle would read verbatim.
if ! aar_url=$(jq -er '.sqlite_android_aar.url | strings | select(startswith("https://") and (test("[[:space:]]") | not))' "$lock"); then
    echo "check-pins: $lock requires a whitespace-free HTTPS AAR URL" >&2
    exit 1
fi
aar_name=${aar_url##*/}
aar=$(printf '%s\n' "$aar_name" | sed -n 's/^sqlite-android-\([0-9][0-9]*\)\.aar$/\1/p')
if ! aar_sha256=$(jq -er '.sqlite_android_aar.sha256 | strings | select(test("\\A[0-9a-f]{64}\\z"))' "$lock"); then
    echo "check-pins: $lock requires a lowercase AAR SHA-256 digest" >&2
    exit 1
fi
swift_floor=$(one "$swift" 's/.*minimumVersion = "\([0-9.]*\)"$/\1/p' "the version floor")
kotlin_floor=$(one "$kotlin" 's/.*minimumVersion = SQLiteEngineVersion(\([0-9]*\), \([0-9]*\), \([0-9]*\))$/\1.\2.\3/p' "the version floor")
swift_id=$(one "$swift" '/expectedSourceId = """/{n;s/^ *//p;}' "the source ID")
kotlin_id=$(one "$kotlin" '/expectedSourceId =$/{n;s/^ *"\(.*\)"$/\1/p;}' "the source ID")

# The release number SQLite's download names carry: X.Y.Z as X*1000000 +
# Y*10000 + Z*100.
encoded=$(printf '%s\n' "$swift_floor" | awk -F. '{ printf "%d%02d%02d00\n", $1, $2, $3 }')

compare() {
    if [ "$2" = "$3" ]; then
        echo "check-pins: $1: $2"
    else
        echo "check-pins: $1 differ: $2 and $3" >&2
        failed=1
    fi
}

compare "the amalgamation and the AAR releases" "$amalgamation" "$aar"
compare "the Swift and Kotlin version floors" "$swift_floor" "$kotlin_floor"
compare "the archives' release and the version floor" "$amalgamation" "$encoded"
compare "the Swift and Kotlin source IDs" "$swift_id" "$kotlin_id"

[ "$failed" -eq 0 ] || exit "$failed"

if [ "$#" -eq 1 ]; then
    aar_file=$1
else
    temp=$(mktemp -d)
    RUN_COMPLETE=0
    # macOS /bin/sh can report a stale status to EXIT after an unbound variable.
    # shellcheck disable=SC2154  # the trap assigns _trap_rc before reading it
    trap '_trap_rc=$?; [ "$RUN_COMPLETE" = 1 ] || [ "$_trap_rc" -ne 0 ] || _trap_rc=1; rm -rf "$temp"; exit "$_trap_rc"' EXIT
    aar_file=$temp/$aar_name
    # Retry transfer failures; a mismatch against the pinned digest is final.
    curl --fail --silent --show-error --location --retry 3 --retry-all-errors \
        --retry-delay 2 --connect-timeout 20 --max-time 120 \
        --output "$aar_file" "$aar_url"
fi
actual=$(shasum -a 256 <"$aar_file")
compare "the AAR's SHA-256" "$aar_sha256" "${actual%% *}"

[ "$failed" -eq 0 ] || exit "$failed"
RUN_COMPLETE=1
