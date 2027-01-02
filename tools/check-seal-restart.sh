#!/usr/bin/env bash
set -euo pipefail
[[ $(adb -e shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
pkg=com.example.asu.qxpdjj
run_phase() {
    adb -e shell am instrument -w -e class com.example.asu.chat.SealRestartTest \
        -e fixture "$id" -e point "$point" -e phase "$1" "$pkg.test/androidx.test.runner.AndroidJUnitRunner"
}
points=(bound before intent between sealed committed)
if [[ ${1:-} == storage ]]; then points=(storage); fi
if [[ ${1:-} == reboot ]]; then points=(between); fi
for point in "${points[@]}"; do
    id=seal-$point-$(date +%s)-$$
    adb -e shell input keyevent KEYCODE_WAKEUP
    adb -e shell wm dismiss-keyguard
    run_phase write &
    writer=$!
    old=""
    for attempt in {1..60}; do
        old=$(adb -e shell run-as "$pkg" cat "files/$id" 2>/dev/null | tr -d '\r' || true)
        [[ "$old" =~ ^[0-9]+$ ]] && break
        kill -0 "$writer" || exit 1
        sleep 1
    done
    [[ "$old" =~ ^[0-9]+$ ]]
    if [[ ${1:-} == reboot ]]; then
        boot=$(adb -e shell cat /proc/sys/kernel/random/boot_id)
        adb -e reboot
        wait "$writer" || true
        sleep 3
        timeout 150 adb -e wait-for-device
        for tick in {1..90}; do
            if [[ $(adb -e shell getprop sys.boot_completed | tr -d '\r') == 1 ]]; then break; fi
            sleep 2
        done
        [[ $(adb -e shell getprop sys.boot_completed | tr -d '\r') == 1 ]]
        new=$(adb -e shell cat /proc/sys/kernel/random/boot_id)
        [[ -n "$boot" && -n "$new" && "$boot" != "$new" ]]
        adb -e shell input keyevent KEYCODE_WAKEUP
        adb -e shell wm dismiss-keyguard
        echo 'F05 Android boot identity changed while revoking'
    else
        adb -e shell am force-stop "$pkg"
        wait "$writer" || true
    fi
    run_phase read | tee /dev/stderr | grep -F 'OK (1 test)'
    echo "PASS restart $point pid=$old"
done
