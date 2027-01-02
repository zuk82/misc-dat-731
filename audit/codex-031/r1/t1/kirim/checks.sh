#!/bin/bash
set -eu
w=${RUNNER_TEMP:?}
h=$w/h
# A separate copy for P3. Leave D14 and the original instruments intact.
if [[ $1 == controls ]]; then
cp -r "$h" "$w/p3"
sed -i '/^        suspend fun snapshot()/i\        settled(app)' "$w/p3/Probe.kt"
sed -i 's|^src=\$root/audit/codex-031/r1$|src=$RUNNER_TEMP/h|' "$h/t1/relay/pair.sh"
fi
case "$1" in
controls)
  bash "$h/t1/extra.sh" rights gaps &
  p=$!
  bash "$h/transport.sh" net
  wait "$p"
  python3 -B "$h/t1/assess.py" gaps "$w/rights.jsonl" >"$w/rights.tsv"
  python3 -B "$h/t1/assess.py" net "$w/net-net/transport.jsonl" >"$w/net.tsv"
  ;;
esac
if [[ $1 == p3 ]]; then
  bash "$w/p3/t1/relay/chat.sh" chat &
  p=$!
  bash "$w/p3/partial.sh" managed
  wait "$p"
  python3 -B "$h/score.py" startup "$w/chat.jsonl" >"$w/chat.tsv"
  bash "$w/p3/t1/extra.sh" views ui
  python3 -B "$h/t1/assess.py" ui "$w/views.jsonl" >"$w/views.tsv"
fi
