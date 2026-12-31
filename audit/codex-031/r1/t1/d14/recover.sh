#!/bin/bash
# Optional recovery only after a COMPLETE isolated partition and an interrupted second partition.
# From repository root with the same candidate, an unused CH31_OUT and the original XML.
set -euo pipefail
d=$(cd "$(dirname "$0")" && pwd)
saved=$(realpath "${1:?isolated directory}")
dst=${2:?partition provenance directory}
test ! -e "${RUNNER_TEMP:?}/reg.jsonl"
test -s "$dst/source"
git diff --exit-code "$(head -1 "$dst/source")" -- app discovery tools
test "$(find "$saved" -name 'TEST-*.xml'|wc -l)" = 3
python3 -B audit/codex-031/junit.py "$dst/isolated" "$saved" > "$dst/isolated.txt"
grep -qx 'app isolated 3 suites 10 0 0 0' "$dst/isolated.txt"
(cd "$saved"; sha256sum TEST-*.xml) >"$dst/isolated/hash-xml.txt"
temp=$(mktemp -d "$RUNNER_TEMP/recover.XXXXXX")
export SAVED_SQLITE="$saved"
sed -e 's/^    saved=$(mktemp .*/    saved=$SAVED_SQLITE/' \
    -e '/-PasuSqlitePartition=isolated /d' -e '/cp "\$out"\/TEST-.*"\$saved/d' \
    audit/codex-030/r4/local.sh >"$temp/continue.sh"
grep -qx '    saved=\$SAVED_SQLITE' "$temp/continue.sh"
grep -q -- '-PasuSqlitePartition=remaining' "$temp/continue.sh"
! grep -q 'cp "\$out"/TEST-' "$temp/continue.sh"
sed -e 's/^mkdir "\$dst"$/test -d "$dst"/' \
    -e 's|>"\$dst/source"|>"$dst/resumed-source"|' \
    -e "s|bash \"\$r/local.sh\" regression|bash \"$temp/continue.sh\" regression|" \
    "$d/local-tests.sh" >"$temp/driver.sh"
grep -qF "$temp/continue.sh" "$temp/driver.sh"
bash "$temp/driver.sh" regression "$dst"
