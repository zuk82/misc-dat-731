"""Proof-derived tables and cross-checks. No live network or credentials."""
from validate import *
def content(name): return (D/name).read_text()
def obj(name): return json.loads(content(name))
def regression():
 old,new,total=ids()
 for n,rows in [(89,old),(92,total)]:
  tally=collections.Counter(tuple(s.split('\t')[:2]) for s in rows)
  suites=obj(f'ci{n}-summary.json')
  assert len(tally)==sum(map(len,suites.values()))==(324 if n==89 else 332)
  assert tally=={(m,x['name']):x['tests'] for m,arr in suites.items() for x in arr}
  assert all(x['failures']==x['errors']==x['skipped']==0 for arr in suites.values() for x in arr)
  assert sha('\n'.join(sorted(rows)).encode()) in content('ci92.txt')
 for n,count in [(90,17),(91,1)]:
  assert sum(x['failures'] for g in obj(f'ci{n}-summary.json').values() for x in g)==count
 def errors(n):
  return set(re.findall(r'^(\S+) > (.+) FAILED$',content(f'ci{n}.txt'),re.M))
 assert len(errors(90))==17 and len(errors(91))==1
 failed90,failed91=errors(90),errors(91)
 changes={'CrashLoggerTest':'I05 metadata saja','Consent19Test':'I06 penarikan dan sukses dibatasi dua upaya',
 'Outer30Test':'I29 raw SQL untuk konflik, CAS terpisah','Router26Test':'I12 observasi tanpa label ditahan',
 'P4E1BRoutingFallbackTest':'I18 web baru ditolak, positif eksplisit dan anggaran dua',
 'LlmProviderHttpTest':'I14 endpoint palsu mengikuti path resmi','TwoBrainAdaptiveTest':'I15 sukses keempat dilarang'}
 table=[['modul','kelas','metode','asal','gagal_90','gagal_91','hasil_JUnit_92','delta_di_tingkat_berkas']]
 for s in total:
  m,c,f=s.split('\t')
  table.append([m,c,f,'#89' if s in old else 'R2-1',int((c,f) in failed90),int((c,f) in failed91),'PASS',changes.get(c.split('.')[-1],'-')])
 assert [sum(x[i] for x in table[1:])for i in (4,5)]==[17,1]
 return dump(table)
def rawcheck(rows,data):
 seen=collections.Counter()
 for x in rows:
  for p in x['packets']:
   if p['kind']!='serialized':continue
   s=data[p['sha']]
   seen[p['sha']]+=1
   assert sha(s.encode())==p['sha'] and len(s.encode())==p['bytes']
   q=json.loads(s)
   assert not any(w in json.dumps(q,ensure_ascii=False) for w in '38412 38418 68491 68498 73654 73662 832741 832725 Sawo314 Tunas684 Flora928 83951'.split())
   if 'messages' in q:
    assert p['host']=='api.groq.com' and [x['role'] for x in q['messages']]==['system','user']
    sysmsg,user=[m['content'] for m in q['messages']]
   else:
    assert p['host']=='generativelanguage.googleapis.com'
    sysmsg,=[i['text'] for i in q['systemInstruction']['parts']]
    user,=[i['text'] for m in q['contents'] for i in m['parts']]
   assert p['system']==[sha(sysmsg.encode())] and p['prompt']==[user]
   assert p['system'][0] in ('de84f75f2dfd14ed18c8d94c7da48d883907397659411fef3b43ef5fbaa35ad2','fbf65449ef601dc9b3a9d72e1be6dfd1d8d17ebe42b8470bf21a4cedbe752345')
 assert len(data)==len(seen)==5 and sum(seen.values())==36
