"""Bound the engineering assessment to the named sources and measured controls."""
from pathlib import Path
import json
new=json.loads(Path('run-53257566152.json').read_text())
assert new['headSha']=='96ef1bf413cfea779e490b069dab9a8a64804d50'
assert new['conclusion']=='success'
candidate=new['headSha']
proof='1a5459249483b82e04b47351abe2a91aea4c96aa'
base='a347e25f32d6a17b643895ec507290a81b6e79d3'
ok='IMPLEMENTED_VERIFIED'
partial='PARTIAL'
rows=[]
def add(key,status,sha,evidence,scope):
    rows.append([key,status,sha,evidence,scope])
controls=[
('CP59 clean, verify.py, mutations.py','Ancestry dan manifest bersih',ok),
('verify_closure.py dan diff a347e25','Snapshot CP59 tetap terpisah',ok),
('frozen.tsv','Empat tunggal dan tiga Chat sekaligus',ok),
('reproduce.py dan r3.py','Urutan callback wajib sebelum konsumsi',ok),
('CLOSURE-MUTATIONS.tsv','30 perubahan tunggal, kombinasi dan pemisahan penerima, dua kontrol positif',ok),
('../mutations.py pada CP59','32 penolakan oleh pemeriksa gabungan. Lingkup di luar R3 tetap ditangani verify.py',ok),
('CLOSURE-R3-DELTA.tsv','Delapan kasus, digest dan kontrol relevan. Bukan pembuktian universal semua sumber',ok),
('ci96.txt','R3 final wajib 8/8',ok),
('transport.jsonl, network.txt','Dua provider sintetis. Tidak seluruh rekonstruksi lintas panggilan',partial),
('budget.tsv, transport.jsonl','Proyeksi membawa turn, tidak ada bukti lengkap atas semua wrapper dan retry',partial),
('target.txt, recheck.txt, CLOSURE-AUTHORITY.tsv','Uji row dan IPC. Join statis tidak menjamin seluruh sink',partial),
('bank.jsonl dan ../open.tsv','Kasus teramati. Replay semua UNKNOWN belum diuji ulang',partial),
('order.tsv','P1b, P2b, reverse, fresh, forward dan offline',ok),
('CLOSURE-INTELLIGENCE.tsv','Seluruh 34 dinilai. Dua berstatus parsial',ok),
('network.txt, recheck.txt, bank.jsonl','Positif lokal dan daring terjaga pada kontrol. Belum semua sink',partial),
('take.tsv, race.tsv, recreate.txt','Batas satu instance lulus. Otoritas objek baru bergantung pada CAS luar',partial),
('samples.jsonl, CLOSURE-PERFORMANCE.tsv','Robolectric dan JVM sintetis, bukan baterai atau perangkat fisik',ok),
('samples.jsonl, order.tsv','SQL dan berkas hanya pada jalur yang dipantau',ok),
('rollback.tsv dan CLOSURE-ROLLBACK.md','13 reverse/forward. Uji perilaku per kelompok belum lengkap',partial),
('regression.py, CLOSURE-REGRESSION.tsv','Digest 3172 dan 3193 termasuk 21 R2-1. Tidak ada metode JUnit tambahan',ok),
('ci96.txt, assets-53257566152.tsv','CI dan tanda tangan runner. Arsip terambil lewat konektor, pemeriksaan tanda tangan kedua terbatas',partial),
('STATUS.tsv','Semua item dilaporkan dengan batas. Bukti warisan bukan pengujian ulang tiap sink',ok),
('git diff a347e25..988e45b','Lima file produksi. Tanpa perubahan manifest, schema, workflow, main atau aktivasi',ok),
('CHECKPOINTS.tsv, GITHUB_HANDOFF.md','Periksa indeks pascapublikasi untuk bukti akses',partial),
('CLOSURE-DELIVERY.md','Pembekuan mendahului unggah. Lihat indeks sesudah unduh ulang',partial)]
for i,(e,s,v) in enumerate(controls,1):
    add('RC%02d'%i,v,base if i in (1,2,3,6) else candidate,e,s)
specific={
'I07':'target.txt, recheck.txt, delta.py',
'I14':'network.txt dan transport.jsonl',
'I15':'budget.tsv dan transport.jsonl',
'I18':'recheck.txt, validasi ModeGate tidak cukup untuk semua tujuan',
'I19':'bank.jsonl, UNKNOWN lintas restart belum lengkap',
'I20':'order.tsv dan CLOSURE-INTELLIGENCE.tsv',
'I25':'race.tsv, take.tsv dan recreate.txt',
'I29':'compare.py, R3-DELTA, CI96',
'I30':'samples.jsonl',
'I31':'regression.py dan ci96.txt, cakupan luar JUnit terbatas',
'I32':'ci96.txt dan run-53257566152.json',
'I33':'git diff a347e25..988e45b -- app/src/main .github',
'I34':'rollback.tsv dan laporan rollback',
'I35':'GITHUB_HANDOFF.md, verifikasi akses dicatat setelah pembekuan',
'AC04':'transport.jsonl dan bank.jsonl, hanya input berlabel',
'AC05':'network.txt, transport.jsonl',
'AC06':'budget.tsv, tiga proyeksi produksi',
'AC07':'recheck.txt dan target.txt, sisa callback',
'AC08':'order.tsv dan bank.jsonl, dua parsial',
'AC09':'take.tsv dan race.tsv, batas objek baru'}
for line in Path('../STATUS.tsv').read_text().splitlines()[1:]:
    k,status,e=line.split('\t',2)
    value=ok if status=='PASS' or k=='I32' else partial
    if k=='I35':value=partial
    add(k,value,candidate if k in specific else base,specific.get(k,'CP59: '+e),'Cakupan terukur, lihat catatan residual' if k in specific else 'Warisan CP59 pada skenario tercatat. Tidak diekstrapolasi')
add('DL-R21-01',ok,candidate,'reproduce.py','Empat reproduksi ditolak, identitas penerima sinkron diuji')
add('DL-R21-02',partial,candidate,'compare.py','Delta pada fixture didukung. Jejak settlement dan sumber tambahan terbatas')
assert len(rows)==73 and len(set(r[0] for r in rows))==73
data='id\tstatus\tsha\tevidence\tlimit\n'+''.join('\t'.join(r)+'\n' for r in rows)
Path('ASU-WO031-R2-1-CLOSURE-ACCEPTANCE.tsv').write_text(data)
Path('STATUS.tsv').write_text(data)
