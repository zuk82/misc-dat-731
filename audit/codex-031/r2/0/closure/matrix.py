"""Target obligations, not release assertions. Paths keep their CP41 primary key."""
from resolve import *
from itertools import chain
families={r[0]:r for r in rows('b14/receivers.tsv')}
extra={
 'DRAFT':'INTENT','SHARE':'INTENT','HISTORY':'DB','RECOVERY':'DB','CONTROL':'PREF','AUTH':'PREF','CHAT':'UI','ROUTER':'MODEL','GEMINI':'MODEL','GROQ':'MODEL','DDG':'SEARCH','BING':'SEARCH','LOCAL_AI':'MODEL','ARCHIVE':'DB','PLAN':'DB'}
specific={
 'S26':'IPC','S24':'AUTH','S25':'AUTH','S11':'CONTROL','S12':'PLAN','S13':'PLAN','S14':'PLAN','S16':'RECOVERY','S17':'RECOVERY','S18':'PLAN','S19':'RECOVERY','S27':'PREF','S43':'GEMINI','S44':'GROQ','S48':'RECOVERY','S50':'SEARCH','S51':'SEARCH','S53':'HISTORY','S54':'HISTORY','S64':'FRAMEWORK','S65':'FRAMEWORK',
 'X00':'LOCAL_AI','X01':'INTENT','X02':'NOTICE','X03':'NOTICE','X04':'NOTICE','X05':'ARCHIVE','X06':'ARCHIVE','X07':'LOOP','X08':'FILE','X09':'LOG','X10':'INTENT','X11':'CONTROL','X12':'DRAFT','X13':'CLIP','X14':'SHARE','X15':'CRASH','X16':'PAGE','X17':'DDG','X18':'BING','X19':'GEMINI','X20':'GROQ','X21':'GEMINI','X22':'GROQ',
 'C0111':'CLIP','C0112':'SHARE','C0152':'DRAFT','C0231':'GEMINI','C0232':'GROQ','C0329':'LOCAL_AI','C0330':'LOCAL_AI','C0346':'PAGE','C0347':'SEARCH'}
targets=dict(zip('1 2 5 6 7 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 41 122 152 192'.split(),
 'HistoryActivity launchIntent SettingsActivity OS.battery OS.power AppPickerActivity OS.appDetails OS.accessibility OS.accessibility OS.notificationListener OS.battery.request OS.battery PermissionsActivity TermuxActivity SettingsPageActivity OS.accessibility OS.settings PackageRulesActivity OS.battery OS.power OS.battery OS.power PackageRulesActivity voiceSession OS.alarm/timer WhatsApp URI.handler'.split()))
