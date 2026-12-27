#!/usr/bin/env bash
# Runs WatchInstallTest on the emulator of a watch that is already up. For .github/workflows/watch.yml.
set -euo pipefail
cd "$(dirname "$0")/.."
say() { echo "::notice::$(tr '\n' ' ' <<<"$*" | cut -c1-900)"; }
fail() { echo "::error::$(tr '\n' ' ' <<<"$*" | cut -c1-3000)"; exit 1; }

curl -sfL -o radar.apk https://github.com/L0GIC0L/material-radar/releases/download/1.2.0/material-radar-wear-1.2.0.1.apk
adb push radar.apk /data/local/tmp/radar.apk
adb shell chmod 644 /data/local/tmp/radar.apk
# A watch stays out of the Wi-Fi by itself while it has another way online. AndroidWifi is the emulator's own network.
# Only root may join it; the test itself then runs without root, as on a real watch.
adb root && adb wait-for-device && sleep 3
adb shell svc wifi enable
adb shell svc data disable
for i in $(seq 45); do
  [ $((i % 10)) != 1 ] || adb shell cmd wifi connect-network AndroidWifi open || true
  bssid=$(adb shell cmd wifi status | grep -oE 'BSSID: [0-9a-f:]{17}' | head -n 1 | cut -d' ' -f2) && [ -n "$bssid" ] && break
  sleep 2
done
[ -n "${bssid:-}" ] || fail "no Wi-Fi: $(adb shell cmd wifi status) ### $(adb shell cmd wifi list-scan-results) ### $(adb logcat -d | grep -iE "wifi|wlan" | tail -n 25)"
adb unroot && adb wait-for-device && sleep 3
[ "$(adb shell id -u | tr -d '\r')" = 2000 ] || fail "still root"
# Joined is not yet online: its address and DNS come a moment later, and one of the tests asks GitHub.
for i in $(seq 30); do
  [[ "$(adb shell ping -c 1 -W 2 api.github.com 2>&1 || true)" != PING* ]] || break
  sleep 2
done
# Wireless debugging only stays on in a network that is allowed, so it is allowed right after Android has asked.
adb shell settings put global development_settings_enabled 1
adb shell settings put global adb_wifi_enabled 1
sleep 3
adb install -r app/build/outputs/apk/release/app-release.apk
adb install -r "$(find app/build/outputs/apk/androidTest -name '*.apk' | head -n 1)"
adb logcat -c
out=$(timeout 240 adb shell am instrument -w --no-hidden-api-checks -e bssid "$bssid" io.github.l0gic0l.artifacts.test/androidx.test.runner.AndroidJUnitRunner) || true
echo "$out"
log=$(adb logcat -d -s WatchTest:V AdbDebuggingManager:V adbd:V TestRunner:E AndroidRuntime:E System.err:W | grep -vE "TestRunner: .*(junit|kotlin|androidx)" | tail -n 80)
echo "$log"
grep -qE '^OK \([12] tests?\)' <<<"$out" || fail "$out ### $(tail -n 25 <<<"$log")"
say "$(adb logcat -d -s WatchTest:I | grep -o 'RESULT.*')"
