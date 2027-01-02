#!/usr/bin/env bash
# Only for a fresh, disposable hosted AVD. Never attach to a user device.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && $(adb -e shell getprop ro.kernel.qemu | tr -d '\r') == 1 ]]
app=com.example.asu.qxpdjj
board=dev.asu.sandboxboard
log="$RUNNER_TEMP/board-instrumentation.txt"
third=dev.asu.sandboxthird
adb -e install thirdboard/build/outputs/apk/debug/thirdboard-debug.apk
second=dev.asu.sandboxsecond
adb -e install secondboard/build/outputs/apk/debug/secondboard-debug.apk
adb -e install testboard/build/outputs/apk/debug/testboard-debug.apk
adb -e shell input keyevent KEYCODE_WAKEUP
adb -e shell wm dismiss-keyguard
instrument() {
    adb -e shell am instrument -w -e class com.example.asu.ExternalBoardTest \
        -e phase "$1" "$app.test/androidx.test.runner.AndroidJUnitRunner"
}
read_private() {
    adb -e shell run-as "$1" cat "files/$2" 2>/dev/null | tr -d '\r' || true
}
await_file() {
    for tick in {1..240}; do
        if [[ $(read_private "$1" "$2") == "$3" ]]; then return 0; fi
        kill -0 "$worker" 2>/dev/null || break
        sleep .25
    done
    echo "Missing $3 at $(read_private "$app" board-stage)"
    read_private "$app" board-progress
    if [[ "$2" == routes ]]; then read_private "$1" routes; fi
    tail -50 "$log"
    return 1
}
trap 'adb -e shell settings delete secure enabled_accessibility_services >/dev/null' EXIT
acknowledge() {
    adb -e shell "run-as $app sh -c 'echo $1 > files/board-ack'"
}
instrument loading >"$log" 2>&1 &
worker=$!
await_file "$app" board-stage enable-slow
adb -e shell settings put secure enabled_accessibility_services "$app/com.example.asu.accessibility.ASuAccessibilityService"
adb -e shell settings put secure accessibility_enabled 1
await_file "$second" routes "VIEW /slow"
adb -e shell am force-stop "$app"
wait "$worker" || true
adb -e shell settings delete secure enabled_accessibility_services
[[ $(read_private "$second" routes) == 'VIEW /slow' ]]
for tick in {1..40}; do
    if [[ $(read_private "$second" routes) == $'VIEW /slow\nloaded' ]]; then break; fi
    sleep .5
done
[[ $(read_private "$second" routes) == $'VIEW /slow\nloaded' ]]
echo "PASS URI still loading at caller death, receiver completed"
instrument external >"$log" 2>&1 &
worker=$!
await_file "$app" board-stage enable
# Test-device permission is granted outside the app and removed with the AVD.
adb -e shell settings put secure enabled_accessibility_services "$app/com.example.asu.accessibility.ASuAccessibilityService"
adb -e shell settings put secure accessibility_enabled 1
# External observer kills the target only after its independent durable receipt.
await_file "$second" routes $'VIEW /slow\nloaded\nVIEW /merak\nVIEW /daftar\nVIEW /merak\nVIEW /crash'
target_pid=$(adb -e shell pidof "$second" | tr -d '\r')
[[ "$target_pid" =~ ^[0-9]+$ ]]
adb -e shell am force-stop "$second"
[[ -z "$(adb -e shell pidof "$second" || true)" ]]
echo "PASS receiver force-stop pid=$target_pid after URI receipt"
acknowledge stopped
previous=""
for scenario in success none wrong delay cancel approval rotate disabled stop crash; do
    await_file "$app" board-stage "$scenario"
    if [[ "$scenario" == success ]]; then
        await_file "$board" routes $'MAIN dev.asu.sandboxboard.BoardActivity\nVIEW /kenari\nVIEW /katalog\nVIEW /katalog\nVIEW /katalog'
        await_file "$second" routes $'VIEW /slow\nloaded\nVIEW /merak\nVIEW /daftar\nVIEW /merak\nVIEW /crash'
        await_file "$third" routes $'VIEW /arsip\nVIEW /ubah\nVIEW /ubah'
        echo "PASS approved substitute after rejection, one extra exact /katalog receipt, D and E1 revoked"
        echo "PASS three approved Chat destinations and explicit replacement after verified prefix, exact independent receipts, changed destination halted continuation"
        echo "PASS chat approval, D/E1 recommendation and revocation, two receivers, no replay"
        echo "PASS explicit launch and delayed URI, exact target receipts, no duplicate"
    fi
    if [[ -n "$previous" ]]; then
        case "$previous" in
            none) expected="1 unchanged" ;;
            wrong) expected="1 wrong" ;;
            cancel|approval|stop) expected="0 ready" ;;
            *) expected="1 done" ;;
        esac
        await_file "$board" receipt "$previous $expected"
        echo "PASS external $previous receipt=$expected"
    fi
    adb -e shell am start -W -S -n "$board/.BoardActivity" --es scenario "$scenario"
    await_file "$board" receipt "$scenario 0 ready"
    acknowledge "$scenario"
    echo "PASS foreground handshake $scenario"
    previous=$scenario
done
await_file "$board" receipt "crash 1 pending"
# Cut connectivity only after durable receipt and before client observation.
adb -e shell cmd connectivity airplane-mode enable
trap 'adb -e shell cmd connectivity airplane-mode disable' EXIT
[[ $(adb -e shell settings get global airplane_mode_on | tr -d '\r') == 1 ]]
echo "F04 airplane mode on after receipt"
old=$(read_private "$app" board-ticket | head -1)
[[ "$old" =~ ^[0-9]+$ ]]
adb -e shell am force-stop "$app"
wait "$worker" || true
[[ $(read_private "$board" receipt) == "crash 1 pending" ]]
for tick in {1..60}; do
    if [[ $(read_private "$board" receipt) == "crash 1 done" ]]; then break; fi
    sleep .5
done
[[ $(read_private "$board" receipt) == "crash 1 done" ]]
adb -e shell cmd connectivity airplane-mode disable
trap - EXIT
[[ $(adb -e shell settings get global airplane_mode_on | tr -d '\r') == 0 ]]
instrument reopen | tee /dev/stderr | grep -F 'OK (1 test)'
[[ $(read_private "$board" receipt) == "crash 1 done" ]]
echo "PASS external crash pid=$old pending before kill, independently completed once, recovered unknown"
