import hashlib,json,zipfile,sys
from pathlib import Path
m=json.loads(Path(sys.argv[1]).read_text())
assert __debug__ and m['run_attempt'] in (1,2)
for row in m['artifacts']:
    archive=Path(sys.argv[2])/(str(row['id'])+'.zip')
    data=archive.read_bytes()
    assert 'sha256:'+hashlib.sha256(data).hexdigest()==row['digest']
    assert len(data)==row['size_in_bytes']
    with zipfile.ZipFile(archive) as z:
        assert len(z.namelist())==len(set(z.namelist())) and not z.testzip()
        print(row['id'],row['name'],len(z.namelist()),'CRC, bytes and GitHub SHA-256 OK')

        if m['run_number']==89:
            def checked(member,reference):
                assert z.read(member)==(Path(__file__).parent/reference).read_bytes()
            if row['id']==18391186668:checked('test-summary.json','89-summary.json')
            if row['id']==18390824535:checked('lint-index.tsv','89-lint.tsv')
            if row['id']==18390243734:
                import csv
                cases=list(csv.DictReader(z.read('candidate.tsv').decode().splitlines(),delimiter='\t'))
                assert len(cases)==48 and all(c['pass']=='true' for c in cases)
            if row['id']==18392385961:
                assert z.read('provider.txt').decode().splitlines()==[
                    'PASS '+s for s in 'lease legacy workflow cold26 stopped26 yesterday terminal-r1 appdeath late revoke provider revoked'.split()]
            if row['id']==18391570445:assert 'provider.txt' not in z.namelist()
            if row['id']==18391566794:
                import io
                apk=z.read('app-debug.apk')
                assert len(apk)==33295100 and hashlib.sha256(apk).hexdigest()=='2ea1f514112726fc26e29cd89852ac8e7a76f59108785d9f8640161cd1860079'
                with zipfile.ZipFile(io.BytesIO(apk)) as a:
                    assert a.testzip() is None and {'AndroidManifest.xml','classes.dex'}<=set(a.namelist())
                    assert len(a.namelist())==len(set(a.namelist()))
                    assert not any(p.lower().endswith(('.key','.jks','.keystore','.p12')) for p in a.namelist())
