"""Reconcile manual source review, release identities and negative reachability witnesses."""
import csv, gzip, hashlib, re, sys
from pathlib import Path
from collections import Counter,defaultdict
D=Path(__file__).resolve().parents[1]
R=(D/"../../../..").resolve()  # Used only for --repo, portable even when extracted near root.
P='ASU-WO031-R2-0-'
def rows(name):
 p=D/name
 with (gzip.open(p,'rt') if name.endswith('.gz') else p.open()) as f:
  return list(csv.reader(f,delimiter='\t'))[1:]
def table(head,body):
 return ''.join('\t'.join(map(str,r))+'\n' for r in [head.split(),*body])
def graph(n):return rows('b14/'+n+'.tsv.gz')
def sites():
 src={}
 for path,sha,*_ in rows('b14/source.tsv'):
  if '/src/' in path and path.endswith(('.kt','.java')):
   raw=(R/path).read_bytes()
   assert hashlib.sha256(raw).hexdigest()==sha,path
   src[path]=raw.decode().splitlines()
 return src
def witness():
 src=sites()
 match=defaultdict(list)
 for k,events,mode,fam,origin,why,symbols in rows('closure/rules.tsv'):
  for word in symbols.split():match[word].append(k)
 exp=re.compile('|'.join(map(re.escape,sorted(match,key=len,reverse=True))))
 refs=defaultdict(list)
 for path,lines in src.items():
  for j,line in enumerate(lines,1):
   for word in set(exp.findall(line)):
    refs[word,path].append(j)
 out=[[','.join(match[word]),word,path,','.join(map(str,nums))] for (word,path),nums in sorted(refs.items())]
 return table('groups keyword path lines',out)
def sources():
 s=sites()
 files={Path(f).name:f for f in s}
 r=[]
 for e,a,f,n,l,*_ in rows('b14/open.tsv'):
  path=files[f];line=s[path][int(l)-1].strip()
  r.append([e,path,l,hashlib.sha256(line.encode()).hexdigest(),re.sub(r'"[^"]*"','"…"',line)[:105].rstrip().replace('\t',' ')])
 return table('event path line stripped_line_sha256 expression',r)
def exclusions():
 edges=[r for r in graph('edges') if len(r)==10 and r[0] in ('C','W','H')]
 out=[]
 def forbid(cls,key,allow=()):
  hit=[r for r in edges if r[7].split('/')[-1]==cls and r[8].split('$')[0]==key]
  assert all(r[1]==r[7] and r[3] in allow for r in hit),(cls,key,hit[:1])
  out.append([cls,key,len(hit),','.join(sorted({r[3] for r in hit})) or '-'])
 for c in 'ContextReader ContextGate ScopedRead ScopeGate Projection ScopedPreference Observations SituationEngine'.split():
  forbid(c,'<init>',('<init>',))
 for c,keys in {
  'ActionExecutor':'runGuardedActionResult setVerifyTextOverride setScreenObserverOverride',
  'AsuChatOrchestrator':'withCurrentConversationScope setFollowUpBrainOverride setBeforeExpiredInspectionPersist setExpiredInspectionChainLauncher setOnExpiredInspectionChainSaved',
  'MultiStepPlanner':'setTermuxProbeOverride setObservationWaitOverride setActionDispatchOverride setPersistenceReadOverride',
  'SearchWrites$Observed':'mutate writing','ControlWrite':'changing','DeliveryAuthority':'changing','SearchPublication':'changing plannerWrite',
  'TermuxBridge':'executeSimple','UserPrefs':'changeScope','Inventory':'filtered','MediaSessionPlaybackProbe':'setSessionReaderOverride',
  'CameraOpaqueUiPolicy':'setDeclaredHandlerPackagesOverride','WebSearchClient':'setFetcher','ActiveMemoryManager':'setBeforeDVerifiedExperienceWriteRecheck setDuringContextRetrieval setBeforeDVerifiedExperienceReadRecheck',
  'Countdown':'setDraftAdapter','MemorySettingsActions':'setAfterFactsRead','AttestationAuthority':'setClock'
 }.items():
  for key in keys.split():forbid(c,key)
 for key in ('createAndDispatchJobAsync','dispatchJob'):forbid('TermuxJobManager',key,(key+'$default',))
 fields='verifyTextOverride followUpBrainOverride termuxProbeOverride observationWaitOverride actionDispatchOverride persistenceReadOverride sessionReaderOverride declaredHandlerPackagesOverride observationOverride beforeExpiredInspectionPersist expiredInspectionChainLauncher onExpiredInspectionChainSaved'.split()
 for field in fields:
  writes=[r for r in edges if r[0]=='W' and r[8]==field]
  assert writes and all(r[3].startswith('set'+field[0].upper()+field[1:]) for r in writes),field
  out.append([writes[0][7].split('/')[-1],'write.'+field,len(writes),','.join({r[3] for r in writes})])
 return table('class target C_H_or_W only_source',out)
