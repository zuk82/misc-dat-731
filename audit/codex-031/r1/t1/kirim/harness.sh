#!/bin/bash
# From repository root. Preserve frozen files and scores, adapt only the observer.
set -euo pipefail
r=audit/codex-031/r1
h=${RUNNER_TEMP:?}/h
mkdir "$h"
cp "$r"/*.{py,sh,kt,txt} "$h/"
cp -r "$r/t1" "$h/"
sed -i '/LocalChannel.CHAT -> onAiMessageAdded(body)/a\                    LocalChannel.UPDATE -> onAiMessageUpdated(body)' "$h/callback.kt.txt"
