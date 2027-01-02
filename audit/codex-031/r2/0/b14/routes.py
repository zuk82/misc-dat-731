"""Rebuild release crosswalk without SDK. No payloads. Run python3 -B routes.py [write]."""
import sys,csv,gzip,collections,re,hashlib
from pathlib import Path
from census import lines,tsv,zipped
D=Path(__file__).resolve().parent
if not __debug__:raise SystemExit(2)
def category(o,n,path,kind):
 c=o.split('/')[-1]
 def has(names):return n in names.split()
 if kind.endswith('-D'):return 'SAM' if c=='LambdaMetafactory' else 'LOCAL' if c=='StringConcatFactory' else '?'
 if kind.endswith('-W'):return 'LOCAL'
 if has('hashCode name ordinal'):return 'LOCAL'
 if n=='printStackTrace' and path.endswith('CrashLogger.kt'):return 'CRASH'
 if c=='Log' or n=='printStackTrace':return 'LOG'
 if o.startswith('android/speech/'):return 'ASR' if c=='SpeechRecognizer' else 'TTS'
 if c=='ClipboardManager':return 'CLIP'
 if c=='ContentResolver':return 'IPC' if n=='call' else 'DOCUMENT'
 if c=='PendingIntent' or c=='AlarmManager':return 'DEFER'
 if 'Notification' in c and 'StatusBar' not in c and 'ListenerService' not in c or has('startForeground stopForeground'):return 'NOTICE'
 if has('startActivity launch startService startForegroundService stopService stopSelf stopSelfResult'):return 'INTENT'
 if c in ('Intent','ClipData','ComponentName','IntentFilter'):return 'ENVELOPE'
 if 'SharedPreferences' in c or n=='getSharedPreferences':return 'PREF'
 if o.startswith(('androidx/sqlite','android/database','androidx/room')) or c in ('AppDatabase','AppDatabase_Impl','AttestationLedger') or n=='deleteDatabase':return 'DB'
 if has('performAction dispatchGesture performGlobalAction'):return 'ACCESS'
 if o.startswith(('android/view/accessibility','android/accessibilityservice','android/service/notification')) or has('getWindows getRootInActiveWindow'):return 'OBSERVE'
 if o.startswith(('android/hardware','android/media','android/os/Vibrator')):return 'DEVICE'
 if o.startswith(('android/content/pm','android/provider','android/net/Connectivity','android/net/NetworkCapabilities')) or has('getPackageManager getCallingUid checkSelfPermission isKeyguardLocked isInteractive isPowerSaveMode isIgnoringBatteryOptimizations isCharging getIntProperty'):return 'STATE'
 if o.startswith(('android/security','java/security/KeyStore','javax/crypto/KeyGenerator')):return 'KEY'
 if c in ('URI','URLDecoder','URLEncoder','Uri','UnknownHostException'):return 'LOCAL'
 if o.startswith(('java/net/','okhttp3/')) or (path.endswith(('Provider.kt','WebSearchClient.kt','WebPageReader.kt','TermuxJobManager.kt','BoundedLlmResponseReader.kt')) and o.startswith(('java/io/','kotlin/io/'))):
  if path.endswith('TermuxJobManager.kt'):return 'RESOURCE'
  if path.endswith('LocalReceipt.kt'):return 'LOOP'
  if path.endswith(('GeminiProvider.kt','GroqProvider.kt','AiBrain.kt','BoundedLlmResponseReader.kt')):return 'MODEL'
  if path.endswith('WebSearchClient.kt'):return 'SEARCH'
  if path.endswith('WebPageReader.kt'):return 'PAGE'
  return 'NET'
 if path.endswith('LocalReceipt.kt') and c in ('OutputStream','InputStream'):return 'LOOP'
 if o.startswith(('java/io/','java/nio/file','java/nio/channels','kotlin/io/','kotlin/jdk7/','java/util/zip/Zip','com/tom_roush/')) or c in ('AtomicFile','StatFs') or has('getExternalFilesDir getFilesDir getCacheDir getNoBackupFilesDir load store'):
  if path.endswith(('FileReader.kt','ProgressVision.kt','BoundedText.kt','WhatsAppDraftController.kt','CameraMediaStoreEvidence.kt')):return 'DOCUMENT'
  if path.endswith('CrashLogger.kt'):return 'CRASH'
  if c=='IOException':return 'LOCAL'
  return 'FILE'
 if n.startswith(('register','unregister','setOn','addOn','addCallback','addTextChanged','addUpdate','withEndAction','postDelayed')) or has('post invoke run runOnUiThread goAsync uncaughtException setDefaultUncaughtExceptionHandler getDefaultUncaughtExceptionHandler submit closeFinally execute performClick addAccessibilityAction'):return 'CALLBACK'
 if kind.startswith('inherited'):
  if has('put write'):return 'LOCAL'
  if has('close'):return 'CALLBACK'
  if has('getQsTile'):return 'TILE'
  return 'UI'
 if o.startswith(('kotlinx/','kotlin/Lazy','java/util/concurrent','java/lang/Thread','android/os/Handler','androidx/lifecycle')):return 'ASYNC'
 if n=='onBackPressed':return 'UI'
 if c=='Tile':return 'TILE'
 if c=='WindowManager':return 'OVERLAY'
 if o.startswith(('android/widget','android/app/Alert','android/app/Dialog','android/view','android/graphics','android/animation','android/text','androidx/appcompat','androidx/fragment','androidx/recyclerview','androidx/viewpager','androidx/core/view','com/google/android/material')):return 'UI'
 if o.startswith(('android/','androidx/')):return 'FRAMEWORK'
 if o.startswith(('java/','javax/','kotlin/','org/json/','[')):return 'LOCAL'
 return '?'
