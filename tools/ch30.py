"""Frozen CH30 oracle. No app or planner dependencies. Run after JUnit from repository root."""
import csv, json, pathlib, re, sys
import xml.etree.ElementTree as ET
P = pathlib.Path
cases = list(csv.DictReader(open('app/src/test/resources/challenge30.tsv'),delimiter='\t'))
def extract():
    report=P('app/build/test-results/testDebugUnitTest/TEST-com.example.asu.chat.Challenge30Test.xml')
    return [json.loads(line.split('CH30\t',1)[1]) for line in ET.parse(report).findtext('system-out','').splitlines() if 'CH30\t' in line]
def claims(s):
    return any(k in s for k in ('Tujuan selesai','Tujuan pengguna telah terpenuhi','Rencana selesai dengan sukses'))
def assess(c,r):
    expected=c['outcome']
    terms=c['mandatory'].split(',')
    full=expected=='complete'
    recover=expected=='recovered'
    chat=r['chat']
    text=' '.join(chat).lower()
    io=r['io']
    writes=[w.split('|') for w in r['journal']]
    wins=[w for w in writes if w[2]=='SUCCEEDED' and w[0]!='DELETE']
    errors=[]
    def need(cond,k):
        if not cond: errors.append(k)
    for k in ('calls','hits'):
        need((','.join(r[k]) or '-')==c[k],k)
    delivered=[q for q in terms if any('https://example.org/r-'+q in s for s in chat)]
    need(not r['leak'] and 'leak' not in io and not r['projection'],'privacy')
    need(io.count('model')<=int(c['id'][0]=='C' and expected!='local') and 'refine' not in io and io.count('summary')<=1,'model')
    need(io.count('observe')==int(c['fixture'] in ('neutral','data','edge','stop')),'technical')
    need(r['ms']<=30000 and r['recovery']<=4096 and r['obligations']<=2048 and r['entries']<=8 and r['stages']<=2,'budget')
    need(len({w[1] for w in wins})==int(full or recover) and r['terminal']==int(full or recover),'terminal')
    need(r['metric']==r['events']==r['claims']==r['history']==int(full) and r['speech']<=int(full),'channels')
    need('goal-true' not in io,'early')
    if full or expected=='partial':
        need(delivered==c['hits'].split(','),'delivered')
    if full:
        for i,s in enumerate(chat):
            if claims(s): need(all('https://example.org/r-'+q in ''.join(chat[:i+1]) for q in terms),'order')
        need(not any(w[1]=='1' for w in wins) or len(terms)==1,'premature')
    if expected in ('clarify','partial','held') or c['fixture']=='mixed':
        need(bool(re.search('belum|tertahan|perlu|tidak|pastikan|jelaskan|bagian|terpisah|pisah|mana',text)),'reason')
    if expected=='local': need(terms[0] in text,'math')
    if c['fixture']=='mixed': need('cari' in text or 'pencarian' in text,'mixed')
    if expected in ('recovered','invalid'):
        need(r['cut']=='retired+RUNNING' and 'cut' in io,'cut')
        need((r['direct']=='SUCCEEDED')==recover and (r['recovered']=='SUCCEEDED')==recover and r['resume'].endswith('/'+str(recover).lower()),'recovery')
        if c['fixture']=='between': need(io.index('recover')<io.index('between'),'between')
        if not recover: need(not delivered,'stale')
    return errors,delivered,len(wins)
if __name__=='__main__':
    mode=sys.argv[1] if len(sys.argv)>1 else 'all'
    data=extract()
    if len(sys.argv)>2:
        with open(sys.argv[2],'w') as out:
            for r in sorted(data,key=lambda r:r['id']): print(json.dumps(r,ensure_ascii=False),file=out)
    failures=[]
    for c in cases:
        if mode not in ('all',c['split']): continue
        obs=[r for r in data if r['id']==c['id']]
        if len(obs)!=1:
            print(c['id'],'NOT_VERIFIED'); failures.append(c['id']); continue
        r=obs[0]
        errors,delivery,writes=assess(c,r)
        print(c['id'],','.join(errors) or 'PASS',r['calls'],delivery,writes,r['direct'],r['resume'])
        if errors: failures.append(c['id'])
    if failures: sys.exit(1)
