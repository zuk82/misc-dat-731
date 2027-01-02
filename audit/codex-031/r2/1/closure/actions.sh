#!/bin/bash
set -euo pipefail
run=$1
work=$(mktemp -d)
repo=zuk82/misc-dat-731
gh api "repos/$repo/actions/runs/$run" --jq .run_attempt >"attempt-$run.txt"
gh run view "$run" --json number,status,headSha,conclusion,jobs --jq '{number,status,headSha,conclusion,jobs:[.jobs[]|{name,conclusion,databaseId,steps:[.steps[]|{name,conclusion}]}]}' >"run-$run.json"
gh api "repos/$repo/actions/runs/$run/artifacts" --jq '.artifacts[] | [.name,.id,.size_in_bytes,.digest,.expires_at,.expired]|@tsv' >"assets-$run.tsv"
while IFS=$'\t' read -r name id bytes digest expiry expired; do
 case $name in
   misc-dat-731-debug-apk|lint-index|test-summary)
    gh api "repos/$repo/actions/artifacts/$id/zip" >"$work/$id.zip" 2>"$work/$id.err" || { echo "Archive unavailable $id" >&2; continue; }
    test "$(stat -c%s "$work/$id.zip")" = "$bytes"
    echo "${digest#sha256:}  $work/$id.zip" |sha256sum --quiet -c -
    unzip -tq "$work/$id.zip"
    unzip -Z1 "$work/$id.zip"
    case $name in
     misc-dat-731-debug-apk)
       unzip -p "$work/$id.zip" '*.apk' >"$work/debug.apk"
       "$ANDROID_HOME/build-tools/34.0.0/apksigner" verify --verbose --print-certs "$work/debug.apk" |grep -E 'Verified using v2|certificate SHA-256' >"signature-$run.txt"
       (cd "$work"; sha256sum debug.apk; stat -c%s debug.apk) >>"signature-$run.txt";;
     lint-index) unzip -p "$work/$id.zip" 'lint-index.tsv' >"lint-$run.tsv";;
     test-summary) unzip -p "$work/$id.zip" '*.json' >"summary-$run.json";;
    esac;;
 esac
done <"assets-$run.tsv"
