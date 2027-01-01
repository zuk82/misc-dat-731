#!/bin/bash
# Use the same barrier as schedule.sh, now observe the corrected restore predicate.
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
d=$(mktemp -d "${RUNNER_TEMP:?}/schedule.XXXXXX")
cp "$f"/schedule.{sh,py} "$d"
sed -i 's/empty.get() \&\& Looper.myLooper()!=Looper.getMainLooper() \&\& resumed.compareAndSet(false,true)/Looper.myLooper()!=Looper.getMainLooper()/g;s/if (oldState \&\& case!="longWriter") {/if (!oldState || !empty.get() || case=="longWriter") return/g' "$d/schedule.py"
bash "$d/schedule.sh" "$1"
