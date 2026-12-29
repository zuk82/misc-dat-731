#!/usr/bin/env bash
# Disposable GitHub runner only. Do not attach to a personal device.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && -c /dev/kvm ]]
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export ANDROID_AVD_HOME="$RUNNER_TEMP/avd"
mkdir -p "$ANDROID_AVD_HOME"
sudo chown "$(id -u)" /dev/kvm
export AVD_API="${AVD_API:-33}"
case "$AVD_API" in
    29) image='system-images;android-29;google_apis;x86_64' ;;
    33) image='system-images;android-33;default;x86_64' ;;
    *) exit 2 ;;
esac
sdkmanager --install emulator "$image" >/dev/null
echo no | avdmanager create avd -n asu_ci -k "$image" --device pixel
echo 'disk.dataPartition.size=2048M' >> "$ANDROID_AVD_HOME/asu_ci.avd/config.ini"
df -h "$ANDROID_AVD_HOME"
emulator -list-avds
emulator -accel-check
adb start-server
log="$RUNNER_TEMP/emulator.log"
boot() {
    emulator -avd asu_ci -no-window -no-audio -no-boot-anim -no-snapshot -no-metrics \
        -gpu "$1" -memory 2048 -cores 2 -camera-back none -camera-front none >"$log" 2>&1 &
    emu=$!
    for attempt in {1..100}; do
        kill -0 "$emu" 2>/dev/null || break
        if [[ $(timeout 4 adb -e shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then
            return 0
        fi
        sleep 2
    done
    grep -Ei 'error|panic|fatal|space|unsupported|failed|not found' "$log" | tail -20 || true
    kill "$emu" 2>/dev/null || true
    wait "$emu" || true
    return 1
}
boot off || boot swiftshader
trap 'kill "$emu" 2>/dev/null || true' EXIT
adb -e shell settings put system screen_off_timeout 1800000
mkdir -p device-proof
failed=0
stage() {
    local name=$1
    shift
    if "$@"; then echo "PASS $name"; else
        echo "FAIL $name"
        failed=1
    fi
}
if [[ "$AVD_API" == 29 ]]; then stage upgrade tools/check-startup.sh upgrade; fi
stage navigation tools/check-startup.sh navigation
if [[ "$AVD_API" == 29 ]]; then stage provider tools/check-provider.sh; fi
if [[ "$AVD_API" == 33 ]]; then
    adb -e shell settings put system user_rotation 0
    adb -e shell settings put system font_scale 1.0
    adb -e shell cmd uimode night no
    adb -e install -r app/build/outputs/apk/debug/app-debug.apk
    adb -e install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
    stage vision bash -eo pipefail -c 'adb -e shell am instrument -w -e class com.example.asu.VisionDeviceTest com.example.asu.qxpdjj.test/androidx.test.runner.AndroidJUnitRunner | tee /dev/stderr | grep -F "OK (1 test)" && adb -e shell run-as com.example.asu.qxpdjj cat files/vision-us.txt > device-proof/vision-us.txt'
    stage restart tools/check-seal-restart.sh
    stage board bash -eo pipefail -c 'adb -e shell am instrument -w -e class com.example.asu.BoardDeviceTest \
        com.example.asu.qxpdjj.test/androidx.test.runner.AndroidJUnitRunner | tee /dev/stderr | grep -F "OK (1 test)"'
    stage external tools/check-external-board.sh
    adb -e shell am force-stop com.example.asu.qxpdjj
    adb -e shell settings delete secure enabled_accessibility_services
    stage storage tools/check-seal-restart.sh storage
    stage reboot tools/check-seal-restart.sh reboot
    stage strategy26 bash tools/check-strategy26.sh
fi
exit "$failed"
