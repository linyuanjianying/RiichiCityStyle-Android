#!/usr/bin/env bash
# Local-only release check. Run with bash from this checkout.
set -euo pipefail
umask 077
root=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd -P)
cd -- "$root"
if (( $# > 1 )) || { (( $# == 1 )) && [[ $1 != --quick ]]; }; then
    echo 'Usage: bash tools/verify-manager-25.sh [--quick]' >&2
    exit 2
fi
mkdir -p build
out=$(mktemp -d build/handoff25-XXXXXX)
j=app/src/main/java/dev/riichistyle/manager
printf 'JVM test log: %s/quick.log\n' "$out"
quick_check() {
    local step=$1 result=0
    shift
    printf 'Running %s\n' "$step"
    "$@" || result=$?
    printf '%s exit=%d\n' "$step" "$result"
    return "$result"
}
{
    quick_check javac javac --release 8 -encoding UTF-8 -d "$out" \
        "$j/PortraitPack.java" "$j/ReleaseInfo.java" tests/PortraitTest.java tests/ReleaseTest.java || exit $?
    quick_check PortraitTest java -cp "$out" dev.riichistyle.manager.PortraitTest || exit $?
    quick_check ReleaseTest java -cp "$out" dev.riichistyle.manager.ReleaseTest || exit $?
} 2>&1 | tee "$out/quick.log" || exit $?
if (( $# == 1 )); then exit 0; fi

dest=/sdcard/Download/DSH-Go
old="$dest/RiichiCityStyle-0.1.3-android.24.apk"
pin=b66e73aa37c889da2209a7ae62c8388740305d76e0447937a652d877b37f0031
python3 -B - <<'PY'
import sys
sys.path.insert(0,'tests')
import verify_manager as verify, package_manager as package
verify.require(verify.PACKAGE['versionName']=='0.1.3-android.25' and verify.PACKAGE['versionCode']=='25', 'Expected manager build 25')
print('Source inputs:', len(package.inputs()))
PY
bash -n build.sh
python3 -B tests/test_verify_manager.py -v
python3 -B tools/test_github_release.py -v
python3 -B tools/test_publish_telegram_apks.py -v
python3 -u -B tests/release_manager.py --offline-cache --previous "$old" --previous-sha256 "$pin" --out "$dest"
(cd -- "$dest" && sha256sum --check RiichiCityStyle-0.1.3-android.25-SHA256SUMS.txt)
