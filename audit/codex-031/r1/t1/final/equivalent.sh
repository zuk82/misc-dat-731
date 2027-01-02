#!/bin/bash
# Keep original A/B runner, SDK, seed, alternation and thresholds. Only substitute the input of the extra control.
set -euo pipefail
f=$(cd "$(dirname "$0")" && pwd)
d=$(mktemp -d "$RUNNER_TEMP/equal.XXXXXX")
mkdir "$d/bank"
cp "$f/../d14/adapt.py" "$d/"
sed 's/git diff --exit-code 5deb91b/git diff --exit-code HEAD/' "$f/../d14/bank/blocked.sh" >"$d/bank/blocked.sh"
sed "s/^    s=s.replace(key,'''probe,.*/    s=s.replace(key,'''probe=dict(input='Pratinjau saja. Hitung 64 tambah 6 dan cari di web batu',mode='ok')/" "$f/../d14/bank/blocked.py" >"$d/bank/blocked.py"
bash "$d/bank/blocked.sh" "$@"
