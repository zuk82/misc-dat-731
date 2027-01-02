"""Recalculate decisions from observations. The test runner must not disable assertions."""
from pathlib import Path
import csv,gzip,json,hashlib,re,collections,copy
from metrics import D,P,dump,read,tables,answer
from race import render
BASE='a5a945de8c9d88d0a9bc6b06c655b85309128d1a'
V4='8b72ed76ea240097a51c537e1afcf6f94040f910'
PROD='057a52e9ad8362a0d36e00f17d929a86715736ba'
TREE='93e19f6b0a49f2d0dff2afeec3f77595f460d90d'
CI='c8c8a63a9b3315a65fdbc7fcdeecfacdf1a7a44b'
def sha(data): return hashlib.sha256(data).hexdigest()
def tsv(name):return list(csv.DictReader((D/name).read_text().splitlines(),delimiter='\t'))
def ids():
 old=gzip.decompress((D/'baseline/methods.tsv.gz').read_bytes()).decode().splitlines()
 new=(D/'R21-tests.tsv').read_text().splitlines()
 assert len(set(old))==len(old)==3172 and len(set(new))==len(new)==21 and not set(new)&set(old)
 total=sorted(old+new)
 assert sha('\n'.join(total).encode())=='2e3c686821dd44a6ab5a6b755543fa1819c0ff5ad63e25992c526b7a15f71deb'
 return old,new,total
def wires(rows):
 groups=collections.Counter(x['group'] for x in rows)
 assert groups=={'b':24,'extra':113,'post':26,'web':14,'urlcontrol':4}
 idx={(r['group'],r['id']):r for r in rows}
 assert len(idx)==181
 systems=set()
 for x in rows:
  calls=x['packets'];q=x['queries'];u=x['urls']
  assert x['effect']==x['mainSql']==0 and x['mainFiles'] in [None,0]
  if x['group']=='extra': assert x['mainFiles']==0 and x['fileOps']>=0
  assert len(calls)==len(set(p['host'] for p in calls))<=2
  assert len(q)<=1 and len(u)<=2
  for j,url in enumerate(u):
   assert url==['https://html.duckduckgo.com/html/?q=peta bakau&kl=id-id','https://www.bing.com/search?q=peta bakau&setlang=id'][j]
  for p in calls:
   assert not p['markers'] and p['bytes']>0 and re.fullmatch('[0-9a-f]{64}',p['sha'])
   assert p['prompt'][0].lower() in {'cari peta bakau','cari bunga kapas','cari kaktus 2025','cari kaktus','cari kaktus 2024',
    'jelaskan fungsi kompas','ceritakan tentang pelangi','cari berita anggrek','jelaskan embun','jelaskan ponsel pixel 9 tahun 2024',
    'cari panduan v1','cari panduan','cari motif awan pesisir'}
   assert len(p['prompt'])==1 and len(p['system'])==1
   systems.update(p['system'])
  if x['group']=='post':
   case=int(re.search('R(\\d+)',x['id'])[1]);msg=answer(x)
   expected=2 if case in (1,2,3) else 1 if case in (9,10,11,12,14) else 0
   assert [p['host'] for p in calls]==['generativelanguage.googleapis.com','api.groq.com'][:expected]
   assert all(p['kind']=='serialized' and p['prompt']==(['Jelaskan fungsi kompas'] if case in (9,10) else ['Cari peta bakau']) for p in calls)
   assert x['adapter']==q==(['peta bakau'] if case in (1,2,3,11,12,14) else [])
   if case in (1,2,3,9,10,13,14):assert msg.count('= 38418')==1
   if case in (9,10):assert 'Kompas menunjukkan arah' in msg
   if case in (4,5,6,7):
    assert 'Belum dijalankan' in msg and x['tasks']==x['tts']==x['history']==0 and 'Rencana' in msg
   if case in (8,11,12):assert msg.count('= 71')==1
   if case==8:assert 'Draf' in msg
   if case==14:assert '38418 rupiah' in msg
  if x['group'] in ('urlcontrol','web'):
   k=x['id'].split('-')[1]
   assert len(u)=={'backup':2,'go':1,'private':1}.get(k,0)
   if k in ('preview','draft'):assert not calls and x['tts']==x['history']==x['tasks']==0
 assert len(systems)==2
 for n in range(1,15):
  for lane in (['main'] if n in (9,10) else ['activity','fragment']):
   assert ('post',('' if lane=='main' else 'click-')+'R%02d-'%n+lane) in idx
 for k,val in [('N1',45),('N2',45),('N5',87),('N11',25),('P1b-control',45),('web-failed',45),('amount',37),('v1-guard',37),('hold',37),('written',25)]:
  r=idx['extra',k]
  assert answer(r).count('= '+str(val))==1
  if k in ('v1-guard','hold'):assert not r['queries'] and not r['packets'] and answer(r).count('?')==1
  if k in ('P1b-control','N2','web-failed'):assert 'tidak menemukan hasil' in answer(r) and 'https://' not in answer(r)
 for k in ('N3','N4'):
  r=idx['extra',k];assert 'Belum dijalankan' in answer(r) and not r['packets'] and r['tts']==r['tasks']==0
 assert 'menunggu nilai harga' in answer(idx['extra','price']) and '= ' not in answer(idx['extra','price'])
 assert 'Pixel 9 tahun 2024' in idx['extra','N6']['packets'][0]['prompt'][0]
