"""Validate the observed fixtures, separately from future O3 conformance."""
from pathlib import Path
import sys,hashlib,csv,json,re
from collections import Counter
D=Path(__file__).resolve().parents[1]
P='ASU-WO031-R2-0-'
RUN='closure/dl02/runs.jsonl'
PART=P+'PARTIAL-RACE.tsv'
SUMMARY='closure/transport.tsv'
LIMIT=1500000000
def ok(condition,label):
 if not condition:raise ValueError(label)
def tsv(d,n):
 return list(csv.reader((d/n).read_text().splitlines(),delimiter='\t'))[1:]
def read(d,n):return [json.loads(b) for b in (d/n).read_bytes().splitlines()]
def render(head,body):return '\n'.join('\t'.join(map(str,r)) for r in [head.split(),*body])+'\n'
def race(r,new=False,lost=False):
 t=r['trace'];case=r['case'];part=case=='partialRace';control=case in ('twice','second')
 ok(all(len(e)==6 and type(e[0]) is int and e[0]>=0 for e in t),'structure.trace')
 def ev(k):return [x for x in t if x[1]==k]
 def vals(k):return [x[2] for x in ev(k)]
 def one(k):
  a=ev(k);ok(len(a)==1,'single.'+k);return a[0]
 def chain(*events):
  seq=[one(x) if isinstance(x,str) else x for x in events]
  ok(all(a[0]<=b[0] and t.index(a)<t.index(b) for a,b in zip(seq,seq[1:])),'causal.'+seq[0][1])
 claim='FAILED/partial' if part else 'SUCCEEDED/closed'
 ok(one('claim')[2]==claim and (r['partial'],r['closed'])==(int(part),int(not part)) and r['journal'].count('root/'+claim)==1,'claim')
 ok(r['fixture'] is True and r['mainSql']==r['effects']==r['model']==0,'fixture')
 ok(vals('web')==r['web']==(['kenari','nilam'] if part else ['kenari']) and vals('action')==r['actions']==['webSearch']*len(r['web']),'providers')
 cas=[x.split('/') for x in vals('cas')]
 ok(all(len(z)==3 and re.fullmatch('-?[0-9]+',z[2]) for z in cas),'cas.format')
 ok(sorted(x[1] for x in cas)==(['1'] if control else ['0','1']),'cas')
 win=next(x[0] for x in cas if x[1]=='1')
 ok(win in ('A','B'),'winner')
 if not control:
  ok(sorted(x[0] for x in cas)==['A','B'] and one('owner')[2]==win,'owner')
  ok(sorted(vals('initial'))==sorted(vals('beforeCas')) and sorted(x.split('/')[0] for x in vals('initial'))==['A','B'] and len({x.split('/')[1] for x in vals('initial')})==1,'snapshot.identity')
  for z in ev('initial'):
   for y in ev('beforeCas'):
    chain(z,y)
    for u in ev('cas'):chain(y,u,'owner','claim')
  loser='A' if win=='B' else 'B'
  chain(next(x for x in ev('cas') if x[2].startswith(loser+'/')),next(x for x in ev('finished') if x[2]==loser),'owner')
 else:
  ok(vals('priority')==[41,52] and vals('interrupt')==[case],'oracle000')
  chain('cas','claim')
 ok(len(ev('offer'))==2 and r['rounds']['chat']==2,'offer.count')
 ok(vals('offer')==[win+'/chat']*2,'recipient.channel')
 o,p=ev('offer')
 ok(len(ev('ack'))==(1 if lost else 2),'ack.count')
 ok(all(type(v) is bool for v in vals('ack')) and vals('ack')==([False] if lost else [False,not control]),'ack.sign')
 ok(len(ev('take'))==len(ev('ack')),'take.count')
 n=ev('take')[0];a=ev('ack')[0]
 ok(n[2]=='-','negative.take')
 chain('claim',o,n,a,p,'old')
 ok(len({x[3] for k in ('take','ack','offer') for x in ev(k)})==1 and len(ev('late'))==2,'thread')
 if lost:
  ok(vals('lost')==[win],'lost')
  chain('old','lost','return')
 else:
  u=ev('take')[1];v=ev('ack')[1]
  chain('old',u,v,'return')
  ok((u[2]=='-')==control,'take.sign')
 if control:chain(a,'yield','interrupt',p)
 else:
  gap=one('gap')
  end=[x for x in ev('end') if x[2]=='1/true']
  ok(len(end)==1 and end[0][3:]==[gap[3],gap[4],1] and gap[4]>0,'tx.outer')
  end=end[0]
  succ=[z for z in ev('success') if z[3:]==end[3:]]
  ok(len(succ)==1 and vals('tentative')==vals('readB')==['child+retired'] and vals('notified')==[True],'tx.commit')
  chain('claim',gap,'waiting',o)
  chain(a,'released','tentative',succ[0],end,'writerReturn')
  chain(end,p)
  chain(end,'notified')
  ok(vals('readA')==vals('resume')==[claim.split('/')[0]],'readback')
  if not new:chain(a,'yield','released')
  if new or (not lost and not part):
   chain(a,'blocked','dispatcher',p)
   ok(one('dispatcher')[3]==one('blocked')[3]!=a[3],'dispatcher.thread')
  if not new and not part and not lost:
   ok(one('dispatcher')[0]-one('blocked')[0]>=1665000,'dispatcher.delay')
  if new:
   ok(r['task']=='r4-a' and type(r['version']) is int and r['version']==1,'result.version')
   ok(vals('attempt')==[f'r4-a/{case}/1/{win}/chat/{j}' for j in [1,2]],'attempt')
   ok(vals('repeatDenied')==[win,win] and vals('signal')==vals('blocked')==vals('dispatcher')==[win],'worker')
   chain(o,ev('attempt')[0],'t0',n,ev('repeatDenied')[0],a,'signal','released')
   chain(p,ev('attempt')[1],u,ev('repeatDenied')[1],'render',v)
   ok(one('t0')[3]==a[3]==one('signal')[3],'conflict.thread')
   if r['delay']:
    chain(end,'dispatcher')
    ok(one('dispatcher')[0]-one('blocked')[0]>=r['delay']*1000000,'dispatcher.delay')
 ok(vals('finished').count(win)==1,'finish')
 finish=next(e for e in ev('finished') if e[2]==win)
 chain(ev('ack')[-1],finish,'return','beforeReopen','reopen','ownerOk')
 good=not (lost or control)
 message='• kenari — https://example.org/r4-kenari\n'+('Bagian yang belum tersedia — nilam\nPencarian tidak menemukan hasil. Coba kueri alternatif.' if part else '✅ Tujuan selesai dan bukti hasil terverifikasi: Semua hasil pencarian terverifikasi.')
 ok(r['counts']==('101' if good else '000') and r['voice']==[] and r['history']==r['chat']==vals('render')==([message] if good else []),'final.outcome')
 ok(one('ownerOk')[2]==int(good) and one('beforeReopen')[2]==', '.join(r['counts']),'final.counts')
 if good:
  ok(u[2]==message,'result.identity')
  chain(u,'render',v)
  scale=1 if new else 1000
  t0=one('t0')[0] if new else None
  times=[n[0],a[0],one('dispatcher')[0] if ev('dispatcher') else None,one('released')[0],end[0],u[0],v[0],one('return')[0]]
  delta=(u[0]-t0) if new else None
  return ['DL02' if new else 'CP41',case,r.get('round','-'),r.get('delay',0 if part else 1665),win,claim,'chat',r.get('version','NA'),t0 if new else 'NA',*[x*scale if x!=None else 'NA' for x in times],(u[0]-n[0])*scale,(u[0]-a[0])*scale,delta if new else 'NA',times[2]-a[0] if new else 'NA',end[0]-one('released')[0] if new else 'NA',u[0]-times[2] if new else 'NA','101',('DENY' if delta>=LIMIT else 'IN_WINDOW') if new else 'NA']
