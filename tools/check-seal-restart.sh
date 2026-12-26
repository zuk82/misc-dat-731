#!/usr/bin/env bash
set -euo pipefail
[[ $(adb -e shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
pkg=com.example.asu.qxpdjj
id=seal-$(date +%s)-$$
for phase in write read; do
    adb -e shell am force-stop "$pkg"
    adb -e shell am instrument -w -e class com.example.asu.chat.SealRestartTest \
        -e fixture "$id" -e phase "$phase" "$pkg.test/androidx.test.runner.AndroidJUnitRunner" |
        tee /dev/stderr | grep -F 'OK (1 test)'
done
