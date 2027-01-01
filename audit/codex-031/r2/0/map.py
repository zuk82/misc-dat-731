from pathlib import Path
import hashlib,csv,re,sys
D=Path(__file__).resolve().parent
base=Path('app/src/main/kotlin/com/example/asu')
v='8b72ed76ea240097a51c537e1afcf6f94040f910'
src={r[0]:r for r in csv.reader((D/'sources.tsv').open(),delimiter='\t')}
def hashfile(p):return hashlib.sha256(p.read_bytes()).hexdigest()
for r in src.values():assert hashfile(Path(r[3]))==r[7] and r[2]==v
rules=[
('UI','DISPLAY','render atau riwayat','view siap dan sesi sama','pause, sesi lama'),
('model','REUSE+EXPORT','proyeksi konteks','percakapan publik berizin','angka lokal, sistem dinamis, revoke'),
('web','EXPORT+ACT','kueri atau URL','kueri publik disetujui','preview atau tujuan tanpa hak'),
('draft','DISPLAY+ACT+EXPORT','draf dan kontak','buka setelah konfirmasi','simulasi atau kontak berubah'),
('log','STORE','diagnostik','kode galat agregat','payload, credential, identitas'),
('store','STORE+REUSE','sumber dan metadata','retensi sah','History OFF atau purge'),
('control','ACT','tiket dan mandat','lease aktif dan versi cocok','regrant atas tiket usang'),
('local','REUSE','span maksud','hitung mandiri','efek dari kutipan'),
('audio','DISPLAY+ACT+EXPORT bila jaringan','teks atau suara','lokal diminta','engine jaringan tanpa izin'),
('share','DISPLAY+EXPORT+ACT','pesan terpilih','tujuan eksplisit','profil lama atau chooser bebas')]
print('ID\tjenis\tsumber\tpemilik_target\tprovenance\thak_target\ttujuan\tpemeriksaan_V4\twaktu_target\trisiko\tpositif\tnegatif\tpath\tsimbol\tbaris\tV4\tSHA256')
def emit(k,i,source,dest,check,time,risk,p,s,line):
 typ,right,prov,pos,neg=rules[i]
 print(k,typ,source,'profil/sesi/generasi aktif',prov,right,dest,check,time,risk,pos,neg,p,s,line,v,hashfile(Path(p)),sep='\t')
for k,r in src.items():
 n=int(k[1:])
 i=next(i for i,ns in enumerate([[1,2,3,4,6,10,20],[33,34,36,37,41,42,43,44,55,56,57],[38,50,51],[60,61],[],[5,12,13,14,16,17,27,40,52,53,54,64,65],[7,8,9,11,18,19,21,22,23,24,25,26,28,29,45,47,48,49,58,59,62,63],list(range(1,66))]) if n in ns)
 emit(k,i,Path(r[3]).stem,r[5],r[6],['take','avant envoi','dispatch','ouverture','écriture','commit','CAS/dispatch','parse'][i].replace('avant envoi','sebelum kirim').replace('ouverture','sebelum buka'),rules[i][-1],r[3],r[5],r[4])
extra=[
('llm/LocalAppCommandParser.kt',76,7,'parseTarget','shortcut buka aplikasi','target sederhana','klausa ganda'),
('executor/ToolRegistry.kt',75,6,'find','ActionExecutor','definisi alat','dukungan disalahartikan sebagai izin'),
('chat/DraftMandate.kt',46,3,'open','WhatsApp','review kandidat','kontak berubah'),
('chat/ChatFragment.kt',593,9,'copyMessage','clipboard','tanpa cek scope di sink','aplikasi lain membaca'),
('chat/ChatFragment.kt',598,9,'shareMessage','chooser ACTION_SEND','tanpa cek tujuan di sink','penerima tidak dibatasi'),
('CrashLogger.kt',41,4,'record','file internal/eksternal','format dan trim','isi exception'),
('web/WebPageReader.kt',63,2,'read','host HTTPS terpilih','requireLive dan URL','konten respons tidak tepercaya'),
('web/WebSearchClient.kt',37,2,'search','DuckDuckGo','admit','query lokal'),
('web/WebSearchClient.kt',47,2,'search','Bing','admit umum','fallback tanpa izin Bing'),
('llm/GeminiProvider.kt',46,1,'generateResponse','Gemini','GuardedTransport','operand dan sistem'),
('llm/GroqProvider.kt',46,1,'generateResponse','Groq','GuardedTransport','fallback 429'),
('llm/GeminiProvider.kt',87,1,'stream','Gemini SSE','GuardedTransport','fallback setelah chunk'),
('llm/GroqProvider.kt',85,1,'stream','Groq SSE','GuardedTransport','scope historis')]
for j,(p,l,i,s,d,c,r) in enumerate(extra):emit('X%02d'%j,i,p,d,c,'sebelum operasi',r,base/p,s,l)
patterns=[(4,r'\b(?:Log\.[idwev]|CrashLogger\.record|printStackTrace)\('),(8,r'\.speak\(|\.startListening\(|RecognizerIntent.ACTION_RECOGNIZE_SPEECH'),(9,r'\.startActivity\(|\bstartActivity\(|\.setPrimaryClip\('),(1,r'\.generateResponse\(|\.stream(?:Json)?Response\(|\.complete\('),(2,r'\.openConnection\(|\.newCall\(')]
j=0
for p in sorted(base.rglob('*.kt')):
 sym=p.stem
 for l,t in enumerate(p.read_text().splitlines(),1):
  m=re.search(r'\bfun\s+(\w+)',t)
  if m:sym=m[1]
  if t.strip().startswith('//'):continue
  for i,pat in patterns:
   m=re.search(pat,t)
   if not m:continue
   if i==2 and 'llm' in p.parts:i=1
   j+=1
   emit('C%04d'%j,i,p.stem,m[0],'kandidat statis, validasi akhir belum terbukti','sebelum panggilan',rules[i][-1],p,sym,l)