chans={'log':'LOG','share':'INTENT','model':'ROUTER','store':'DB','UI':'CHAT','control':'CONTROL','local':'LOCAL','web':'SEARCH','draft':'DRAFT'}
boundaries={
'CLIP':'sebelum setPrimaryClip / clipboard perangkat ini','SHARE':'sebelum startActivity / chooser dan handler terpilih','DRAFT':'sebelum ACTION_VIEW / paket, nomor dan isi disetujui',
'LOG':'sebelum Log / hanya tag dan kode tanpa Throwable','CRASH':'sebelum write / kedua file, tanpa stack mentah',
'ASR':'sebelum mikrofon, launcher dan hasil / package recognizer, locale, lokal atau jaringan',
'TTS':'sebelum speak / engine, voice, local atau jaringan','ARCHIVE':'sebelum query dan bind / owner tiap tugas',
'HISTORY':'sebelum insert, commit, query dan bind / owner tiap pesan','RECOVERY':'sebelum CAS dan review / lease eksklusif, tanpa replay',
'IPC':'saat call / UID, worker, expected, scope PAUSED','DEFER':'saat membuat dan menebus token / package, action, nonce',
'NOTICE':'sebelum notify dan saat tap / channel, visibility dan penerima',
'MODEL':'sebelum open, setiap write dan fallback / provider, model, permintaan logis, proyeksi positif',
'LOCAL_AI':'sebelum stream / identitas spesialis, grant berbeda bila remote',
'SEARCH':'sebelum GET dan fallback / host dan hash kueri','PAGE':'sebelum DNS, request dan redirect / origin HTTPS',
'INTENT':'sebelum dispatch / komponen terikat, action URI extras','FILE':'sebelum open dan commit / namespace, path, revisi dan retensi',
'LOOP':'sebelum tulis dan receipt / peer dan nonce','PREF':'sebelum apply atau baca / key dan cakupan',
'DB':'sebelum baca, CAS dan commit / tabel, row dan versi','UI':'sebelum bind, klik dan take / view pemilik aktif',
'LOCAL':'sebelum turunan / irisan label, tanpa promosi hak','ACCESS':'sebelum efek / paket window node dan layar',
'DEVICE':'sebelum API / target perangkat dan izin OS','OBSERVE':'sebelum capture dan reuse / paket dan lease'}
faults={'X13':'F01','C0111':'F01','X14':'F02','C0112':'F02','X15':'F03','S42':'F04','S10':'A1','X05':'gap-filter','X06':'gap-filter','S36':'risiko B1','S37':'risiko B2'}
def t_is_navigation(k):return k[1:].isdigit() and str(int(k[1:])) in targets
def route(k,chan,source,to,right,guard,plus,minus,loc,proof,origin,risk):
 f=extra.get(chan,chan)
 _,data,owner,destination,rights,check,hazard,pos,neg,ev=families[f]
 if chan in ('GEMINI','GROQ','DDG','BING'):destination=chan
 if chan=='SHARE':destination='Android chooser → handler terpilih (penerimaan tidak diukur)'
 if chan=='DRAFT':destination='paket WhatsApp dan penerima yang direview'
 if chan=='ARCHIVE':destination='PlannerDao.getHistoryTasks → HistoryActivity'
 if chan=='LOCAL_AI':destination='spesialis sesuai permit dan kebijakan lokal'
 if chan=='ASR':destination='handler ACTION_RECOGNIZE_SPEECH' if k in ('C0030','C0102','C0118') else 'SpeechRecognizer'
 if f=='LOG':owner=source+' / owner data diagnostik, instalasi';data=origin
 if f in ('CLIP','TTS','UI','ASR','INTENT','MODEL','SEARCH','PAGE','NOTICE','DB'):owner+=' / '+source
 if chan=='IPC':owner='UID pemanggil + owner proses + tiket kontrol'
 if chan=='HISTORY':owner='ownerProfileId dan conversationSessionId row '+source
 if chan=='ARCHIVE':owner='pemilik task pada row, bukan sekadar viewer aktif'
 if chan in ('CONTROL','AUTH'):owner='pemilik tiket, proses dan scope '+source
 when=boundaries.get(chan,boundaries.get(f,'tepat sebelum penggunaan / '+destination))
 scoped=f not in ('FRAMEWORK','STATE','TILE','RESOURCE')
 context='scope asal wajib cocok' if scoped else 'UID sistem, bila konten cek scope asal'
 job='jobId + token + lease' if ('Termux' in (loc+to) or f in ('DEFER','LOOP','FILE')) else 'job produsen bila asinkron'
 task='chainId/taskId/step' if chan in ('PLAN','CONTROL','RECOVERY','AUTH','ARCHIVE') or k.startswith('T.') else 'task asal bila terkait'
 version='L + revisi isi, K per kanal' if f in ('DB','UI','TTS','NOTICE','CLIP','MODEL','INTENT') else 'revisi sumber atau tiket'
 if f in ('INTENT','ASR','TTS','ACCESS'):context='profil pemilik payload dan grant tujuan'
 if f in ('PREF','DB','FILE'):context='namespace data atau UID instalasi untuk preferensi global'
 if f=='LOG':job=task=version='cek internal, jangan tulis ID'
 before=right or rights
 if chan=='ARCHIVE':before='REUSE + DISPLAY'
 if chan=='CLIP':before='EXPORT'
 if chan=='SHARE':before='EXPORT + ACT'
 if k=='S26':before='ACT'
 if k in ['S64','S65']:when='deklarasi, tidak ada efek langsung'
 if k.startswith('C') and t_is_navigation(k):before='ACT, EXPORT hanya untuk extra keluar'
 if chan=='ASR':before='ACT + EXPORT bila keluar + REUSE hasil'
 if chan=='TTS':before='DISPLAY + EXPORT bila keluar'
 if chan=='CRASH':before='STORE dengan dasar retensi'
 if k in ['S64','S65']:before='metadata konfigurasi, tanpa grant'
 if k in ['S01','S02','S10','S20']:before+=' + EXPORT bila suara keluar'
 if chan=='LOCAL_AI':before='REUSE, EXPORT hanya bila keluar'
 basis='O4 dasar retensi, History OFF tanpa izin baru' if f in ('PREF','DB','FILE','LOG','CRASH') else 'O5 mandat spesifik, irisan hak sumber'
 revoke='batalkan '+chan+', invalidasi capture, tanpa replay'
 if f in ('DB','PREF','FILE','CRASH','LOG'):revoke+=' dan purge bila dasar berakhir'
 if f in ('MODEL','PAGE','SEARCH'):revoke+=' atau fallback, hentikan stream'
 if f in ('TTS','ASR','NOTICE','UI'):revoke+=' dan hentikan atau sembunyikan'
 if chan in ('RECOVERY','PLAN'):revoke+=' dan parkir ambigu'
 positive=plus or pos
 negative=minus or neg
 if f=='LOG':positive='hanya kode terdaftar';negative='nol isi, ID, URL atau Throwable meski exception memuat marker'
 if f=='INTENT':positive='handler terikat dan payload disetujui';negative='nol dispatch saat target berubah atau tiket lama'
 if chan in ('CLIP','SHARE'):positive='row sama dan grant khusus, satu handoff';negative='switch setelah bind, nol handoff dan nol teks lama'
 if f=='MODEL':positive='prompt publik, satu per provider, maksimal dua';negative='nol span privat, stop setelah revoke atau chunk, tanpa retry ketiga'
 if f=='TTS':positive='voice lokal sesuai grant';negative='nol speak setelah switch atau perubahan engine'
 if f=='ASR':positive='mikrofon serta recognizer disetujui';negative='tolak engine berubah dan transcript sesi lama'
 if chan=='ARCHIVE':positive='hanya tugas profil aktif';negative='nol tugas profil lain saat query dan bind'
 if chan=='CRASH':positive='hanya kode sah';negative='nol marker exception pada kedua file'
 if k.startswith('C') and chan in ('CLIP','SHARE'):guard='bind row menangkap teks, tidak ada cek ulang profil'
 if k in ['S64','S65']:positive='konfigurasi cocok dengan baseline';negative='perubahan tanpa mandat ditolak'
 if chan=='IPC':positive='UID sah dan PAUSED di worker';negative='tolak Main, tiket usang atau ACTIVE'
 if chan=='RECOVERY':positive='RESERVED terbukti belum diserahkan';negative='AMBIGUOUS tanpa replay atau TTS'
 if chan=='NOTICE':positive='konten minimum untuk owner';negative='tidak ada isi privat di lockscreen atau tap usang'
 if f=='LOG' and k.startswith('E'):origin='diagnostik potensial '+source
 key=loc+' → '+to
 state='CACAT '+faults[k] if k in faults and not faults[k].startswith('risiko') else 'BELUM DIBUKTIKAN'
 return [k,source,loc,origin or data,chan,destination+' / '+to,owner,context,'sesi sumber atau scope instalasi eksplisit','generation dan epoch terbaru',job,task,version,before,basis,when,revoke,guard,check,positive+' @ '+key,negative+' @ '+key,risk or hazard,'TERPETAKAN',state,proof+' / '+ev]