def timing(d):
 base=read(d,'race.jsonl')
 ok([r['case'] for r in base]==['fullRace','partialRace','twice','second'],'race.set')
 result=list(filter(None,(race(r) for r in base)))
 extra=read(d,'extra.jsonl')
 ok([x['case'] for x in extra]==['fullRace','partialRace'],'extra.set')
 for r in extra:race(r,lost=True)
 trials=read(d,RUN)
 ok(len(trials)==16,'runs')
 for i,r in enumerate(trials):
  pre=['full','partial'][i%2];delay=i%4>=2
  ok((r['case'],r['delay'],r['round'])==(pre+'Race',1665 if delay else 0,i//4),'schedule')
  ok(r['junit']==[pre+('Delayed' if delay else 'Race'),'1','0','0'],'junit')
  result.append(race(r,True))
 return render('source case round delay_ms winner claim channel fixtureVersion t0_ns tTakeNegative_ns tAckNegative_ns tDispatcherReturn_ns tWriterRelease_ns tTransactionEnd_ns tTakePositive_ns tAckPositive_ns tReturn_ns deltaTake_ns deltaAck_ns deltaConflict_ns dispatcherFromAck_ns finalityFromRelease_ns positiveFromDispatcher_ns V4 O3_time',result)
def jvm(d):
 base=tsv(d,'A1.tsv')+tsv(d,'H.tsv')
 replay=tsv(d,'clean-replay.tsv')
 ok(len(base)==12 and len(replay)==11 and set(tuple(r[:8]) for r in replay)==set(tuple(r[:8]) for r in base),'replay')
 for name,channel,offers,takes,send,A,B,C,trace in base+replay:
  keys,us=zip(*(v.split('=') for v in trace.split(',')))
  times=list(map(int,us))
  ok(sorted(times)==times and keys[-1]=='end' and channel=='A/CHAT','jvm.causal')
  ok([z for z in keys if z.startswith('offer')]==['offer'+str(i+1) for i in range(int(offers))] and keys.count('take')==int(takes),'jvm.quantity')
  ok((send=='true')==('outcomeACCEPTED' in keys) and (send=='true')==(name in ('fast','slow','clean')),'jvm.return')
  count=0
  for i,k in enumerate(keys):
   if k.startswith('offer'):
    count+=1
    window=keys[i+1:next((j for j in range(i+1,len(keys)) if keys[j].startswith('offer')),len(keys))]
    if name=='lost':ok('outcomeSTOP' in window,'lost.stop');continue
    ok(window.count('acktrue')+window.count('ackfalse')==1,'jvm.ack')
    if 'acktrue' in window:ok('take' in window and window.index('take')<window.index('acktrue'),'jvm.take')
    if 'txEnd' in window:ok(window.index('release')<window.index('txEnd')<window.index('ackfalse'),'jvm.tx')
  if name=='H1':
   ok(keys.index('ackfalse')<keys.index('outcomeCONFLICT')<keys.index('offer2')<keys.index('acktrue')<keys.index('dispatcher') and times[keys.index('dispatcher')]-times[keys.index('acktrue')]>=1500000,'H1')
  if name=='failed':ok('outcomeSTOP' in keys and 'ackfalse' in keys,'failed.stop')
  if name in ('second','twice'):ok(keys.count('outcomeCONFLICT')==2 and takes=='0','H2')
def transport(d):
 out=[];labels='38412 system38412 38418 68491 system68491 73654 Tunas684'.split()
 hashes=[]
 for n in ['post','web','urlcontrol']:
  for r in read(d,n+'.jsonl'):
   ident=r['id'];trace=r['events'];posts=[z for z in trace if z[1]=='post']
   markers=[word for i,word in enumerate(labels,7) if any(e[i] for e in posts)]
   if n=='post':
    hashes.extend((ident,e[4],e[6]) for e in posts)
   out.append([n,ident,len(posts),','.join(e[4] for e in posts) or '-',sum(e[1]=='url' for e in trace),sum(e[1]=='web' for e in trace),','.join(markers) or '-'])
 ok(Counter(hashes)==Counter(tuple(row[:3]) for row in tsv(d,'post-compare.tsv') if row[3]=='True'),'post.digest')
 for l in (d/'b14/relay.txt').read_text().splitlines():
  if not l.startswith('B14 model '):continue
  _,_,case,calls,complete=l.split()
  names=calls[6:].split(',') if calls!='calls=none' else []
  ok((complete=='complete=true')==(case in ['valid','rate']),'provider.outcome')
  ok(names=={'rate':['G','Q','Q2','G2'],'valid':['G','Q'],'before':[],'partial':['G'],'revoke':['G']}[case],'provider.calls')
  out.append(['mock',case,'NA',','.join(names) or '-','NA',len(names),complete])
 return render('source id POST destinations URL web_or_mock_calls markers_or_completion',out)
def controls(d):
 rows=tsv(d,PART)
 ok(all(r[23]=='101' for r in rows),'controls.outcome')
 ok(len(rows)==18 and len([r for r in rows if r[-1]=='DENY'])==8,'controls.design')
 out=[]
 for src,case,round_,delay,*z in rows[2:]:
  expected='DENY' if int(delay) else 'IN_WINDOW'
  out.append([case,round_,delay,'positive' if int(delay)==0 else 'negative',z[-1],expected,'PASS' if z[-1]==expected else 'FAIL'])
 for lab in ['clean','failed','after','lost']:
  r=next(r for r in tsv(d,'clean-replay.tsv') if r[0]==lab)
  out.append([lab,'JVM',0,'positive send',r[4],'true','PASS' if r[4]=='true' else 'FAIL'])
 return render('id round delay_ms assertion actual target verdict',out)
def validate(d,write=False):
 for n,fn,label in [(PART,timing,'timing'),(SUMMARY,transport,'transport'),('closure/controls.tsv',controls,'control')]:
  content=fn(d)
  if write:(d/n).write_text(content)
  ok((d/n).read_text()==content,'cross.'+label)
 jvm(d)
 report=dict((r[0],r) for r in tsv(d,P+'REPRODUCTION.tsv'))
 ok('38412' in report['P1-B1'][2] and 'R09' in report['P1-B1'][2] and '1 POST' in report['P1-B2'][2],'cross.private')
 ok('send=false' in report['H1'][2] and '000' in report['H2'][2],'cross.outcome')
 for x in tsv(d,PART)[:1]:
  ok(all(str(int(x[i])//1000) in report['P1-A1'][2] for i in (9,10,11,12,13,14,15)),'cross.original')
 # The frozen report is the original CP41 claim. Closure verdicts are derived separately.
 a=tsv(d,P+'ACCEPTANCE.tsv')
 opened=any(r[6] for r in tsv(d,'b14/open.tsv'))
 ok([r[0] for r in a if r[1]=='PARTIAL']==(['B14','AC03'] if opened else [] ) and all(r[1] in ('PASS','PARTIAL') for r in a),'historical.acceptance')
 if (d/(P+'CLOSURE-ACCEPTANCE.tsv')).exists():
  from gates import evaluate
  ok((d/(P+'CLOSURE-ACCEPTANCE.tsv')).read_text()==evaluate(d),'cross.acceptance')
if __name__=='__main__':
 validate(D,'--write' in sys.argv)
 print('Semantic PASS')
