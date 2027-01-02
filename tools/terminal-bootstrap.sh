# Only called before the first fixture input on a fresh hosted emulator.
# Avoid attaching UiAutomation while Termux is installing its initial shell.
# This check never authorizes input. The full ready() checks still follow.
await_bootstrap() {
    local deadline=$((SECONDS+75)) host status absent=0 restarted=0 sample
    [[ ${typed:-1} == 0 && -z ${fifo_reader:-} ]] || return 1
    for sample in {1..24}; do
        (( SECONDS < deadline )) || break
        status=0
        host=$(timeout 5 adb -e shell pidof com.termux | tr -d '\r') || status=$?
        if (( status == 1 )) && [[ -z $host ]]; then
            absent=$((absent+1))
            if (( absent == 2 && restarted == 0 )); then
                echo "H09 bootstrap process absent twice, one pre-input relaunch"
                restarted=1
                timeout 12 adb -e shell am start -W -n com.termux/.app.TermuxActivity >/dev/null || return 1
            fi
        elif (( status == 0 )) && [[ $host =~ ^[0-9]+$ ]]; then
            absent=0
            if timeout 5 adb -e shell ps -A -o PID,PPID,NAME |
                python3 tools/terminal-state.py process "$host" ""; then
                (( SECONDS < deadline )) || return 1
                echo "H09 bootstrap shell observed"
                return 0
            fi
        else
            echo "H09 bootstrap host identity unavailable"
            return 1
        fi
        sleep 2
    done
    echo "H09 bootstrap unavailable before terminal input"
    return 1
}
