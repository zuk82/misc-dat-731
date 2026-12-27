#!/usr/bin/env bash
# Only the brand-new AVD created by hosted-emulator.sh. Store no hierarchy or app data.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && $(adb -e shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
api=$(adb -e shell getprop ro.build.version.sdk | tr -d '\r')
[[ "$api" == "$AVD_API" ]]
app=com.example.asu.qxpdjj
apk=app/build/outputs/apk/debug/app-debug.apk
mkdir -p device-proof
exec > >(tee -a "device-proof/$1.log") 2>&1
for key in window_animation_scale transition_animation_scale animator_duration_scale; do
    adb -e shell settings put global "$key" 0
done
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
    local variant sample apkfile output focus phase pss
    printf 'sample\tversion\tphase\ttotal_ms\tpss_kb\n' > device-proof/balanced.tsv
    sample=0
    # Same populated Room data and UI preference. Reinstall both sides for
    # each cold sample. The final candidate remains installed.
    for variant in prior updated updated prior updated prior prior updated; do
        sample=$((sample + 1))
        apkfile=$apk
        if [[ $variant == prior ]]; then apkfile="previous/$apk"; fi
        adb -e shell am force-stop "$app"
        adb -e install -r -d "$apkfile"
        preference
        adb -e shell am force-stop "$app"
        output=$(adb -e shell am start -W -n "$app/com.example.asu.MainActivity" | tr -d '\r')
        echo "$output"
        if ! grep -Eq '^LaunchState: COLD$' <<< "$output" ||
           ! grep -Fxq "Activity: $app/com.example.asu.MainActivity" <<< "$output"; then
            echo "Dropped non-cold or foreign sample $sample"
            continue
        fi
        local ms
        ms=$(awk '/^TotalTime:/{print $2}' <<< "$output")
        [[ $ms =~ ^[0-9]+$ ]] || continue
        for phase in start settled; do
            if [[ $phase == settled ]]; then sleep 5; fi
            focus=$(adb -e shell dumpsys window | grep 'mCurrentFocus=' || true)
            [[ $focus == *"$app/com.example.asu.MainActivity"* ]] || continue
            pss=$(adb -e shell dumpsys meminfo "$app" | tr -d '\r' |
                awk '/^[ ]*TOTAL[ ]+[0-9]+/ {v=$2} /^[ ]*TOTAL PSS:/ && !v {v=$3} END{print v}')
            [[ $pss =~ ^[0-9]+$ ]] || continue
            printf '%s\t%s\t%s\t%s\t%s\n' "$sample" "$variant" "$phase" "$ms" "$pss" | tee -a device-proof/balanced.tsv
        done
    done
    adb -e shell am instrument -w -e class com.example.asu.RollbackRowsTest -e fixture reupgrade \
        "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee /dev/stderr | grep -F 'OK (1 test)'
}
window() {
    local position focus
    for tick in {1..5}; do
        sleep .6
        focus=$(adb -e shell dumpsys window | grep 'mCurrentFocus=' || true)
        if [[ "$focus" != *"$app"* ]]; then
            echo "$1 waiting for foreground" >&2
            continue
        fi
        adb -e shell rm -f /sdcard/asu-ui.xml
        if timeout 12 adb -e shell uiautomator dump /sdcard/asu-ui.xml >/dev/null &&
            position=$(adb -e exec-out cat /sdcard/asu-ui.xml | python3 tools/window-proof.py "$1" "$2"); then
            echo "$position"
            return
        fi
    done
    adb -e exec-out screencap -p > "device-proof/$1-failed.png"
    return 1
}
capture() {
    window "$1" "${2:-homeWordmark}" >/dev/null
    adb -e exec-out screencap -p > "device-proof/$1.png"
    python3 tools/ui-proof.py "$1"
}
tap() {
    local pos
    pos=$(window tap "$1")
    adb -e shell input tap $pos
}
theme() {
    tap btnActionSettings
    tap catGeneral
    tap "$1"
    window selected "$1"
    adb -e shell input keyevent BACK
    window settings catGeneral
    adb -e shell input keyevent BACK
    window home homeWordmark
}
preference() {
    adb -e shell run-as "$app" cat shared_prefs/asu_ui.xml | grep -F 'name="theme_mode" value="1"' >/dev/null
    echo "PASS persisted light setting"
}
if [[ "$1" == upgrade ]]; then
    [[ "$api" == 29 ]]
    adb -e install "previous/$apk"
    start baseline
    capture baseline
    theme Terang
    adb -e shell am force-stop "$app"
    adb -e shell run-as "$app" mkdir -p files
    adb -e shell run-as "$app" touch files/upgrade-marker
    for phase in upgrade rollback reupgrade; do
        if [[ "$phase" == rollback ]]; then
            adb -e install -r -d "previous/$apk"
        else
            adb -e install -r "$apk"
        fi
        adb -e shell run-as "$app" ls files/upgrade-marker
        start "$phase"
        capture "$phase"
        preference
        if [[ "$phase" != rollback ]]; then
            adb -e install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
            adb -e shell am instrument -w -e class com.example.asu.RollbackRowsTest -e fixture "$phase" \
              "$app.test/androidx.test.runner.AndroidJUnitRunner" | tee /dev/stderr | grep -F 'OK (1 test)'
            echo "PASS T40 $phase 12 tasks and 12 shell journals"
        fi
        adb -e shell am force-stop "$app"
    done
    measure
    adb -e shell am force-stop "$app"
    exit 0
fi
adb -e install -r "$apk"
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
swipe() {
    window before-swipe homeWordmark
    [[ "$w" -gt 0 && "$h" -gt "$w" ]]
    echo "gesture $1 width=$w height=$h x=$((w*86/100))..$((w*10/100)) y=$((h*45/100))"
    adb -e shell input touchscreen swipe "$((w*86/100))" "$((h*45/100))" "$((w*10/100))" "$((h*45/100))" 540
    capture "$1" etMessage
}
swipe swipe
adb -e shell settings put system accelerometer_rotation 0
if [[ "$api" == 29 ]]; then
    adb -e shell input keyevent BACK
    theme Gelap
    swipe dark
else
    adb -e shell input keyevent BACK
    swipe repeat
    adb -e shell cmd uimode night yes
    capture dark etMessage
fi
adb -e shell settings put system user_rotation 1
sleep 2
capture night-landscape etMessage
adb -e shell settings put system user_rotation 0
sleep 2
capture dark-return etMessage
if [[ "$api" == 29 ]]; then
    adb -e shell input keyevent BACK
    theme Terang
    swipe restored
else
    adb -e shell cmd uimode night no
    capture restored etMessage
fi
adb -e shell settings put system font_scale 1.30
sleep 2
capture font130 etMessage
adb -e shell settings put system font_scale 1.0
adb -e shell am force-stop "$app"
cat device-proof/startup.txt
