"""Scratch only. Keep the original measurement label and the entire timed read."""
from pathlib import Path
import sys
p=Path(sys.argv[1])
s=p.read_text()
key='    private fun needsRecovery(c: Context): Boolean {'
assert s.count(key)==1 and s.count('file.readText()') in (2,4)
if s.count('file.readText()')==4:
    assert s.count('Recorder31.read("file.readText()") { file.readText() }')==2
s=s.replace(key,Path(__file__).with_name('read.kt.inc').read_text()+chr(10)+key)
s=s.replace('file.readText()','readRevision(file)').replace('Recorder31.read("readRevision(file)")','Recorder31.read("file.readText()")')
p.write_text(s)