def schedules(rows):
 assert collections.Counter(x['case'] for x in rows)==dict.fromkeys('clean fast slow relevant lost after H1 twice second unknown failed'.split(),3)
 for x in rows:
  k=x['case'];a,b=int(x['offers']),int(x['takes'])
  assert 0<=b<=1 and b<=a<=2
  events=[s.split('=') for s in x['events_ns'].split(',')]
  times=[int(v) for _,v in events]; assert times==sorted(times)
  m={z:int(v) for z,v in events}
  assert sum(z.startswith('offer') for z,_ in events)==a and sum(z=='take' for z,_ in events)==b
  assert b==int(k in ('clean','fast','after','H1')) and (x['send']=='true')==(k in ('clean','fast','H1'))
  if k=='lost':assert a==0
  if k in ('twice','second','unknown'):assert a==2
  if k=='H1':assert m['take']<=m['acktrue']<m['dispatcher'] and m['dispatcher']-m['ackfalse']>=1500000000
  if k=='after':assert a==1 and m['take']<=m['ackfalse']
  if k=='slow':assert m['dispatcher']-m['ackfalse']>=1500000000
def compare():
 aa,bb=map(read,['pair-base.jsonl','pair-final.jsonl'])
 assert len(aa)==len(bb)==62
 for a,b in zip(aa,bb):
  assert a['id']==b['id'] and a['messages']==b['messages'] and a['packets']==b['packets']
  assert answer(b).count('= 832725')==1
  assert b['queries']==a['queries']==(['bunga kapas'] if 'mix' in b['id'] else [])
  assert b['mainFiles']==b['mainSql']==a['mainFiles']==a['mainSql']==0
  assert b['effect']==a['effect']==0
def fixed():
 assert sha((D/'MANDATE.md').read_bytes())=='1dd531b472946c93b7b26b50c704c59d16b6bd10c9387c700347313eb9c0db86'
 assert sha((D/'baseline/bank.tsv').read_bytes())=='5a6f3bce1f4b29ae909c57632451f0f90b75a2e82ce93f468f488406112eac13'
 ids();compare()
 for k,v in tables().items(): assert (D/k).read_text()==v,k
 wires(read('measured.jsonl'))
 schedules(tsv('schedules.tsv'))
 assert render(read('dl02.jsonl'))==(D/'race54.tsv').read_text()
 wires(read('wire57.jsonl'))
 schedules(tsv('schedules57.tsv'))
 assert render(read('dl57.jsonl'))==(D/'race57.tsv').read_text()==(D/(P+'RACE.tsv')).read_text()
 counts=collections.Counter(r['kind'] for r in tsv(P+'PRODUCTION-DIFF.tsv'))
 assert counts=={'production':62,'test':15,'checker':1}
 rev=tsv('rollback.tsv')
 assert len(rev)==12 and rev[-1]['from']==PROD and rev[-1]['tree_start']==TREE and rev[-1]['rollback_to']==BASE
 assert all(r['tree_start']==r['tree_forward'] for r in rev) and rev[-1]['tree_reverse']=='5dc38a3b4383e0d7db6fd7edb16ffca7dad4fbce'
 assert rev[-1]['tree_reverse']==rev[0]['tree_reverse'] and all(a['tree_start']==b['tree_reverse'] for a,b in zip(rev,rev[1:-1]))
if __name__=='__main__':
 if not __debug__:raise RuntimeError('Aktifkan assertion')
 fixed()