def resolve():
 m={r[0]:r for r in graph('methods')}
 b={r[0]:r for r in graph('bindings')}
 x={r[0]:r for r in rows('closure/expressions.tsv')}
 fam={r[0]:r for r in rows('b14/receivers.tsv')}
 fam['ACT']=['ACT','tiket','owner aksi','target dan efek spesifik','ACT','cek akhir','replay']
 rules={}
 for g,events,k,fs,origin,reason,_ in rows('closure/rules.tsv'):
  for e in events.split(','):
   assert e not in rules
   rules[e]=(g,k,fs,origin,reason)
 q=rows('b14/open.tsv')
 assert len(q)==268 and {r[0] for r in q}==set(rules)==set(x)=={e for e,r in b.items() if r[-1]!='-'}
 assert Counter(r[7] for r in q if r[6]=='0')==dict(argument=52,setter=13,default=3,null_or_cycle=3,coroutine=1,**{'argument,return':2,'return':1,'opcode:0':1})
 out=[]
 for e,a,file,method,l,_,ct,kind in q:
  _,caller,line,ord_,prod,ids,gap=b[e]
  assert (a,l,file,method)==(caller,line,m[a][4],m[a][2])
  assert x[e][2]==l and x[e][1].endswith('/'+file)
  g,k,fs,origin,reason=rules[e]
  expr=x[e][-1]
  if 'recordUncertainCoordinateTapBounds' in expr:g,k,fs,origin,reason=rules['35389']
  name={ 'E':'RESOLVED_EXACT','B':'RESOLVED_BOUNDED','U':'PROVEN_UNREACHABLE','L':'PROVEN_LOCAL_NO_EFFECT','?':'UNRESOLVED_RELEVANT'}[k]
  sel=[fam[i] for i in fs.split()]
  dest=' / '.join(i[3] for i in sel)
  rights=' / '.join(dict.fromkeys(i[4] for i in sel))
  risk=' / '.join(dict.fromkeys(i[6] for i in sel))
  if k=='U':dest='cabang mati. Jalur terkait '+dest;rights='tidak dieksekusi. Terkait '+rights
  if k=='L':rights='tidak ada hak keluar';risk='caller tetap wajib validasi'
  cand=sorted(set(m[i][1].split('/')[-1] for i in ids.split(',') if i!='-'))
  out.append([e,a,m[a][1],method+m[a][3],x[e][1]+':'+line,ord_,kind,ct,ids,','.join(cand) or '-',g,name,origin,expr,fs,dest,rights,reason,'bindings:'+e+' / expressions:'+e+' / source-sites group '+g+' / receivers '+fs,risk])
 return table('event caller class symbol location ordinal gap_CP41 count_CP41 candidates_CP41 candidate_classes_CP41 group decision origin_and_reviewed_receivers data_path routes destination rights reason evidence residual',out)
def reconcile(write=False,repo=False):
 tasks={'closure/exclusions.tsv':exclusions}
 if repo:tasks.update({'closure/source-sites.tsv':witness,'closure/expressions.tsv':sources})
 tasks[P+'CALLBACK-RESOLUTION.tsv']=resolve
 for n,fn in tasks.items():
  out=fn().encode()
  if write:(D/n).write_bytes(out)
  assert (D/n).read_bytes()==out,n
 print('Callback',dict(Counter(r[11] for r in rows(P+'CALLBACK-RESOLUTION.tsv'))))
if __name__=='__main__':reconcile('--write' in sys.argv,'--repo' in sys.argv)
