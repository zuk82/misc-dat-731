#!/usr/bin/env bash
# Disposable GitHub runner only. Do not attach to a personal device.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && -c /dev/kvm ]]
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
sudo chown "$(id -u)" /dev/kvm
image='system-images;android-33;google_apis;x86_64'
sdkmanager --install emulator "$image" >/dev/null
echo no | avdmanager create avd -n asu_ci -k "$image" --device pixel
emulator @asu_ci -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -cores 2 >"$RUNNER_TEMP/emulator.log" 2>&1 &
emu=$!
trap 'kill "$emu" || true' EXIT
timeout 240 adb -e wait-for-device
for attempt in {1..120}; do
    [[ $(adb -e shell getprop sys.boot_completed | tr -d '\r') == 1 ]] && break
    sleep 2
done
[[ $(adb -e shell getprop sys.boot_completed | tr -d '\r') == 1 ]]
adb -e shell settings put system screen_off_timeout 1800000
adb -e install app/build/outputs/apk/debug/app-debug.apk
adb -e install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
tools/check-seal-restart.sh
