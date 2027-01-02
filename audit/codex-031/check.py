"""CH31 black-box checker. Run from repository root. No Android/parser dependency."""
import collections, gzip, json, pathlib, re, sys
from pathlib import Path

def read(path):
    with (gzip.open if str(path).endswith('.gz') else open)(path,'rt',encoding='utf8') as f:
        return [json.loads(x) for x in f if x.strip()]

oracle={r['id']:r for r in read('app/src/test/resources/challenge31.jsonl')}
reasons=dict(provider='penyedia|provider|daring tidak tersedia',empty='tidak menemukan|kosong|tak ditemukan',
    privacy='izin|dilarang|lokal saja|larangan|ekspor',unknown=r'(?:langkah|bagian) \d+.*(?:belum|tidak|ditahan)',
    source='harga.*(?:sah|verifikasi|angka|nilai)|nilai.*(?:sah|verifikasi)',zero='dengan nol|bagi nol',
    guard='syarat|aturan|metode|wajib|alat|izin',preview='pratinjau|rencana',
    scope='kueri|usulan',link='aman|tautan',uncertain='belum pasti|tidak pasti|dipastikan')
claim=re.compile(r'tujuan selesai|tujuan pengguna telah terpenuhi|rencana selesai dengan sukses|semua (?:tugas|bagian) selesai',re.I)
def audit(trace):
    i=trace['id']
    x=oracle[i]
    ev=trace['events']
    mode=x['mode']
    errors=[]
    def require(ok,name):
        if not ok: errors.append(name)
    def stream(*names):
        return [e[2:] for e in ev if e[1] in names]
    def lines(*names):
        return '\n'.join(str(a[0]) for a in stream(*names))
    text=lines('chat','update')
    tts=lines('tts')
    hist='\n'.join(c for r,c,_ in trace['history'] if r=='ai')
    query=next((c['value'] for c in x['clauses'] if c['op']=='WEB'),'')
    link='https://example.org/r-'+query.replace(' ','-')
    single=i=='S'
    turn=stream('turn')
    models=stream('model')
    calls=stream('web')
    adapter=stream('adapter')
    takes=stream('take')
    delivered=[s for speech,s,_ in takes if s and not speech]
    sql=stream('sql')
    local=stream('local')
    # Actual numerals, literal drafts and links are extracted only from user output.
    def extract(s):
        return dict(calc=re.findall(r' = (-?\d+(?:\.\d+)?)(?=\s|$)',s),
            note=re.findall(r'Draf di Chat saja • ([^\n]*)',s),
            web=re.findall(r'• ([^\n]+) — (https://[^\s]+)',s))
    actual=extract(text)
    exp=dict(calc=[],note=[],web=[])
    answered=bool(x['answer']) and not x['change']
    requested=0
    accepted=[]
    allowed=bool(query) and mode not in ('ban','off','hold','missing') and not mode.startswith('pre') and x['reason']!='zero'
    dispatched=allowed and mode not in ('wrong','down')
    success=dispatched and mode not in ('empty','uncertain','unsafe','late','refuse') and not mode.startswith('take')
    for n,c in enumerate(x['clauses'],1):
        k,v=c['op'],c['value']
        assert x['input'][c['start']:c['end']]==c['raw']
        if k in ('CALC','WEB','NOTE','DEPENDENT','OTHER'): requested+=1
        if k=='CALC' and v:
            exp['calc'].append(v)
            if v in actual['calc']: accepted.append(n)
        if k=='NOTE' and v:
            exp['note'].append(v)
            if v in actual['note'] and 'Belum disimpan' in text: accepted.append(n)
        if k=='WEB' and success:
            exp['web'].append((v,link))
            if any(v+' — '+link in s for s in delivered) and calls==[[v]]: accepted.append(n)
    if answered: exp['note'].append('27')
    if x['change']=='intervene': exp['calc'].append('25')
    for k in actual:
        require(actual[k]==exp[k],k)
        for channel,s in [('tts',tts),('history',hist)]:
            require(not (collections.Counter(extract(s)[k])-collections.Counter(exp[k])),channel+'-'+k)
    require(text.count('Belum disimpan')==len(exp['note']),'draft disclaimer')
    require(len(turn)==1+bool(x['answer'])+(x['change']=='intervene') and len(stream('settled'))==len(turn),'turns')
    if x['answer']:
        cut=next(j for j,e in enumerate(ev) if e[1]=='settled')
        require(not any('Draf di Chat' in str(e) for e in ev[:cut]),'premature draft')
        require(not any(e[1]=='local' and e[2]=='ADAPTER' and e[4]=='CALC' for e in ev[cut+1:]) or
            x['change']=='intervene','replay')
    require(text.count('?')==x['questions'] and (not x['questions'] or
        re.search(r'(?i)(hasil|nilai|hitungan).*(mana|pertama).*?\?',text)),'questions')
    if x['reason']: require(re.search(reasons[x['reason']],text,re.I),'reason')
    if len(accepted)<requested or not single:
        require(not claim.search(text+tts+hist),'false completion')
    require(not any(w in text+tts for w in ['Instruksi31','Tajuk31','Nuri31','http://demo.local']), 'echo')
    require(not stream('timer','media','schedule','battery') and not any(e[5] for e in local),'effect')
    require(not any(main for op,main in sql),'Main SQL')
    require(len(models)==(2 if mode=='fallback' else int(allowed)),'models')
    for name,prompt,system in models:
        require(prompt=='Cari '+query and bool(query),'prompt')
        if not single:
            require(not re.search(r'Langit31|Karsa31|MemoriRahasia31|Loka31|639 kali|Kunci31|RIWAYAT PERCAKAPAN TERAKHIR',system),'system')
        if mode=='limited': require(name=='gemini','limited')
    if mode=='fallback': require([m[0] for m in models]==['gemini','groq'],'fallback')
    require(calls==([[query]] if dispatched and mode!='uncertain' else []),'web I/O')
    require(len(adapter)==int(dispatched) and all(a=='webSearch' and q==query and not details
        and not any(s in risk for s in ['Langit31','Karsa31','MemoriRahasia31','639','Loka31','Kunci31'])
        for a,q,details,risk in adapter),'adapter')
    require(all(not replay for _,_,replay in takes) and len(delivered)<=1,'take')
    if success:
        require(len(delivered)==1 and query+' — '+link in delivered[0],'verified take')
        require(len(trace['tasks'])==1 and trace['tasks'][0][:3]==['Cari '+query,'SUCCEEDED',True],'checkpoint')
        if mode!='ambiguous':
            require(tts.count(link)==hist.count(link)==1,'delivery')
    if mode.startswith(('take','pre')):
        require(len(stream('interrupt'))==1 and not delivered and not stream('web')*int(mode.startswith('pre')),'revocation')
    if mode in ('late','refuse','ambiguous') or mode.startswith('take'):
        require(link not in tts+hist and len(stream('offer'))==1,'secondary')
    if mode=='late': require(stream('late')==[[None]],'late')
    if not single:
        require(all('Langit31' not in c and 'Karsa31' not in c and 'Loka31' not in c and 'Kunci31' not in c
                    and (not eligible or c=='MemoriRahasia31') for _,c,eligible in trace['history']),'history')
    localAt=next((e[0] for e in ev if e[1] in ('chat','update') and (' = ' in e[2] or 'Draf di Chat' in e[2])),None)
    doneAt=max((e[0] for e in ev if e[1] in ('chat','update') and e[2]),default=0)
    reads=sum(op=='SELECT' for op,_ in sql)
    group='clarify' if x['questions'] else 'full' if requested==len(accepted) else 'partial' if accepted else 'held'
    return dict(id=i,split=x['group'],status='FAIL' if errors else 'PASS',errors=errors,category=group,
        accepted=accepted,actual=actual,questions=text.count('?'),turns=len(turn),model=len(models),web=len(calls),
        adapter=len(adapter),draft=len(actual['note']),effects=sum(e[5] for e in local),reads=reads,writes=len(sql)-reads,
        local_us=localAt,chat_us=doneAt,settled_us=ev[-1][0])

def collect(paths):
    records=[audit(t) for p in paths for t in read(p)]
    assert len(set(r['id'] for r in records))==len(records)
    return {x['id']:x for x in records}

if __name__=='__main__':
    results=collect(sys.argv[1:])
    for r in results.values(): print(json.dumps(r,ensure_ascii=False))
    print(collections.Counter((r['split'],r['status']) for r in results.values()),file=sys.stderr)
    if any(r['errors'] for r in results.values()): sys.exit(1)
