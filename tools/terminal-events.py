"""Read API 29 logcat -b events -v brief. Emit counters only."""
import collections
import re
import sys

tags = ("am_crash", "am_anr", "am_proc_died", "am_kill")
header = re.compile(r"^[VDIWEF]/([\w.]+)\s*(?:\(\s*\d+\s*\))?\s*:\s*(.*)$")
event = re.compile(r"\[\s*(\d+)\s*,\s*\d+\s*,\s*([^,\]]+?)\s*(?:,.*)?\]")
counts = collections.Counter()
seen = recognized = malformed = False
for raw in sys.stdin:
    line = raw.strip()
    if not line or line.startswith("---------"):
        continue
    seen = True
    record = header.fullmatch(line)
    if not record:
        malformed = True
        continue
    tag, payload = record.groups()
    if tag not in tags:
        recognized |= tag.startswith(("am_", "wm_"))
        continue
    match = event.fullmatch(payload)
    if not match:
        malformed = True
        continue
    recognized = True
    if match.groups() == ("0", "com.termux"):
        counts[tag] += 1
if not seen:
    print("H09 lifecycle unavailable")
elif malformed or not recognized:
    print("H09 lifecycle unreadable")
else:
    print("H09 lifecycle", *(f"{k}={counts[k]}" for k in tags))