def matrix():
 join={r[0]:r for r in graph('join')}
 out=[]
 for k,t,s,_,orig,right,to,guard,_,risk,pos,neg,path,sym,line,v,sha in rows(P+'AUTHORITY-MATRIX.tsv'):
  chan=specific.get(k,('TTS' if 'TTS' in to else 'ASR') if t=='audio' else chans.get(t))
  if t=='share' and k.startswith('C') and chan=='INTENT':to=targets[str(int(k[1:]))]
  if t=='log' and k.startswith('C'):orig=logdata[k]
  j=join[k];assert j[2]==path and j[3]==line
  out.append(route(k,chan,s,to,right,guard,pos,neg,path+':'+line+' '+sym,'CP41 '+k+' / join '+j[-1]+' '+sha,orig,risk))
 for k,idx,definition,line,path,guard,to,effect,alt,right,pos,neg in rows('b14/tools.tsv'):
  ch='ACCESS' if idx in ['10','11','12','13','14','15'] else {'webSearch':'SEARCH','webOpen':'PAGE','observeScreen':'OBSERVE','observeNotifications':'OBSERVE'}.get(k,'INTENT')
  r=route('T.'+k,ch,k,to,right,guard,pos,neg,path,'tools.tsv '+k+' / controls, branches',effect,alt)
  r[19:21]=[k+' ON, '+pos,k+' OFF, '+neg+' atau revoke sebelum efek']
  if 'Termux' in to:r[6]='profil workspace, approval dan pemilik job '+k
  out.append(r)
 entries={r[0]:set(r[3].split(',')) for r in graph('entry')}
 for c,channels in zip(rows('b14/components.tsv'),['CRASH PREF DB','IPC','UI INTENT OBSERVE','UI TTS ASR DB','ARCHIVE','PREF INTENT','PREF DB RECOVERY','INTENT DB','INTENT','STATE UI','PREF UI','TILE','DEFER NOTICE','DEFER PREF','DEFER INTENT DB','OVERLAY','NOTICE DEVICE','OBSERVE','ACCESS OVERLAY TTS']):
  k,path,line,typ,name,external,perm,action=c
  for ch in sorted(set(channels.split())|entries[k]):
   out.append(route(k+'.'+ch,ch,name,action if action!='-' else name,'',('kandidat transitif, ' if ch not in channels.split() else 'rute review, ')+'exported='+external+' permission='+perm,'','',path+':'+line,'components '+k+' + entry',typ+' '+name,''))
 for ch,r in families.items():
  out.append(route('F.'+ch,ch,r[2],r[3],r[4],r[5],'','','calls.family='+ch,'receivers.tsv / calls.tsv.gz',r[1],r[6]))
 assert len(set(r[0] for r in out))==len(out) and all(all(r) for r in out)
 counts=Counter()
 for r in graph('calls'):counts[r[6]]+=int(r[7])
 for r in out:
  k=r[0];f=extra.get(r[4],r[4])
  if k in join:
   count='event langsung '+str(len([i for i in join[k][5].split(',') if i!='-']))+' menurut join'
  elif k.startswith('T.'):count='1 definisi, 1 cabang, lihat tools'
  else:count=str(counts[f])+' event keluarga global, nonaditif'
  lim={'MODEL':'≤1/provider dan ≤2/logical request, nol sesudah chunk atau revoke','SEARCH':'≤1/mesin dan ≤2 HTTP per kueri, grant tiap mesin','TTS':'≤1 enqueue per K sah, nol replay','UI':'≤2 offer otomatis per K, ≤1 take sukses','DEFER':'≤1 eksekusi per nonce','CRASH':'nol marker di dua lokasi','LOG':'nol payload mentah','CLIP':'1 salinan per klik sah','INTENT':'≤1 dispatch per mandat sekali pakai','IPC':'≤1 transisi per expected CAS'}.get(f,'hitung per operasi sah dan cek nol akses tanpa hak')
  r.extend([count,lim])
 return table('ID source location provenance channel destination owner profile session generation job task version rights basis last_check_target after_revoke observed_V4 family_guard_or_gap positive_target negative_target residual inventory conformance evidence static_count count_oracle',out)
def logs():
 out=[]
 for k,t,s,*r in rows(P+'AUTHORITY-MATRIX.tsv'):
  if t!='log' or not k.startswith('C'):continue
  line=(R/r[9]).read_text().splitlines()[int(r[11])-1]
  tags=['diagnostik '+s]
  if '$' in line or '+' in line:tags.append('interpolasi')
  if re.search(r',\s*(?:e|ex|err|error|t|throwable|it)\b',line):tags.append('kemungkinan Throwable')
  if line.count('(')>line.count(')'):tags.append('periksa argumen lanjutan')
  out.append([k,', '.join(tags)])
 return table('id line_screen_only',out)
def verify(write=False,repo=False):
 global logdata
 p=D/'closure/logdata.tsv'
 if write and repo:p.write_text(logs())
 if repo:assert p.read_text()==logs()
 logdata=dict(rows('closure/logdata.tsv'))
 f=D/(P+'AUTHORITY-MATRIX-FINAL.tsv')
 result=matrix()
 if write:f.write_text(result)
 assert f.read_text()==result
 print('Authority',len(result.splitlines())-1,'rows')
if __name__=='__main__':verify('--write' in sys.argv,'--repo' in sys.argv)
