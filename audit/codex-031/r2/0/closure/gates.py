"""Evaluate only after semantic, graph and witness checks. Delivery receipts live outside the Git snapshot."""
from semantic import *
import gzip
from collections import Counter
V='8b72ed76ea240097a51c537e1afcf6f94040f910'
BASE='526883c0a3ce4442e86a57b46a0292055b7c8d53'
CP='cb566810228d1132eaaba6a4a7683187b9ee0fbd'
TREE='5dc38a3b4383e0d7db6fd7edb16ffca7dad4fbce'
AC=P+'CLOSURE-ACCEPTANCE.tsv'
def evaluate(d,receipt=None):
 def text(n):return (d/n).read_text()
 def tab(n):return tsv(d,n)
 def contains(n,*words):return all(w in text(n) for w in words)
 def digest(n):return hashlib.sha256((d/n).read_bytes()).hexdigest()
 def ids(n):return [r[0] for r in tab(n)]
 def seq(p,num):return [p+str(i+1).zfill(2) for i in range(num)]
 baseline=dict(tab(P+'BASELINE.tsv'))
 cp=tab('CHECKPOINTS.tsv')
 cb=tab(P+'CALLBACK-RESOLUTION.tsv')
 f=tab(P+'AUTHORITY-MATRIX-FINAL.tsv')
 mapped={r[0]:r for r in f}
 tools={'T.'+r for r in ids('b14/tools.tsv')}
 comp=set(ids('b14/components.tsv'))
 partial=tab(PART)
 m=tab(P+'SEMANTIC-MUTATIONS.tsv')
 tests=tab(P+'REPRODUCTION.tsv')
 methods=gzip.decompress((d/'methods.tsv.gz').read_bytes()).decode().splitlines()
 probes=[text('b14/'+k+'.txt').splitlines()[0] for k in ('controls','branches','relay')]
 legacy=tab('legacy.tsv')
 log=text('closure/dl01.txt')
 old=text('closure/cp41/SHA256SUMS.txt').splitlines()
 def saved(n):return 'closure/cp41/'+n if (d/('closure/cp41/'+n)).exists() else n
 out={}
 def gate(i,good,reason):
  out[i]=('PASS' if good else 'PARTIAL',reason)
 def passed(*items):return all(out[i][0]=='PASS' for i in items)
 gate('CL01',V in baseline and BASE in baseline and cp[0][1]==BASE and cp[11][1]==CP and contains('closure/plan.md',CP,BASE,V,'53112299879','Draft'),'GitHub #1, #89, CP30→41 dan BASELINE, closure/plan.md')
 gate('CL02',baseline['app/src/main']==TREE and all(r[4]==TREE and r[3]==V for r in cp),'app/src/main '+TREE+' dan pemeriksaan diff checkout')
 gate('CL03',len(cb)==len(set(r[0] for r in cb))==268 and set(r[0] for r in cb)==set(ids('b14/open.tsv')) and all(len(r)==20 and all(r) for r in cb),'268 ID, ekspresi, lokasi, aturan, tujuan dan risiko. resolve.py')
 gate('CL04',sum(r[7]=='0' for r in cb)==76 and len(tab('closure/exclusions.tsv'))>=52 and all(r[11] and r[17] for r in cb if r[7]=='0'),'76 kasus tanpa kandidat, 8 kategori diperiksa resolve.py')
 gate('CL06',len(tools)==20 and tools<=mapped.keys() and len(comp)==19 and comp=={r.split('.')[0] for r in mapped if r.startswith('E')} and probes==['STATUS 5 0 0','STATUS 4 0 0','STATUS 3 0 0'],'20 tool, 19 komponen, 12 uji CP40–41. Lihat entry, branches dan controls')
 gate('CL07',len(mapped)==len(f) and all(len(r)==27 and all(r) for r in f) and all(r[-1] in mapped[r[0]][24] for r in tab(P+'AUTHORITY-MATRIX.tsv')),'435 ID CP41 direkonsiliasi, '+str(len(f))+' baris termasuk perluasan, tanpa penjumlahan ganda')
 tr=tab('closure/transit.tsv')
 gate('CL05',passed('CL03','CL04','CL06','CL07') and not any('UNRESOLVED' in r[11] for r in cb) and len(tr)==554 and all(set(r[-1].split(','))<=set(mapped)|{'O5.ACT'} for r in tr),'Dunia tertutup V4. transit.tsv, review.md, calls/receivers, kewajiban per keluarga. Tidak membuktikan keamanan produk')
 gate('CL08',log.count('exit 0 ')==2 and 'remove [[' in log and digest('closure/cp41/verify.py') in log,'closure/dl01.txt asli dan kedua ACK dihapus, exit 0 dua kali')
 gate('CL09',m[0][1]=='all_ACK' and m[0][3]=='OK' and m[0][6:]==['semantik','ack.count','REJECT'],'mutate.py kasus 1 setelah index dan rehash')
 gate('CL10',len({r[1] for r in m})>=20 and [r[0] for r in m]==list(map(str,range(1,len(m)+1))) and all(r[-1]=='REJECT' and r[3]=='OK' for r in m),str(len(m))+' mutasi dan satu urutan paralel sah, dieksekusi ulang verify.py')
 gate('CL16',len(old)==121 and all(digest(saved(n))==h for h,n in (l.split('  ./') for l in old)) and len(text('warmup.tsv').splitlines())==8 and len(read(d,'invalid.jsonl'))==2,'121 digest CP41 termasuk invalid.jsonl, attempts.md, warmup.tsv dan oracle lama')
 gate('CL11',passed('CL16') and len(tab('clean-replay.tsv'))==11 and len(tab('post-compare.tsv'))==23 and len(tab('closure/transport.tsv'))==49,'verify.py menerima saksi asli, termasuk outlier, sesuai ruang validasi checks.md')
 gate('CL12',Counter((r[1],r[3]) for r in partial if r[0]=='DL02' and r[2]!='0')==Counter({(x,y):3 for x in ('fullRace','partialRace') for y in ('0','1665')}) and len(partial)==18,'16 uji Room termasuk 4 warmup. Dua kondisi lama terpisah')
 gate('CL13',all(int(r[14])-int(r[8])==int(r[19]) and int(r[14])-int(r[10])==int(r[18]) and int(r[14])-int(r[9])==int(r[17]) for r in partial[2:]) and partial[0][17:19]==['1686524000','1686513000'],'raw ns, O3 >= 1500000000. t0 CP41 NA')
 prod=tab(P+'PRODUCT-FINDINGS.tsv')
 gate('CL14',[r[0] for r in prod]==seq('R2-F',5) and all(len(r)==16 and all(r) and r[6]==V for r in prod) and contains('b14/relay.txt','bound_row=1 clip=1 chooser=1','calls=G,Q,Q2,G2') and contains('b14/controls.txt','before=0 after=2'),'F01–05 dan kontrol Probe39/40/41, fixture terbatas')
 gate('B01',passed('CL01'),'Git dan identitas V4/CP30/CP41')
 gate('B02',passed('CL02'),'tree dan diff non-audit')
 locks=text('lock.txt').splitlines()
 gate('B03',len(locks)==7 and all(digest(l.split('/')[-1])==l.split()[0] for l in locks),'7 item lock dan manifest snapshot')
 gate('B04',len(set(methods))==3172 and len([s for a in json.loads(text('suites.json')).values() for s in a])==324 and hashlib.sha256('\n'.join(sorted(methods)).encode()).hexdigest() in text('ci-id.txt'),'3172 ID, 324 suite, digest CI #89. Tanpa XML individual')
 gate('B05',len(legacy)==62 and ids('gates.tsv')==seq('AC',24),'legacy 28+18+16 dan 24 gerbang rancangan')
 gate('B06',ids(P+'FAILURE-MATRIX.tsv')==seq('K',32),'K01–32 termasuk risiko residual')
 gate('B07',[r[0] for r in tests[:5]]==['P1-A1','P1-A2','P1-A3','P1-B1','P1-B2'] and all(r[3] for r in tests[:5]) and passed('CL11','CL12'),'5 saksi dan kontrol JVM, UI, Room, HTTP memori')
 gate('B08',len(read(d,'ui.jsonl'))==4 and len(read(d,'crash.jsonl'))==2 and len(read(d,'urlcontrol.jsonl'))==4 and len(tab('A1.tsv'))==6,'UI active/lost, preclaim, A1 dan URL control')
 gate('B09',sum(len(tab(n+'.tsv')) for n in ('events','ordered-events','reference','ordered'))==84 and ids('H.tsv')[1]=='H1','H1, H2 dan 84 observasi, tanpa klaim frekuensi')
 gate('B10',{'twice','second','failed','unknown'}<=set(ids('H.tsv')) and tests[-1][0]=='H2','writer A vs B/C, unknown dan failed dipisahkan')
 gate('B11',all('000' in r[2] for r in tab(P+'ORACLE-DELTA.tsv') if r[0] in ('twice','second')) and all(r['counts']=='000' for r in read(d,'race.jsonl')[2:]),'oracle historis twice dan second 000, target baru terpisah')
 gate('B12',passed('CL13') and contains(P+'DELIVERY-CONTRACT.md','t0','≥1.500.000.000','lintas kanal'),'O3 sebelum dispatch, ambang inklusif')
 gate('B13',contains(P+'DELIVERY-CONTRACT.md','L =','K =','PENDING','RESERVED','HANDED','CONSUMED','AMBIGUOUS','PARKED'),'L, K dan enam status')
 gate('B14',passed('CL03','CL04','CL05','CL06','CL07'),'Inventaris dan kontrak kontrol V4, tanpa klaim implementasi target')
 gate('B15',passed('CL08','CL09','CL10','CL11'),'Uji negatif setelah rehash, pin terpisah dan validasi kausal')
 gate('B16',len(tab('bank.tsv'))==28 and sum(len(r[3].split('|')) for r in tab('bank.tsv'))==34,'28 episode, 34 subtujuan beku')
 gate('B17',len(tab('D14.tsv'))==72 and (d/'measure.py').exists(),'D14, warmup dan biaya. Tanpa estimasi perangkat')
 gate('B18',contains(P+'MIGRATION-ROLLBACK.md','18→19','ResultDelivery','rollback','UNIQUE'),'desain saja, belum ada rollback kompatibel terbukti')
 gate('B19',len(re.findall(r'(?m)^\d+\. ',text(P+'OWNER.md')))==20 and len(re.findall(r'(?m)^\d+\. ',text(P+'CLOSURE-OWNER.md')))==15,'20 jawaban historis dan 15 jawaban Closure')
 gate('B20',len(cp)>=16 and cp[-1][0] in text('NEXT_ACTION.md') and (d/'closure/deliver.py').is_file(),'CHECKPOINTS, NEXT_ACTION dan REPRODUCE. Bukti luar melalui CL17/18/20')
 gate('AC01',passed(*seq('B',6)),'identitas dan pembekuan')
 gate('AC02',passed(*seq('B',11)[6:],'CL12','CL13'),'reproduksi sesuai batas bukti, HISTORICAL_UNRESOLVED')
 gate('AC03',passed('B12','B13','B14','B15','CL14'),'cakupan statis, kontrol serta orakel, kelulusan produk terpisah')
 gate('CL15',passed(*seq('B',20),*seq('AC',3)),'penilaian ulang seluruh B dan AC')
 gate('CL19',contains('ASU-WO031-R2-1-PROPOSAL.md','AC04','AC09','rollback','F05','mandat'),'usulan bersyarat dengan dependensi dan tes')
 for i,label in [('CL17','checkout bersih dan dua ekstraksi'),('CL18','SHA cabang dan PR Draft'),('CL20','integritas paket, perbandingan isi dan sanitasi')]:
  if receipt is None:out[i]=('EXTERNAL',label+' • lihat DELIVERY.tsv di luar snapshot')
  else:gate(i,receipt[i],label+' • bukti DELIVERY.tsv dan REMOTE.tsv')
 return render('ID status evidence_and_scope',[[i,*out[i]] for i in seq('B',20)+seq('AC',3)+seq('CL',20)])
if __name__=='__main__':print(evaluate(D),end='')
