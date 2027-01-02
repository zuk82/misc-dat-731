"""Reconcile the two attempts without turning reused jobs into fresh executions."""
import csv
import json

def verify(ci, first):
    assert __debug__
    last = json.loads((ci/'89-2-status.json').read_text())
    run, num, attempt, sha, branch, _, url, start, event = (ci/'89-2.tsv').read_text().strip().split('\t')
    assert (run, num, attempt) == ('53112299879', '89', '2')
    assert sha == (ci.parent/'CANDIDATE4.txt').read_text().splitlines()[0]
    for k, value in dict(id=int(run), run_number=89, head_sha=sha, head_branch=branch,
                         status='completed', event=event, html_url=url, created_at=start).items():
        assert first[k] == last[k] == value, k
    assert last['run_attempt']==2 and last['conclusion']=='success'
    ids = {'restart (29)':164474655981, 'historical':164474657090,
           'restart (33)':164474657488, 'build':164474699583}
    assert {j['name']:j['id'] for j in last['jobs']} == ids
    logs = list(csv.DictReader((ci/'89-2-logs.tsv').open(), delimiter='\t'))
    assert len(logs)==6
    old = {j['name']:j for j in first['jobs']}
    assert old['restart (29)']['id']==164468739834
    assert set(old)==set(ids)
    for meta in (first,last):
        archives = {a['id']:a for a in meta['artifacts']}
        used = set()
        for job in meta['jobs']:
            name=job['name']
            assert job['status']=='completed'
            if name=='historical':
                assert job['conclusion']=='skipped'
                continue
            assert job['labels']==['ubuntu-latest']
            if meta is last:
                assert job['conclusion']=='success'
                if name!='restart (29)':
                    assert all(job[k]==old[name][k] for k in ('started_at','completed_at','steps'))
                else:
                    assert job['started_at']>first['updated_at']
            row, = [r for r in logs if int(r['job'])==job['id']]
            assert int(row['attempt'])==meta['run_attempt'] and row['checkout']==sha
            if meta is last:assert row['matches_previous_log']==('no' if name=='restart (29)' else 'yes')
            for idx in map(int,row['archive_ids'].split(',')):
                assert idx not in used
                used.add(idx)
                assert job['started_at']<=archives[idx]['created_at']<=job['completed_at']
        if meta is first:
            assert used==set(archives) and len(used)==6
            original=archives
        else:
            assert set(archives)==set(original)|{18392385961} and len(archives)==7
            assert all(archives[k]==v for k,v in original.items())
            assert used==set(archives)-{18391570445}
            assert archives[18392385961]['name']==archives[18391570445]['name']=='device-proof-29'
            checks=(ci/'89-2-archives.txt').read_text().splitlines()
            assert len(checks)==7 and {int(x.split()[0]) for x in checks}==set(archives)
    before=(ci/'89-restart29.txt').read_text().splitlines()
    after=(ci/'89-2-restart29.txt').read_text().splitlines()
    assert 'H09 bootstrap unavailable before terminal input' in before and before[-1]=='FAIL provider'
    assert 'H09 bootstrap shell observed' in after and after[-1]=='PASS provider'
    for case in ('appdeath','late','revoke','provider'):
        assert f'PASS H09 start-{case} child observed, restart RESULT_UNKNOWN, no replay' in after
    assert (ci/'89-apk.txt').read_text().splitlines()[1] in (ci/'89-build.txt').read_text()
    print('89 attempt 2 success, only API 29 reran, 6 + 1 ZIP, historical skipped')
