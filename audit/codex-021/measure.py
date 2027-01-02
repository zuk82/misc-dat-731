import csv,sys,xml.etree.ElementTree as ET
from pathlib import Path
folder=Path('audit/codex-021')
gold=list(csv.DictReader(Path('app/src/test/resources/challenge21.tsv').read_text().splitlines(),delimiter='\t'))
def outcomes(path):
    lines=ET.parse(path).findtext('system-out','').splitlines()
    rows=[line.split('|')[1:] for line in lines if line.startswith('CH21|')]
    assert [r[0] for r in rows]==[g['id'] for g in gold] and len(rows)==60
    return rows
def table(path,prefix):
    out={}
    for line in Path(path).read_text().splitlines():
        if prefix+'|' not in line:continue
        key,*rest=line.split(prefix+'|')[1].split('|')
        out[key]=rest
    assert len(out)==32
    return out
legacy=table(sys.argv[1],'LEGACY21')
effect=table(sys.argv[2],'OBS21')
fields=['id','provider','postMin','reply','draft','noExternalEffect','extraQuestion','payload','pass']
combined=[]
assert len(sys.argv)==7
for name,path in zip(['baseline','first','corrected','final'],sys.argv[3:]):
    rows=outcomes(path)
    print(name,'passes',sum(r[-1]=='true' for r in rows),'local calls',sum(r[1]!='-' for r in rows[:10]),
          'stop',sum(r[2]=='0' for r in rows[28:34]),'unexpected',sum(r[6]=='true' for r in rows))
    for g,r in zip(gold,rows):
        case=r[0]
        change=r[2]!=g['preMin']
        wanted=g['preMin']!=g['postMin']
        observable=g['projection']=='pass' or wanted or case in ('G01','G03','G09','G12')
        verified=wanted and r[2]==g['postMin'] and r[3]=='true'
        recovery=g['projection'] in ('stop','restart') or g['expectedPlan']=='fallback'
        slots='-'
        if case in legacy: slots=legacy[case][0] if name=='baseline' else 'true'
        # Only assign candidate slot scores after checking Frame21Test semanticContract on that source.
        if name!='baseline':
            suite=Path(path).with_name('TEST-com.example.asu.chat.Frame21Test.xml')
            match=[c for c in ET.parse(suite).findall('testcase') if c.get('name')=='semanticContract']
            assert len(match)==1 and not list(match[0])
        complete=slots if case.startswith('G') else '-'
        attempts=effect[case][1] if name=='final' and case in effect else '-'
        combined.append([name,*r,slots,complete,int(change),attempts,int(verified) if wanted else '-',
                         int(r[-1]=='true') if recovery else '-',
                         int(r[-1]=='false') if observable else '-'])
with (folder/'CH21-results.tsv').open('w') as out:
    w=csv.writer(out,delimiter='\t',lineterminator='\n')
    w.writerow(['run',*fields,'goalSlots','planComplete','timerChangeObserved','attemptsLocalProbe','requestedEffectVerified','recovery','falseRejection'])
    w.writerows(combined)
