#!/bin/bash
# Verify a downloaded directory using a disposable checkout of the candidate.
set -euo pipefail
assets=$(realpath "$1")
repo=$(git rev-parse --show-toplevel)
temp=$(mktemp -d)
dir=audit/codex-031/r2/1/closure
prefix=ASU-WO031-R2-1-CLOSURE
(cd "$assets"; sha256sum -c "$prefix-SHA256SUMS.txt")
git clone --quiet --local --no-hardlinks --no-checkout "$repo" "$temp/work"
git -C "$temp/work" checkout -q --detach a6ebe6af97e84f6e265d06412dc97f158c2348e4
for kind in EVIDENCE EXECUTOR; do
 unzip -q "$assets/$prefix-$kind.zip" -d "$temp/$kind"
 (cd "$temp/$kind"; sha256sum --quiet -c CONTENTS.sha256)
done
git -C "$temp/work" apply --reverse --check "$temp/EXECUTOR/Closure.patch"
diff -qr --exclude=CONTENTS.sha256 "$temp/EVIDENCE" "$temp/EXECUTOR/$dir"
cp -R "$temp/EXECUTOR/audit/." "$temp/work/audit/"
(cd "$temp/work/$dir"; sha256sum --quiet -c SHA256SUMS.txt; python3 -B verify_closure.py)
echo 'Kedua arsip konsisten, manifest internal dan eksternal terverifikasi.'
