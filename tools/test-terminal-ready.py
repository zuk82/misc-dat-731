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
