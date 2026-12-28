"""Readiness controls use made-up UI trees only."""
from pathlib import Path
import subprocess
import sys

script = Path(__file__).with_name("terminal-ready.py")
node = '<node package="com.termux" resource-id="com.termux:id/terminal_view" enabled="true" bounds="[0,0][300,500]" text="PRIVATE_FIXTURE"/>'
for name, body, ready in (
    ("single", node, True),
    ("empty", "", False),
    ("foreign", node.replace("com.termux", "other", 1), False),
    ("disabled", node.replace("true", "false"), False),
    ("hidden", node.replace("[300,500]", "[0,0]"), False),
    ("duplicate", node + node, False),
    ("dialog", node + '<node resource-id="android:id/button1"/>', False),
    ("corrupt", node[:-2], False),
):
    result = subprocess.run([sys.executable, script], input=f"<hierarchy>{body}</hierarchy>",
                            text=True, capture_output=True, timeout=3)
    if result.returncode != int(not ready) or "PRIVATE_FIXTURE" in result.stdout + result.stderr:
        raise SystemExit("FAIL " + name)
    print("PASS", name)

script = script.with_name("terminal-focus.py")
component = "com.termux/com.termux.app.TermuxActivity"
focus = "  mCurrentFocus=Window{abc u0 PRIVATE_FIXTURE}\n"
window = ("  Window #4 Window{abc u0 PRIVATE_FIXTURE}:\n"
          "    mOwnerUid=12456 package=com.termux appop=NONE\n"
          "    mAttrs={(0,0) ty=BASE_APPLICATION}\n"
          f"    mAppToken=AppWindowToken{{123 ActivityRecord{{456 u0 {component} t22}}}}\n")
for name, body, ready in (
    ("focused-component", focus.replace("PRIVATE_FIXTURE", component), True),
    ("owned-session-title", window + focus, True),
    ("missing", window, False),
    ("wrong-user", focus.replace("u0", "u1") + window, False),
    ("wrong-owner", focus + window.replace("package=com.termux", "package=com.termux.other"), False),
    ("different-window", focus + window.replace("abc", "f00"), False),
    ("dialog-focus", focus + window.replace("BASE_APPLICATION", "APPLICATION_ATTACHED_DIALOG"), False),
    ("ambiguous", focus + focus + window, False),
):
    result = subprocess.run([sys.executable, script], input=body, capture_output=True, text=True, timeout=3)
    if result.returncode != int(not ready) or "PRIVATE_FIXTURE" in result.stdout + result.stderr:
        raise SystemExit("FAIL " + name)
    print("PASS", name)

script = script.with_name("terminal-state.py")
record = "  mResumedActivity: ActivityRecord{abc u0 com.termux/.app.TermuxActivity t2}"
top = "  ACTIVITY " + component + " abc pid=55\n    mResumed=true"
process = "55 1 com.termux\n56 55 bash"
for mode, body, ok in (
    ("activities", record, True), ("activities", record.replace("u0", "u1"), False),
    ("activities", record.replace("Activity t", "ActivityFake t"), False),
    ("activities", record + "\n" + record.replace("termux", "other"), False),
    ("top", top, True), ("top", top.replace("true", "false"), False),
    ("top", top + "\n" + top.replace("termux", "other"), False),
    ("process", process, True), ("process", process.replace("56 55", "56 11"), False),
    ("process", process + "\n57 55 bash", False), ("screen", "mShowingLockscreen=true", False)
):
    result = subprocess.run([sys.executable, script, mode, "55"], input=body+"\nPRIVATE_FIXTURE",
                            text=True, capture_output=True, timeout=3)
    assert result.returncode == int(not ok) and "PRIVATE_FIXTURE" not in result.stdout + result.stderr
    print("PASS", mode, ok)

late = process + "\n57 55 sh\n58 57 sha256sum"
for reader, body, ok in (("58", late, True), ("59", late, False),
                         ("58", late.replace("sha256sum", "other"), False),
                         ("58", late + "\n59 55 bash", False),
                         ("58", late.replace("56 55 bash", ""), False),
                         ("58", process + "\n58 55 sha256sum", True)):
    result = subprocess.run([sys.executable, script, "process", "55", reader],
                            input=body, text=True, capture_output=True, timeout=3)
    assert result.returncode == int(not ok)
    print("PASS", "reader ownership", ok)

wrapped = process + "\n57 55 bash\n59 57 bash\n58 59 sha256sum"
for body, ok in ((wrapped, True), (wrapped.replace("57 55 bash", "57 55 sh"), True),
                 (wrapped.replace("57 55", "57 99"), False),
                 (wrapped.replace("59 57 bash", "59 57 other"), False),
                 (wrapped.replace("59 57", "59 59"), False),
                 (wrapped + "\n61 55 sh", False),
                 (wrapped.replace("57 55", "57 62") + "\n62 55 bash", False)):
    result = subprocess.run([sys.executable, script, "process", "55", "58"],
                            input=body, text=True, capture_output=True, timeout=3)
    assert result.returncode == int(not ok)
    print("PASS", "wrapper depth", ok)
