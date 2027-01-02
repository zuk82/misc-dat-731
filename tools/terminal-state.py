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

    # TermuxBridge.scriptWrapper runs a shell that invokes bash on a
    # temporary file and waits for it before cleanup. The blocked reader
    # is therefore a grandchild of the wrapper. Only follow this exact PID
    # through at most two shells to the provider, never ignore a sibling.
    reader = sys.argv[3] if len(sys.argv) > 3 else ""
    shells = ('bash', 'sh', 'zsh', 'fish')
    processes = {pid: (parent, base(name)) for pid, parent, name in rows if pid.isdigit()}
    background = set()
    bound = not reader
    if reader and processes.get(reader, (None, None))[1] == 'sha256sum':
        parent = processes[reader][0]
        for _ in range(2):
            if parent in hosts:
                break
            ancestor, name = processes.get(parent, (None, None))
            if name not in ('bash', 'sh') or parent in background:
                break
            background.add(parent)
            parent = ancestor
        bound = parent in hosts
    children = [pid for pid, parent, name in rows if parent in hosts
                and base(name) in shells and pid not in background]
    ok = len(hosts) == 1 and len(children) == 1 and bound
    print('H09 process', len(hosts), 'interactive_candidates', len(children),
          'fifo_bound', bound, 'wrapper_depth', len(background))
elif mode == 'screen':
    locked = bool(re.search(r'(?:mShowingLockscreen|isStatusBarKeyguard|mDreamingLockscreen)=true', data))
    print('H09 lock_indicator', locked)
    ok = not locked
else:
    sys.exit(2)
sys.exit(int(not ok))
