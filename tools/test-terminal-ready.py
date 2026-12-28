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
