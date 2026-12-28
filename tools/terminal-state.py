"""Read API 29 dumps without emitting titles, text, process IDs or arguments."""
import re
import sys

data = sys.stdin.read()
component = r'com\.termux/(?:com\.termux)?\.app\.TermuxActivity(?=[\s}])'
mode = sys.argv[1]
if mode == 'activities':
    records = re.findall(r'(?im)^\s*(?:mResumedActivity|ResumedActivity|Resumed|topResumedActivity)\s*[:=]\s*ActivityRecord\{([^\n]+)', data)
    ok = bool(records) and all(re.search(r'\bu0 ' + component, line) for line in records)
    print('H09 resumed_records', len(records), 'target', ok)
elif mode == 'top':
    blocks = re.split(r'(?m)^\s*ACTIVITY\s+', data)[1:]
    active = [b for b in blocks if re.search(r'\bmResumed=true\b', b)]
    ok = len(active) == 1 and bool(re.match(component, active[0]))
    print('H09 top_blocks', len(blocks), 'active', len(active), 'target', ok)
elif mode == 'process':
    rows = [row.split() for row in data.splitlines() if len(row.split()) == 3]
    hosts = [pid for pid, _, name in rows if pid.isdigit() and pid == sys.argv[2]]
    def base(name):
        return name.rsplit('/', 1)[-1].removeprefix('-')

    # A background script holds the named pipe open during the late-write
    # scenario. Exclude only its proven parent, never an arbitrary extra shell.
    reader = sys.argv[3] if len(sys.argv) > 3 else ""
    background = {parent for pid, parent, name in rows
                  if pid == reader and pid.isdigit() and base(name) == 'sha256sum'}
    children = [pid for pid, parent, name in rows if parent in hosts
                and base(name) in ('bash', 'sh', 'zsh', 'fish') and pid not in background]
    ok = len(hosts) == 1 and len(children) == 1 and (not reader or len(background) == 1)
    print('H09 process', len(hosts), 'interactive_candidates', len(children), 'fifo_parent', len(background))
elif mode == 'screen':
    locked = bool(re.search(r'(?:mShowingLockscreen|isStatusBarKeyguard|mDreamingLockscreen)=true', data))
    print('H09 lock_indicator', locked)
    ok = not locked
else:
    sys.exit(2)
sys.exit(int(not ok))
