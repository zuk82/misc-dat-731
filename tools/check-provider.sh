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
# A cold launch receipt does not imply that the bootstrap has finished.
foreground() {
    timeout 6 adb -e shell dumpsys activity activities | python3 tools/terminal-state.py activities ||
        timeout 6 adb -e shell dumpsys activity top | python3 tools/terminal-state.py top || return 1
    timeout 8 adb -e shell dumpsys window | python3 tools/terminal-focus.py
}
same_terminal() {
    local now
    now=$(timeout 5 adb -e shell pidof com.termux | tr -d '\r') || return 1
    [[ $now =~ ^[0-9]+$ && $now == "$input_host" ]] && foreground
}
ready() {
    local xml=/sdcard/asu-h09.xml
    local blocked=0
    foreground || blocked=1
    local host reader=""
    if [[ -n ${fifo_reader:-} ]]; then
        reader=$(fifo_child) || return 1
        [[ $reader == "$fifo_reader" ]] || return 1
    fi
    host=$(timeout 5 adb -e shell pidof com.termux | tr -d '\r') || blocked=1
    timeout 5 adb -e shell ps -A -o PID,PPID,NAME | python3 tools/terminal-state.py process "$host" "$reader" || blocked=1
    timeout 6 adb -e shell dumpsys window policy | python3 tools/terminal-state.py screen || blocked=1
    timeout 5 adb -e shell rm -f "$xml" || return 1
    timeout 15 adb -e shell uiautomator dump "$xml" >/dev/null || { echo 'H09 dump=false'; return 1; }
    timeout 5 adb -e exec-out cat "$xml" | python3 tools/terminal-ready.py || return 1
    (( blocked == 0 )) || return 1
    input_host=$host
    same_terminal
}
typed=0
source tools/terminal-bootstrap.sh
lifecycle() {
    local report
    local dir="${H09_PROOF_DIR:-device-proof}"
    mkdir -p "$dir"
    if ! report=$(timeout 5 adb -e logcat -b events -d -v brief am_crash:V am_anr:V am_proc_died:V am_kill:V am_proc_start:V '*:S' 2>/dev/null | python3 tools/terminal-events.py); then
        report='H09 lifecycle unavailable'
    fi
    printf '%s\n' "$report" | tee -a "$dir/lifecycle.txt"
}
if ! await_bootstrap; then
    # Diagnostics cannot turn a failed bootstrap into a successful scenario.
    lifecycle
    exit 1
