"""Support both read operations, invalidating any unmeasured read on the candidate."""
from pathlib import Path
import sys
p=Path(sys.argv[1])/'instrument.py'
s=p.read_text()
key='    for a,b in edits:'
assert s.count(key)==1
s=s.replace(key,key+'''
        if a=="file.readText()" and "private fun readRevision(" in s:
            assert s.count("readRevision(file)")==2 and "file.readText()" not in s
            a="readRevision(file)"
            b='Recorder31.read("file.readText()") { readRevision(file) }'
''')
p.write_text(s)
