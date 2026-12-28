"""Verify the focused application window without logging titles or session data."""
import re
import sys

report = sys.stdin.read()
focus = re.findall(r"(?m)^\s*mCurrentFocus=Window\{([0-9a-f]+) u0 ([^\n}]*)\}", report)
if len(focus) != 1:
    sys.exit("H09 focus missing or ambiguous")
token, title = focus[0]
activity = r"com[.]termux/(?:com[.]termux)?[.]app[.]TermuxActivity"
# API 29 can move the focus field to the display section. A terminal can
# replace its title. Resolve that exact window ID, never an arbitrary visible app.
blocks = re.split(r"(?m)^\s*Window #\d+ Window\{", report)[1:]
owned = [b for b in blocks if b.startswith(token + " u0 ")]
if len(owned) == 1:
    block = owned[0]
    if not re.search(r"\bpackage=com[.]termux\b(?=\s|$)", block):
        sys.exit("H09 focus owner mismatch")
    if not re.search(r"\bty=(?:BASE_APPLICATION|1)\b", block):
        sys.exit("H09 focus is not a base application")
    if re.fullmatch(activity, title) or re.search(activity + r"(?=[\s}])", block):
        sys.exit(0)
    sys.exit("H09 focus activity unresolved")
if len(owned) > 1 or not re.fullmatch(activity, title):
    sys.exit("H09 focus lacks unique component")
