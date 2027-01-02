#!/usr/bin/env bash
# Synthetic adb only. No emulator, APK, profile data or real shell input.
set -euo pipefail
source tools/terminal-bootstrap.sh
tmp=$(mktemp -d)
trap 'rm -f "$tmp/attempt" "$tmp/calls" "$tmp/lifecycle.txt"; rmdir "$tmp"' EXIT
sleep() { :; }
timeout() {
    shift
    local n
    n=$(cat "$tmp/attempt")
    echo "$*" >> "$tmp/calls"
    case "$*" in
        'adb -e shell pidof com.termux')
            echo "$((n+1))" > "$tmp/attempt"
            case "$testcase" in
                lost) return 1 ;;
                restart) (( n >= 2 )) || return 1 ;;
                ambiguous) echo '55 66'; return ;;
                timeout) return 124 ;;
            esac
            echo 55 ;;
        'adb -e shell ps -A -o PID,PPID,NAME')
            echo '55 1 com.termux'
            if [[ $testcase == slow ]] && (( n < 7 )); then return 0; fi
            echo '56 55 bash' ;;
        'adb -e shell am start -W -n com.termux/.app.TermuxActivity') return 0 ;;
        *) return 99 ;;
    esac
}
for testcase in slow restart lost ambiguous timeout typed fifo; do
    typed=0
    fifo_reader=''
    if [[ $testcase == typed ]]; then typed=1; fi
    if [[ $testcase == fifo ]]; then fifo_reader=57; fi
    echo 0 > "$tmp/attempt"
    : > "$tmp/calls"
    rc=0
    await_bootstrap > /dev/null || rc=$?
    count=$(grep -c ' am start ' "$tmp/calls" || true)
    ! grep -Eq 'input|uiautomator|force-stop' "$tmp/calls" || exit 1
    case "$testcase" in
        slow) [[ $rc == 0 && $count == 0 && $(cat "$tmp/attempt") == 7 ]] ;;
        restart) [[ $rc == 0 && $count == 1 ]] ;;
        lost) [[ $rc == 1 && $count == 1 ]] ;;
        typed|fifo) [[ $rc == 1 && ! -s "$tmp/calls" ]] ;;
        *) [[ $rc == 1 && $count == 0 ]] ;;
    esac
    echo "PASS bootstrap $testcase"
done

# Exercise the actual readiness chain through its first call with a fake
# transport. No fixture may enter a dialog, even with an interactive shell.
for testcase in visible dialog missing changed_host input_error; do
    : > "$tmp/calls"
    timeout() { shift; "$@"; }
    adb() {
        echo "$*" >> "$tmp/calls"
        case "$*" in
            '-e shell pidof com.termux')
                [[ $testcase != missing ]] || return 1
                if [[ $testcase == changed_host ]] && grep -q 'shell input text' "$tmp/calls"; then
                    echo 66
                else
                    echo 55
                fi ;;
            '-e shell ps -A -o PID,PPID,NAME') printf '55 1 com.termux\n56 55 bash\n' ;;
            '-e shell dumpsys activity activities') echo 'mResumedActivity: ActivityRecord{abc u0 com.termux/.app.TermuxActivity t2}' ;;
            '-e shell dumpsys window') echo '  mCurrentFocus=Window{abc u0 com.termux/com.termux.app.TermuxActivity}' ;;
            '-e shell dumpsys window policy') echo 'mShowingLockscreen=false' ;;
            '-e shell rm -f /sdcard/asu-h09.xml'|'-e shell uiautomator dump /sdcard/asu-h09.xml') : ;;
            '-e exec-out cat /sdcard/asu-h09.xml')
                echo '<hierarchy><node package="com.termux" resource-id="com.termux:id/terminal_view" enabled="true" bounds="[0,0][300,500]"/>'
                if [[ $testcase == dialog ]]; then echo '<node resource-id="android:id/button1"/>'; fi
                echo '</hierarchy>' ;;
            '-e shell input text '*) [[ $testcase != input_error ]] ;;
            '-e shell input keyevent ENTER') : ;;
            *) return 99 ;;
        esac
    }
    unset fifo_reader
    rc=0
    ( H09_PROOF_DIR="$tmp"; source <(sed -n '/^foreground() {/,/^terminal .*mkdir/p' tools/check-provider.sh) ) >/dev/null || rc=$?
    inputs=$(grep -c ' shell input ' "$tmp/calls" || true)
    if [[ $testcase == changed_host || $testcase == input_error ]]; then
        [[ $rc == 1 && $inputs == 1 ]]
        ! grep -Eq 'keyevent ENTER| am start ' "$tmp/calls" || exit 1
        echo "PASS integrated $testcase"
        continue
    fi
    if [[ $testcase == missing ]]; then
        [[ $rc == 1 && $inputs == 0 ]]
        ! grep -q uiautomator "$tmp/calls" || exit 1
        echo "PASS integrated missing"
        continue
    fi
    if [[ $testcase == dialog ]]; then
        [[ $rc == 1 && $inputs == 0 ]]
        ! grep -q ' am start ' "$tmp/calls" || exit 1
    else
        [[ $rc == 0 && $inputs == 2 ]]
        grep -q 'shell input keyevent ENTER' "$tmp/calls"
    fi
    echo "PASS integrated $testcase"
done

counts=$(printf '%s\n' 'I/am_crash: [0,52,com.termux,PRIVATE_FIXTURE]' \
    'I/am_proc_died: [0,60,com.termux,3]' 'I/am_anr: [0,51,com.termux.other,PRIVATE_FIXTURE]' \
    'I/am_kill: [1,60,com.termux,PRIVATE_FIXTURE]' | python3 tools/terminal-events.py)
[[ $counts == 'H09 lifecycle am_crash=1 am_anr=0 am_proc_died=1 am_kill=0' ]]
echo 'PASS lifecycle counters only'
counter() { printf '%s\n' "$@" | python3 tools/terminal-events.py; }
[[ $(counter 'I/am_proc_died(  812): [0,1200,com.termux,0,2]' 'I/am_kill( 812): [0, 1201, com.termux, 100, PRIVATE]') == 'H09 lifecycle am_crash=0 am_anr=0 am_proc_died=1 am_kill=1' ]]
[[ $(counter 'I/am_anr( 800): [0,64,com.termux.other,0]') == 'H09 lifecycle am_crash=0 am_anr=0 am_proc_died=0 am_kill=0' ]]
[[ $(counter '') == 'H09 lifecycle unavailable' ]]
[[ $(counter 'I/am_kill( 123): [broken]') == 'H09 lifecycle unreadable' ]]
[[ $(counter 'bad format' 'I/am_anr: [0,12,com.termux,0]') == 'H09 lifecycle unreadable' ]]
echo 'PASS brief, zero, missing, malformed and mixed lifecycle data'
