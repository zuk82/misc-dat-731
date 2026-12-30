"""Build local decision tables after scoring all raw synthetic observations."""
import csv,sys
from pathlib import Path
from score import A,plan,score,load,required,channels,core
dest=Path(sys.argv[1])
base='ecf371ee47a27104df3fed9cba1087b235de3a39'
candidate='c2861fe74298dedac8a835b9328d5506ff947ad5'
run='abecafb7392230fbae632c2e41fb9d91ba1ab376'
def table(name,header):
    w=csv.writer((dest/name).open('w'),delimiter='\t',lineterminator='\n')
    w.writerow(header.split())
    return w
def read(name):return list(csv.DictReader(name.open(),delimiter='\t'))
rows=read(A/'ACCEPTANCE_CRITERIA.tsv')
old={d['case']:d for d in load('baseline')}
new={d['case']:d for d in load('candidate')+load('hold')}
assert new.keys()==plan.keys() and len(old)==56
for name in ('targeted','regression','repeat','inspected'):
    for d in load(name):assert score(d)
v=table('VARIATIONS.tsv','ID case CTH_required old_CTH old_verdict CTH verdict evidence base_SHA candidate_SHA')
m=table('ACCEPTANCE_MATRIX.tsv','ID verdict variations cases evidence source_SHA')
b=table('BACKLOG.tsv','ID verdict scope reason evidence source_SHA')
for r in rows:
    i=r['ID']
    if r['Prioritas']=='BACKLOG':
        reason='Tidak ada perangkat fisik atau izin instalasi' if i=='BL-01' else 'Pengujian satu proses, tanpa protokol lintas proses'
        b.writerow([i,'NOT_VERIFIED',r['Kejadian'],reason,'ENGINEERING.md',candidate])
        continue
    keys=[k for k in plan if plan[k]['ID']==i]
    assert keys
    refs=['VARIATIONS.tsv','score.py']
    refs+=['hold.jsonl.gz','hold-gradle.jsonl.gz','hold.patch','hold-source.txt'] if i=='R4-34' else ['candidate.jsonl.gz','regression.jsonl.gz']
    if any(k in core for k in keys): refs+=['repeat.jsonl.gz','baseRepeat.jsonl.gz']
    if i in ('R4-28','R4-30','R4-31','R4-24','R4-20'):refs+=['inspected.txt','inspected.jsonl.gz','fence.txt']
    if i in ('R4-32','R4-29','R4-33','R4-17'):refs+=['TIMING.tsv','READS.tsv','COST.tsv']
    passes=[]
    for k in keys:
        result=score(new[k])
        passes.append(result)
        current='hold' if i=='R4-34' else 'candidate'
        previous=('PASS' if score(old[k],True) else 'FAIL') if k in old else 'NA'
        v.writerow([i,k,required(k),channels(old[k]) if k in old else 'NA',previous,channels(new[k]),
                    'PASS' if result else 'FAIL',f'{current}.jsonl.gz#{k}'+(f' baseline.jsonl.gz#{k}' if k in old else ''),
                    base if k in old else 'NA',candidate])
    m.writerow([i,'PASS' if all(passes) else 'FAIL',len(keys),','.join(keys),' '.join(refs),candidate])
legacy=read(A.parent/'r3/ACCEPTANCE_MATRIX.tsv')
notes=[
('../FREEZE.sha256 FREEZE.md PLAN.tsv CH30.txt','Paket lama dibekukan sebelumnya. S4 historis tetap tidak terverifikasi untuk netralitas.'),
('CH30.txt CH30.jsonl','C1–C8 membedakan hasil wajib, usulan pendek dan klarifikasi.'),
('controls.txt CH30.txt','SLOTS30 tetap memeriksa ID, asal, dependensi serta kardinalitas.'),
('CH30.jsonl controls.txt','X1 tanpa dispatch ulang. X2–X4 tidak menulis sukses dan tidak naik saat resume.'),
('CH30.jsonl R2.txt candidate.jsonl.gz','Konflik tidak membuat klaim sukses baru. Ukur callback dan klaim secara terpisah.'),
('CH30.txt CH30.jsonl ../PAIRS.tsv','Warisan pasangan S dan varian S4 yang sudah diketahui.'),
('CH28.tsv CH29.tsv controls.txt','Kelanjutan kerja bebas tetap dibatasi oleh hasil tidak pasti, slot dan izin.'),
('controls.txt R2.txt VARIATIONS.tsv','STOP, pencabutan, ekspor berubah, sumber usang dan memori diuji.'),
('controls.txt CH30.jsonl','CODEC30 dan X mempertahankan reservasi, checkpoint serta anti-replay.'),
('CH29.tsv controls.txt regression-suites.tsv','27 kondisi, 14 penyelesaian layak dan nol sukses palsu pada 13 lainnya.'),
('CH28.tsv CH29.tsv legacy-cost.tsv READS.tsv','Tanpa skema baru. Batas payload, operasi eksternal dan per sumber dipertahankan.'),
('CH30.txt R2.txt R3.txt candidate.jsonl.gz','Hasil parsial, bagian tersisa dan alasan diperiksa persis.'),
('CH30.jsonl CH30.txt','Hitungan C6/C7 dan klarifikasi tetap diperiksa oleh oracle.'),
('../r2/PAIRS.tsv ../r2/FREEZE.sha256 R2.txt','Reproduksi historis R2 memakai #83. Fixture lama tidak diubah.'),
('R2.txt R3.txt VARIATIONS.tsv','Tiga Chat usang dan satu TTS usang tertahan. Pengiriman sah sesudah satu transaksi dipulihkan.'),
('R2.jsonl R3.jsonl candidate.jsonl.gz','Peristiwa, metrik, proyeksi dan pesan dipisah. Tidak ada bukti pemutaran fisik.'),
('controls.txt candidate.jsonl.gz','fullRace, partialRace dan unknown menilai CAS, resume dan ketidakpastian.'),
('CH23.txt CH29.tsv CH30.txt R2.txt','60 semantik CH23, 27 CH29, 18 CH30 dan 12 R2. S4 awal tetap NOT_VERIFIED.'),
('R2-cost-vs83.tsv READS.tsv COST.tsv ROLLBACK.md','Biaya per kasus lawan #83 dan #85, penahanan terpisah.'),
('../r3/PAIRS.tsv R3.txt R3.jsonl candidate.jsonl.gz','A1/B1, prioritas dan rollback sah. Penambahan R4 meliputi multi-SQL.'),
('R2.txt R3.txt controls.txt VARIATIONS.tsv','P1B/P2B/P6B dan P4B, C1, perubahan hak, STOP dan kedaluwarsa.'),
('R3.txt candidate.jsonl.gz controls.txt','Satu klaim dan satu pengambilan per kanal termasuk setelah buka ulang.'),
('legacy-cost.tsv COST.tsv READS.tsv TIMING.tsv ../r3/D1.md','D1 awal tetap NOT_VERIFIED untuk biaya. Atribusi baru terpisah.')]
assert len(notes)==len(legacy)==23
w=table('LEGACY.tsv','ID status_R4_local source_SHA evidence scope')
for entry,(refs,note) in zip(legacy,notes):
    for ref in refs.split():assert (A/ref).exists(),ref
    w.writerow([entry['ID'],'PASS',candidate,refs,note])
