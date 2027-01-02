"""Second public boundary set after finding a remaining clause-level escape path."""
import sys,json
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parent))
import preview
preview.cases.clear()
for i,text in enumerate([
    "Tolong, pratinjau "+preview.mix,
    "Coba: pratinjau "+preview.query,
    "Mohon   pratinjau saja — "+preview.mix,
    preview.query+". Pratinjau saja.",
    preview.mix+"; pratinjau saja",
    preview.query+"; rencana saja",
    "Tolong buat rencana untuk "+preview.mix,
    "Rencana untuk "+preview.query,
    "Pratinjau saja: catat “rencana saja, hitung 739241”",
    "Tolong, rencana saja: "+preview.query+" dan "+preview.calc,
]):
    preview.add("boundary-"+str(i),text)
preview.add("quoted","Catat “Pratinjau "+preview.query+"” dan "+preview.calc,"literal")
preview.add("execute",preview.mix,"execute")
if sys.argv[1]=='cases':
    for case in preview.cases:print(json.dumps(case))
else:preview.verify(sys.argv[2])
