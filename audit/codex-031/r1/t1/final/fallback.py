"""Restrictions at the unparsed boundary, no new executable grammar."""
import sys,json,gzip
from pathlib import Path
sys.path.insert(0,str(Path(__file__).resolve().parent))
import preview
assert __debug__
preview.cases.clear()
for i,text in enumerate([
    "Cari di web teh dan hitung harganya kali dua",
    preview.query+" lalu hitung total 739241 kurang 11",
    "Hitung nilai privat 739241 kurang 11 dan "+preview.query,
    "Tolong hitungkan dua kali 739241, "+preview.query,
    preview.query+" kemudian hitung dua kali 739241",
    "Hitung: 739241 kurang 11 serta "+preview.query,
    "Coba hitung  (739241 - 11) dan "+preview.query,
    "Hitungin total 739241, "+preview.query,
]):preview.add("guard-"+str(i),text,"protect")
for i,link in enumerate(["kemudian","terus","sekalian","dan coba","serta tolong"]):
    preview.add("trailing-"+str(i),preview.query+" "+link+" pratinjau saja")
preview.add("quoted","Catat “Pratinjau "+preview.query+"” dan "+preview.calc,"literal")
preview.add("primary",preview.mix,"execute")
preview.add("reverse",preview.query+" lalu "+preview.calc,"execute")
preview.add("single",preview.calc,"local")
preview.add("off",preview.mix,"partial","off")
preview.add("topic","Cari di web cara hitung diskon","topic")
if sys.argv[1]=='cases':
    for case in preview.cases:print(json.dumps(case))
else:
    path=sys.argv[2]
    source=(Path(__file__).parent/'preview.py').read_text()
    import hashlib
    assert hashlib.sha256(source.encode()).hexdigest()=='305cf40bd6078447a501152901e3c0e1f1c9381707610d85dc83248119b62706'
    a='        if ex=="execute":'
    b='        if ex in ("preview","invalid","protect"):'
    assert source.count(a)==source.count(b)==1
    source=source.replace(a,'''        if ex=="topic":
            ok &= values("model",6)==[b["input"]] and len(hits("web"))==1 and "cara hitung diskon" in values("web")[0]
        elif ex=="execute":''').replace(b,'''        if ex=="topic":ok &= not hits("effect")
        elif ex in ("preview","invalid","protect"):''')
    scope={'__name__':'more'}
    exec(compile(source,'guard-oracle','exec'),scope)
    scope['cases']=preview.cases
    scope['verify'](path)
