#!/bin/bash
set -euo pipefail
cd .github/scripts/health-check
app=com.thedynamiclinker.yhwh.health.mobile
clean() {
  adb -e uninstall check.health >/dev/null 2>&1 || true
  adb -e uninstall "$app" >/dev/null 2>&1 || true
}
install() {
  adb -e install -r "$RUNNER_TEMP/$1.apk"
  adb -e install -r "$RUNNER_TEMP/probe.apk"
  adb -e shell pm grant "$app" android.permission.POST_NOTIFICATIONS
}
test_phase() {
  local status
  status=$(adb -e shell am instrument -w -e phase "$1" check.health/check.health.QuietProbe)
  echo "$status"
  grep -Fq "proof=PASS $1" <<< "$status"
}
if [[ "$HEALTH_SUITE" == tools ]]; then
  cp "$RUNNER_TEMP/new.apk" yhwh-health.apk
  TEST_APP=health python3 tools.py device
  exit 0
fi
adb -e shell input keyevent KEYCODE_WAKEUP
adb -e shell wm dismiss-keyguard
clean
install new
test_phase fresh
adb -e shell pm revoke "$app" android.permission.POST_NOTIFICATIONS
test_phase appBlocked
for legacy in seed seedBlocked; do
  clean
  install old
  test_phase "$legacy"
  adb -e install -r "$RUNNER_TEMP/new.apk"
  if [[ "$legacy" == seed ]]; then test_phase upgrade; else test_phase blocked; fi
done
clean
