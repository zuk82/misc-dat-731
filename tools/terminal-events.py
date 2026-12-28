"""Count only process lifecycle events on an isolated API 29 emulator."""
import collections
import re
import sys

counts = collections.Counter()
for line in sys.stdin:
    # Android event log payload begins with user, pid, then process name.
    match = re.search(r'\b(am_crash|am_anr|am_proc_died|am_kill)\s*:\s*\[0,\d+,com\.termux(?:,|\])', line)
    if match:
        counts[match[1]] += 1
print("H09 lifecycle", *(f"{k}={counts[k]}" for k in ("am_crash", "am_anr", "am_proc_died", "am_kill")))
