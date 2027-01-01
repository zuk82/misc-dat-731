import hashlib,json,zipfile,sys
from pathlib import Path
m=json.loads(Path(sys.argv[1]).read_text())
assert __debug__ and m['run_attempt']==1
for row in m['artifacts']:
    archive=Path(sys.argv[2])/(str(row['id'])+'.zip')
    data=archive.read_bytes()
    assert 'sha256:'+hashlib.sha256(data).hexdigest()==row['digest']
    assert len(data)==row['size_in_bytes']
    with zipfile.ZipFile(archive) as z:
        assert len(z.namelist())==len(set(z.namelist())) and not z.testzip()
        print(row['id'],row['name'],len(z.namelist()),'CRC, bytes and GitHub SHA-256 OK')
