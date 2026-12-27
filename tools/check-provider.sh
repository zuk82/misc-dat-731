#!/usr/bin/env bash
# Isolated, fresh CI emulator. Never configure a personal Termux installation.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && $AVD_API == 29 && $(adb -e shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
app=com.example.asu.qxpdjj
perm=com.termux.permission.RUN_COMMAND
apk="$RUNNER_TEMP/termux.apk"
! adb -e shell pm path com.termux | grep -q '^package:' || exit 2
curl -fsSL --retry 2 --max-time 100 'https://github.com/termux/termux-app/releases/download/v0.118.3/termux-app_v0.118.3%2Bgithub-debug_x86_64.apk' -o "$apk"
echo "3550e61f4d9eb49b712fd1bd9519dc37085a4d8eb597c57a340f0a64859b7144  $apk" | sha256sum -c -
adb -e install "$apk"
adb -e install -r app/build/outputs/apk/debug/app-debug.apk
adb -e install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb -e shell input keyevent KEYCODE_WAKEUP
adb -e shell wm dismiss-keyguard
adb -e shell am start -W -n com.termux/.app.TermuxActivity
sleep 22
# Window titles can be session labels. Require the actual resumed Activity
# and the visible terminal widget independently, never type into a dialog.
ready() {
    adb -e shell input keyevent KEYCODE_WAKEUP
    adb -e shell wm dismiss-keyguard
    adb -e shell dumpsys activity activities | grep -E 'ResumedActivity.*com[.]termux/' || return 1
    timeout 15 adb -e shell uiautomator dump /sdcard/asu-h09.xml >/dev/null || return 1
    adb -e exec-out cat /sdcard/asu-h09.xml | python3 tools/terminal-ready.py
}
terminal() {
    for n in 1 2 3 4; do
        if ready; then break; fi
        if [[ $n == 4 ]]; then exit 1; fi
        sleep 3
    done
    adb -e shell "input text '$1'"
    adb -e shell input keyevent ENTER
    sleep 2
}
terminal 'mkdir%s-p%s.termux'
terminal 'echo%s>>%s.termux/termux.properties'
terminal 'echo%sallow-external-apps=true%s>>%s.termux/termux.properties'
terminal 'echo%skenari%s>%sasu-proof.txt'
adb -e shell am force-stop com.termux
adb -e shell am start -W -n com.termux/.app.TermuxActivity
sleep 4
adb -e shell pm grant "$app" "$perm"
trap 'adb -e shell pm revoke "$app" "$perm" || true' EXIT
adb -e shell am instrument -w -e class com.example.asu.ProviderDeviceTest -e fixture h09 \
  "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee /dev/stderr | grep -F 'OK (1 test)'
adb -e shell pm revoke "$app" "$perm"
trap - EXIT
# Some versions omit denied permissions from dumpsys. Check the actual app UID
# after revocation, then verify the denial reaches Chat without a new job.
adb -e shell am instrument -w -e class com.example.asu.ProviderDeviceTest -e fixture h09 -e phase revoked \
  "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee /dev/stderr | grep -F 'OK (1 test)'
echo 'PASS H09 provider 0.118.3 silent exit, missing file, digest match and mismatch, independent digest, permission revoked and no new job' | tee device-proof/h09.txt