fi
terminal() {
    local deadline=$((SECONDS+85)) n=0 input_host=""
    until ready; do
        n=$((n+1))
        echo "H09 not ready attempt=$n"
        if (( n >= 8 || SECONDS >= deadline )); then exit 1; fi
        # A dialog or failed focus check never triggers a relaunch.
        sleep 3
    done
    (( SECONDS < deadline )) || exit 1
    typed=1
    adb -e shell "input text '$1'" || exit 1
    # Never submit to a replacement process or retry a partially typed line.
    same_terminal || { echo "H09 terminal changed before Enter"; exit 1; }
    adb -e shell input keyevent ENTER || exit 1
    sleep 2
}
terminal 'mkdir%s-p%s.termux'
terminal 'echo%s>>%s.termux/termux.properties'
terminal 'echo%sallow-external-apps=true%s>>%s.termux/termux.properties'
terminal 'echo%skenari%s>%sasu-proof.txt'
terminal 'cp%sasu-proof.txt%sasu-copy.txt'
terminal 'echo%sberbeda%s>%sasu-other.txt'
terminal 'mkfifo%sasu-fifo'
adb -e shell am force-stop com.termux
adb -e shell am start -W -n com.termux/.app.TermuxActivity
sleep 4
adb -e shell pm grant "$app" "$perm"
trap 'adb -e shell pm revoke "$app" "$perm" || true' EXIT
# Run independent cases with errexit active inside each subshell. A function
# used directly in an "if" would silently disable its internal set -e checks.
failed=0
scenario() {
    local label="$1" status
    shift
    set +e
    ( set -e; "$@" )
    status=$?
    set -e
    if ((status)); then
        echo "FAIL $label rc=$status" | tee -a device-proof/provider.txt
        failed=1
    else
        echo "PASS $label" | tee -a device-proof/provider.txt
    fi
}
instrument() {
    adb -e shell am force-stop "$app"
    timeout 170 adb -e shell am instrument -w -e class com.example.asu.ProviderDeviceTest \
        -e fixture h09 -e phase "$1" "$app.test/androidx.test.runner.AndroidJUnitRunner" |
        tee /dev/stderr | grep -F "OK (1 test)"
}
diagnose() {
    instrument legacy
    adb -e shell run-as "$app" cat files/provider-stage.txt | tr -d '\r' |
        grep -Ex 'WO013 stage=[a-z_]+ exit=[0-9]+' | tee device-proof/provider-stage.txt
}
effects() {
    instrument workflow
    adb -e shell pm revoke "$app" "$perm"
    instrument without-grant
    adb -e shell pm grant "$app" "$perm"
    instrument evidence
    echo 'PASS E1 hidden across restart without RUN_COMMAND, exact identities verified after regrant' | tee device-proof/consent.txt
    local boot new
    boot=$(adb -e shell cat /proc/sys/kernel/random/boot_id)
    adb -e reboot
    sleep 4
    timeout 150 adb -e wait-for-device
    for tick in {1..90}; do
        [[ $(adb -e shell getprop sys.boot_completed | tr -d '\r') == 1 ]] && break
        sleep 2
    done
    new=$(adb -e shell cat /proc/sys/kernel/random/boot_id)
    [[ -n "$new" && -n "$boot" && "$new" != "$boot" ]]
    adb -e shell input keyevent KEYCODE_WAKEUP
    adb -e shell wm dismiss-keyguard
    instrument withdrawn
    echo "PASS H09 create update copy compare delete, precondition conflict, already satisfied, four D/E1 results, two restarts, recheck, revoke, three retained after reboot" | tee device-proof/effects.txt
}
scenario lease instrument lease
scenario legacy diagnose
scenario workflow effects
probe26() {
    local method=$1 state=cold
    if [[ $method == stopped26 ]]; then
        adb -e shell am force-stop com.termux
        state=force-stopped
        [[ -z $(adb -e shell pidof com.termux || true) ]]
    elif [[ -n $(adb -e shell pidof com.termux || true) ]]; then
        state=idle
    fi
    echo "TERM26 $method initial=$state" | tee "device-proof/$method.txt"
    instrument "$method"
    adb -e shell run-as "$app" cat "files/$method.txt" | tr -d '\r' |
        grep -Ex "TERM26 $method status=[A-Z_]+ ms=[0-9]+" | tee -a "device-proof/$method.txt"
}
scenario cold26 probe26 cold26
scenario stopped26 probe26 stopped26
resume_read() {
    # Reboot ended the Termux foreground service. Reopen the controlled
    # provider explicitly, as for the other post-reboot interruption tests.
    adb -e shell am start -W -n com.termux/.app.TermuxActivity
    sleep 3
    instrument resume-read
}
scenario yesterday resume_read
scenario terminal-r1 instrument terminal-r1
# Observe the actual direct-exec child before interrupting either process.
# A queued Room row alone is not evidence of external process start.
fifo_child() {
    timeout 6 adb -e shell ps -A -w -o PID,ARGS | tr -d '\r' |
        awk '/sha256sum .*asu-fifo/ {print $1}'
}
interrupt() {
    local step="start-$1" runner pid=""
    local existing
    existing=$(fifo_child) || return 1
    [[ -z $existing ]] || { echo "H09 previous FIFO still active"; return 1; }
    timeout 40 adb -e shell am instrument -w -e class com.example.asu.ProviderDeviceTest \
        -e fixture h09 -e phase "$step" "$app.test/androidx.test.runner.AndroidJUnitRunner" \
        >"$RUNNER_TEMP/$step.log" 2>&1 &
    runner=$!
    for n in {1..35}; do
        pid=$(fifo_child)
        [[ -z $pid ]] || break
        sleep 0.4
    done
    if ! [[ $pid =~ ^[0-9]+$ ]]; then
        tail -20 "$RUNNER_TEMP/$step.log"
        echo "Expected exactly one blocked sha256sum child"
        return 1
    fi
    if [[ $1 == revoke ]]; then
        adb -e shell pm revoke "$app" "$perm"
    elif [[ $1 == provider ]]; then
        adb -e shell am force-stop com.termux
    fi
    adb -e shell am force-stop "$app"
    wait "$runner" || true # instrumentation is deliberately killed
    [[ -z $(adb -e shell pidof "$app" || true) ]]
    if [[ $1 != provider ]]; then
        [[ $(fifo_child) == "$pid" ]]
        adb -e shell am start -W -n com.termux/.app.TermuxActivity
        local fifo_reader="$pid"
        terminal 'echo%skenari%s>%sasu-fifo'
    fi
    for n in {1..12}; do
        [[ -n $(fifo_child) ]] || break
        sleep 0.5
    done
    [[ -z $(fifo_child) ]]
    adb -e shell am instrument -w -e class com.example.asu.ProviderDeviceTest \
        -e fixture h09 -e phase "recover-$step" "$app.test/androidx.test.runner.AndroidJUnitRunner" |
        tee /dev/stderr | grep -F 'OK (1 test)'
    [[ -z $(fifo_child) ]]
    echo "PASS H09 $step child observed, restart RESULT_UNKNOWN, no replay" | tee -a device-proof/h09-interrupt.txt
}
interruption() {
    adb -e shell am force-stop "$app"
    adb -e shell pm grant "$app" "$perm"
    adb -e shell am start -W -n com.termux/.app.TermuxActivity
    sleep 2
    interrupt "$1"
}
for item in appdeath late revoke provider; do
    scenario "$item" interruption "$item"
done
adb -e shell pm revoke "$app" "$perm"
trap - EXIT
lifecycle
scenario revoked instrument revoked
(( failed == 0 )) || exit 1
echo 'PASS H09 provider 0.118.3 silent exit, missing file, digest match and mismatch, independent digest, four-step comparison, adaptive copies 4 and 5 checks, permission revoked and no new job' | tee device-proof/h09.txt