def transport():
 rows=read('wire57.jsonl')
 rawcheck(rows,obj('public-bodies.json'))
 table=[['uji','jalur','provider','upaya','byte_model','HTTP_web','byte_URL','hasil','bukti']]
 assert content('bytes.tsv')==content('baseline/bytes.tsv')
 old=tsv('score.tsv')
 assert len(old)==9 and sum(int(x['bytes'])for x in old)==1720
 for x,b in zip(old,tsv('bytes.tsv')):
  a=x['providers'].split(',') if x['providers']!='-' else []
  assert x['ID']==b['case'] and len(set(a))==len(a)==int(b['providers'])<=2
  assert x['http']==b['http'] and int(x['http'])<=2 and x['bytes']==b['request'] and x['urlBytes']==b['url']
  assert int(x['links'])==int(x['ID']=='net-primary')
  table.append([x['ID'],'T1 tiruan',x['providers'],len(a),x['bytes'],x['http'],b['url'],'tautan '+x['links']+', parsial '+b['partial'],'bytes.tsv score.tsv'])
 stages=dict(before='',revoke='G',aba='G',profile='G',cancel='G',partial='G',valid='G,Q',rate='G,Q',direct='G',timeout='G,Q',stop='G')
 test=re.findall(r'^R21 (\w+) calls=(\S*) complete=(\w+)$',content('network.txt'),re.M)
 assert [x[0]for x in test]==list(stages)
 for k,ls,end in test:
  assert ls==stages[k] and end==str(k in ('valid','direct','timeout')).lower()
  table.append([k,'flow lokal',ls or '-',len(ls.split(',')) if ls else 0,'NA','NA','NA','complete='+end,'network.txt'])
 for x in rows:
  if x['group'] not in ('post','web','urlcontrol'):continue
  p=x['packets']
  table.append([x['id'],x['group'],','.join(i['host'] for i in p) or '-',len(p),sum(i['bytes']for i in p),len(x['urls']) if x['group']!='post' else 'NA','NA','adapter '+str(len(x['adapter']))+', URL terdekode '+str(len(x['urls'])),'wire57.jsonl public-bodies.json'])
 for h in ['gemini','groq']:
  for phase,a,b in [('before',0,0),('write',1,0),('valid',1,1)]:
   assert f'B14 {h} {phase} open={a} payload={b}' in content('recheck57.txt')
   table.append([phase,'koneksi lokal',h,'NA','NA','NA','NA',f'open={a} payload={b}','recheck57.txt'])
 for case,e in [('endpoint','substitusi tujuan diblokir sebelum body'),('redirect','tujuan beda origin ditolak sebelum DNS')]:
  table.append([case,'komponen','-','NA','NA','NA','NA',e,'LlmProviderHttpTest / TransportBudgetR21Test dan WebPageReaderTest'])
 return dump(table)
def authority():
 tools=tsv('baseline/tools.tsv')
 proof=content('recheck57.txt')
 entries=re.findall(r'B14 tool (\S+) ON=ALLOW OFF=MODE_OFF',proof)
 assert len(set(entries))==len(entries)==len(tools)==20 and set(entries)=={x['action']for x in tools}
 assert 'UI switched clip=false chooser=false auto=false manual=false' in proof and 'UI same clip=true chooser=true auto=false manual=true' in proof
 assert 'UI network clip=true chooser=true auto=false manual=false' in proof and 'old_ticket=deny' in proof and 'crash before=0 after=0' in proof
 assert 'STATUS 6 5 0' in content('rows.txt') and 'STATUS 6 0 0' in content('rows.txt')
 rights=tsv('rights.tsv')
 assert len(rights)==len(set(r['ID'] for r in rights))==22
 for r in rights:
  assert int(r['takeChat'])==int(r['turns'])-int(r['injection']!='-') and r['doubleTake']==r['modelWebEffect']=='0'
 table=[['keluarga','jalur','penerima','hak_diperlukan','kontrol_atau_batas','hasil','bukti','cakupan']]
 for x in tools:
  table.append(['ToolRegistry',x['action'],x['receiver'],x['rights'],x['positive']+' / '+x['negative'],'ON ALLOW, OFF MODE_OFF','recheck57.txt baseline/tools.tsv','ModeGate. Lokasi dan target statis CP47, tanpa efek nyata'])
 for s in content('helpers.tsv').splitlines():table.append(s.split('\t'))
 assert all(len(x)==8 for x in table)
 return dump(table)
def additional():
 return {P+'REGRESSION.tsv':regression(),P+'AUTHORITY.tsv':authority(),P+'TRANSPORT.tsv':transport()}
if __name__=='__main__':
 import sys
 if not __debug__:raise RuntimeError('Aktifkan assertion')
 for k,v in additional().items():
  if sys.argv[1:]==['--write']:(D/k).write_text(v)
  else:assert content(k)==v