def build():
 raw=lines(gzip.decompress((D/'edges.tsv.gz').read_bytes()))
 out=lines(gzip.decompress((D/'outside.tsv.gz').read_bytes()))[1:]
 parents={r[1]:[x for x in [r[2],*r[3].split(',')] if x] for r in raw if r[0]=='K'}
 m={(r[1],r[3],r[4]):r[2] for r in raw if r[0]=='M'}
 ids={k:i for i,k in enumerate(sorted(m),1)}
 def supers(c):
  for p in parents.get(c,[]):
   yield p
   yield from supers(p)
 overrides=collections.defaultdict(set)
 for (c,n,s),i in ids.items():
  if n.startswith('<'):continue
  for p in set(supers(c)):overrides[p,n,s].add(i)
 groups=collections.defaultdict(list)
 graph=[]; dyn=[]; origin=collections.defaultdict(set); effects=collections.defaultdict(set)
 targets=collections.defaultdict(set); misses=[]; sam=None; idx=0
 for r in raw:
  if r[0] in ('M','K','P'):continue
  op,c,src,n,s,l,q,o,k,t=r
  a=ids[c,n,s]; key=o,k,t
  if op=='W' and o in parents:continue
  if op=='H':
   assert sam==(a,l,int(q)-1)
   dyn.append([a,l,q,o,k,t,ids[key]])
   sam=None
  if op in ('C','H') and key in ids:
   graph.append([a,l,q,op,ids[key]])
   targets[a].add(ids[key])
   if op=='C':targets[a].update(overrides[key])
   continue
  idx+=1
  e,kind,caller,path,fn,line,seq,owner,method,desc=out[idx-1]
  assert [e,kind,caller,fn,line,seq,owner,method,desc]==[str(idx),('inherited' if o in parents else 'external')+'-'+op,c,n,l,q,o,k,t]
  if op=='D' and o.endswith('LambdaMetafactory'):sam=(a,l,int(q))
  f=category(o,k,path,kind)
  if f=='?':misses.append([idx,a,o,k,t])
  groups[a,kind,o,k,t,path,f].append((idx,l,q))
  if f not in ('LOCAL','SAM','ASYNC','CALLBACK','ENVELOPE','FRAMEWORK'):effects[a].add(f)
  if op=='C' and overrides[key]:
   origin[key].add(a)
   if not o.startswith(('kotlin/jvm/functions','java/lang/Object')):targets[a].update(overrides[key])
 assert sam is None and idx==len(out)==50127 and len(dyn)==257
 cols=['caller','kind','owner','name','descriptor','path','family','N','events_event.line.ordinal']
 rows=[[*key,len(v),','.join('%s.%s.%s'%p for p in v)] for key,v in sorted(groups.items())]
 count=collections.Counter(); distinct=collections.Counter()
 for r in rows:count[r[6]]+=r[7]; distinct[r[6]]+=1
 rev=collections.defaultdict(set)
 for a,bs in targets.items():
  for b in bs:rev[b].add(a)
 # Finite fixed point. Propagate concrete destinations over local edges including SAM handles.
 todo=collections.deque(list(effects))
 while todo:
  b=todo.popleft()
  for a in rev[b]:
   if effects[b]-effects[a]:effects[a].update(effects[b]);todo.append(a)
 def join(s):return ','.join(map(str,sorted(s))) or '-'
 methods=[[i,*key,m[key],join(effects[i])] for key,i in ids.items()]
 dispatch=[[o,k,t,ids.get((o,k,t),'-'),join(origin[o,k,t]),join(v)] for (o,k,t),v in sorted(overrides.items()) if v]
 pending=[['caller','interface','name','descriptor','candidate_count','event.line.ordinal']]
 for a,kind,o,k,t,path,f,num,events in rows:
  if o.startswith('kotlin/jvm/functions/') or (o,k,t) in origin and len(overrides[o,k,t])>1:
   pending.append([a,o,k,t,len(overrides[o,k,t]),events])
 return {'dynamic.tsv':pending,'calls.tsv.gz':[cols,*rows],'methods.tsv.gz':[['id','class','name','descriptor','file','possible_local_closure'],*methods],
 'local.tsv.gz':[['caller','line','ordinal','kind','target'],*graph],
 'dispatch.tsv.gz':[['owner','name','descriptor','local_base','external_callers','possible_overrides'],*dispatch],
 'lambda.tsv.gz':[['caller','line','ordinal','owner','name','descriptor','method'],*dyn],
 'unclassified.tsv':[['event','caller','owner','name','descriptor'],*misses],
 'families.tsv':[['family','events','caller_symbol_groups']]+[[f,count[f],distinct[f]] for f in sorted(count)]}
def check(write=False):
 files=build()
 for name,rows in files.items():
  b=tsv(rows)
  if write:(D/name).write_bytes(zipped(b) if name.endswith('gz') else b)
  else:
   x=(D/name).read_bytes()
   assert (gzip.decompress(x) if name.endswith('gz') else x)==b,name
 print('routes',len(files['calls.tsv.gz'])-1,'groups',len(files['unclassified.tsv'])-1,'unknown API families')
if __name__=='__main__':check(sys.argv[1:]==['write'])
