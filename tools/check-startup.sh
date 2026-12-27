#!/usr/bin/env bash
# Only the brand-new AVD created by hosted-emulator.sh. Store no hierarchy or app data.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && $(adb -e shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
api=$(adb -e shell getprop ro.build.version.sdk | tr -d '\r')
[[ "$api" == "$AVD_API" ]]
app=com.example.asu.qxpdjj
apk=app/build/outputs/apk/debug/app-debug.apk
mkdir -p device-proof
adb -e shell input keyevent KEYCODE_WAKEUP
adb -e shell wm dismiss-keyguard
# Android Q UiModeManagerService ignores night changes until USER_SETUP_COMPLETE.
# Only initialize the disposable runner AVD. No app permission is changed.
if [[ "$api" == 29 ]]; then
    adb -e shell settings get secure user_setup_complete
    adb -e shell settings put secure user_setup_complete 1
    sleep 1
fi
adb -e shell cmd uimode night no
start() {
    echo "API $api $1" | tee -a device-proof/startup.txt
    adb -e shell am start -W -n "$app/com.example.asu.MainActivity" | tr -d '\r' |
        tee -a device-proof/startup.txt | grep -F 'Status: ok'
}
measure() {
    for sample in 1 2 3; do
        adb -e shell am force-stop "$app"
        start "$1-$sample"
        sleep 2
        adb -e shell dumpsys meminfo "$app" | tr -d '\r' |
            awk -v label="$1-$sample" '/^[ ]*TOTAL[ ]+[0-9]+/ {print "PSS_KB",label,$2; found=1}
               /^[ ]*TOTAL PSS:/ && !found {print "PSS_KB",label,$3}' | tee -a device-proof/startup.txt
    done
}
capture() {
    for tick in {1..5}; do
        sleep 1
        if adb -e shell uiautomator dump /sdcard/asu-ui.xml >/dev/null &&
            adb -e exec-out cat /sdcard/asu-ui.xml | grep -F "package=\"$app\"" >/dev/null; then
            case "$1" in
                swipe|night-landscape|restored|font130)
                    adb -e exec-out cat /sdcard/asu-ui.xml | grep -F ':id/etMessage"' >/dev/null || continue ;;
            esac
            adb -e exec-out screencap -p > "device-proof/$1.png"
            [[ -s "device-proof/$1.png" ]]
            python3 tools/ui-proof.py "$1" || continue
            return
        fi
    done
    echo "Missing app window: $1"
    return 1
}
if [[ "$api" == 29 ]]; then
    adb -e install "previous/$apk"
    start baseline
    capture baseline
    measure prior
    adb -e shell am force-stop "$app"
    adb -e shell run-as "$app" mkdir -p files
    adb -e shell run-as "$app" touch files/upgrade-marker
    adb -e install -r "$apk"
    adb -e shell run-as "$app" ls files/upgrade-marker
else
    adb -e install "$apk"
fi
start candidate
capture home
pid=$(adb -e shell pidof "$app")
adb -e shell input keyevent KEYCODE_HOME
sleep 1
start return
[[ -n "$pid" && "$pid" == "$(adb -e shell pidof "$app")" ]]
size=$(adb -e shell wm size | tr -d '\r' | awk 'END{print $NF}')
w=${size%x*}
h=${size#*x}
adb -e shell input swipe "$((w*82/100))" "$((h/2))" "$((w*15/100))" "$((h/2))" 380
capture swipe
adb -e shell settings put system accelerometer_rotation 0
adb -e shell settings put system user_rotation 1
adb -e shell cmd uimode night yes
adb -e shell cmd uimode night
sleep 2
capture night-landscape
adb -e shell settings put system user_rotation 0
adb -e shell cmd uimode night no
adb -e shell cmd uimode night
sleep 2
capture restored
adb -e shell settings put system font_scale 1.30
sleep 2
capture font130
adb -e shell settings put system font_scale 1.0
adb -e shell am force-stop "$app"
if [[ "$api" == 29 ]]; then
    adb -e install -r -d "previous/$apk"
    adb -e shell run-as "$app" ls files/upgrade-marker
    start rollback
    capture rollback
    adb -e shell am force-stop "$app"
    adb -e install -r "$apk"
    adb -e shell run-as "$app" ls files/upgrade-marker
    start reupgrade
    capture reupgrade
    measure updated
    adb -e shell am force-stop "$app"
fi
cat device-proof/startup.txt
