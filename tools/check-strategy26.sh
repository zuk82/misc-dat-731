#!/usr/bin/env bash
# Runs only on the disposable emulator prepared by hosted-emulator.sh.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${AVD_API:-} == 33 ]]
app=com.example.asu.qxpdjj
for stage in before after; do
    adb -e shell am force-stop "$app"
    [[ -z $(adb -e shell pidof "$app" || true) ]]
    timeout 60 adb -e shell am instrument -w -e class com.example.asu.chat.StrategyRestart26Test \
        -e strategy26 "$stage" "$app.test/androidx.test.runner.AndroidJUnitRunner" |
        tee /dev/stderr | grep -F 'OK (1 test)'
done
echo 'PASS CH26 two method hints survived process death, fresh synthetic observations, paired control, simulated expiry, primary recovery, delete' | tee device-proof/strategy26.txt
