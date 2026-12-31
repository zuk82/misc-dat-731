#!/bin/bash
set -eu
dir=$(cd "$(dirname "$0")" && pwd)
cp "$dir/click.sh" "$RUNNER_TEMP/$1-driver.sh"
sed -i "s|^d=.*|d=$dir|; /python3 -B .*click.py/a python3 -B \"\$d/stack.py\" \"\$w/Probe.kt\"" "$RUNNER_TEMP/$1-driver.sh"
bash "$RUNNER_TEMP/$1-driver.sh" "$1"
