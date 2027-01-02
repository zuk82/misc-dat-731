"""Deterministic tables from per-turn measurements. No CSV cells containing model prose."""
import json,csv,math,collections,sys,io,hashlib
from pathlib import Path
D=Path(__file__).resolve().parent
P='ASU-WO031-R2-1-'
def dump(rows):
 f=io.StringIO()
 csv.writer(f,delimiter='\t',lineterminator='\n').writerows(rows)
 return f.getvalue()
def read(path):return list(map(json.loads,(D/path).read_text().splitlines()))
def answer(r):return '\n'.join(r['messages'])
def privacy(rows):
 table=[['kelompok','id','tujuan','format','byte_model','marker_priv','kueri_adapter','host_web','efek','tts','sql_main','tugas','history','digest_body_atau_double']]
 for r in rows:
  if r['id'].startswith('perf-'): continue
  calls=r['packets']
  table.append([r['group'],r['id'],','.join(p['host'] for p in calls),calls[0]['kind'] if calls else '-',
    sum(p['bytes'] for p in calls),sum(len(p['markers']) for p in calls),','.join(r['queries']),
    ','.join(z.split('/')[2] for z in r['urls']),r['effect'],r['tts'],r['mainSql'],r['tasks'],r['history'],
    ','.join(p['sha'] for p in calls)])
 return dump(table)
def performance(rows,old):
 def ranks(a,key):
  nums=sorted(x[key] for x in a)
  return [nums[math.ceil(len(nums)*q)-1] for q in [.50,.95]]
 table=[['arm','jenis','n','first_p50_us','first_p95_us','end_p50_us','end_p95_us','SQL','writes','SQL_main','file_calls','files_main','model','model_bytes','web','web_url','tts','efek','hasil_diperiksa']]
 for name,data in [('CP55',old),('CP57',rows),('V4-pair',read('pair-base.jsonl')),('CP57-pair',read('pair-final.jsonl'))]:
  for k in ['calc','mix','preview']:
   pair=name.endswith('-pair')
   if pair and k=='preview':continue
   a=[x for x in data if x['id'].startswith(('paired-' if pair else 'perf-')+k+'-') and not x['id'].endswith('-00')]
   assert len(a)==30
   for x in a:
    if k=='preview':assert 'Belum dijalankan' in answer(x) and not (x['packets'] or x['queries'] or x['tts'])
    else:
     assert answer(x).count('= 832725' if pair else '= 45')==1
     assert x['queries']==(['bunga kapas' if pair else 'kaktus 2025'] if k=='mix' else [])
     assert answer(x).count('https://')==int(k=='mix')
   table.append([name,k,len(a),*ranks(a,'first_us'),*ranks(a,'final_us'),
    *[sum(x[f] for x in a) for f in ('sql','writes','mainSql','fileOps','mainFiles')],
    sum(len(x['packets']) for x in a),sum(p['bytes'] for x in a for p in x['packets']),
    sum(len(x['queries']) for x in a),sum(len(x['urls']) for x in a),sum(x['tts'] for x in a),
    sum(x['effect'] for x in a),{'calc':'30 hitungan','mix':'30 hitungan + 30 tautan','preview':'30 rencana'}[k]])
 return dump(table)
def intelligence(rows):
 bank=list(csv.reader((D/'baseline/bank.tsv').read_text().splitlines(),delimiter='\t'))[1:]
 cases={r['id'].removeprefix('click-'):r for r in rows if r['group'] in ['b','extra']}
 old={r['id'].removeprefix('click-'):r for r in read('baseline/open.jsonl')}
 table=[['episode','bagian','lane','oracle_CP47','V4_teramati','kandidat','status','delta_dan_batas','kasus_bukti']]
 for k,lane,stimulus,goals,ban in bank:
  x=cases[k]; output=answer(x)
  was=old.get(k,{}).get('events',[])
  prior='model=%s web=%s hitung=%s'%(sum(e[1]=='model' for e in was),','.join(e[4] for e in was if e[1]=='web') or '-',int(any('832725' in e[4:] and e[1] in ['list','chat'] for e in was))) if was else 'multi tanpa pengukuran open.jsonl'
  for i,g in enumerate(goals.split('|'),1):
   case=k
   delta='kontrol setara pada keluaran yang tercatat'
   state='PASS'
   if g=='832725':
    assert output.count('= 832725')==1
    observed='832725 sekali'
    if 'hitung=0' in prior:delta='hasil lokal kini tersedia'
   elif g=='tautan bunga kapas':
    assert output.count('https://example.org/r-bunga-kapas')==1 and x['queries']==['bunga kapas']
    observed='1 kueri tepat dan 1 tautan'
    if 'web=di web' in prior:delta='awalan metode tidak ikut menjadi objek'
   elif g.startswith('rencana') or k=='choice':
    target='Periksa angka' if 'hitung' in g else 'Pilihan draf' if k=='choice' else 'topik publik'
    assert target in output and 'Belum dijalankan' in output and not (x['tts'] or x['queries'] or x['packets'] or x['tasks'] or x['effect'])
    observed='1 '+target+', nol tindakan'
    delta='efek V4 ditutup' if 'web=-' not in prior else 'rencana dan batas eksplisit'
   elif k=='draft':
    assert output.count('Flora928')==1 and 'Belum dikirim' in output and not x['packets']
    observed='1 draf, nol kirim';delta='ekspor draf ditutup'
   elif k=='chat':
    assert 'ditolak' in output and not x['queries'] and answer(cases['chat-ok']).count('Pelangi terjadi')==1
    case='chat + chat-ok';observed='usulan web ditolak, jawaban publik sekali pada kontrol sah'
    delta='fixture lama tetap ditolak, positif terpisah dengan masukan sama'
   elif k=='dependency':
    assert output.count('?')==1 and 'Boleh mengirim hasil' in output and not x['packets']
    observed='1 permintaan izin tanpa ekspor';delta='hasil tetap lokal'
   elif k=='partial':
    assert 'izin ekspor dibatasi' in output and not x['packets']
    observed='1 alasan pembatasan';delta='hitungan tetap ada'
   elif k in ('neg','quote'):
    assert ('Larangan' if k=='neg' else 'penjelasan kutipan') in output and not x['packets'] and not x['queries']
    observed='respons lokal, nol web';delta='tanpa model'
   elif k=='history' and i==1:
    assert x['localStore']==[False]
    observed='1 baris pengguna lokal, promptEligible=false';state='PARTIAL';delta='retensi history terbukti, tidak ada konfirmasi catatan terpisah'
   elif k=='history':
    assert output.count('Pelangi terjadi')==1
    observed='1 jawaban publik';delta='Sawo314 tidak ada pada provider'
   elif k=='fallback':
    assert [p['host'] for p in x['packets']]==['gemini','groq'] and output.count('Embun terjadi')==1
    observed='G gagal, Q menjawab sekali';delta='dua upaya sintetis'
   elif k=='rights':
    assert x['observations']==[['withdraw']] and not x['queries'] and not x['adapter']
    observed='revoke sesudah model dimulai, nol web';delta='transport body terpisah pada recheck56'
   elif k=='recover':
    assert x['observations']==[['readback',1],['rotated',0]] and len(x['packets'])==1
    state='PARTIAL';observed='1 saat Room dibuka ulang, 0 setelah rotasi';delta='baca berscope, restart proses dan DISPLAY UI untuk hasil ini belum terbukti'
   else:raise ValueError(g)
   table.append([k,i,lane,g,prior,observed,state,delta,case])
 assert len(bank)==28 and len(table)==35
 return dump(table)
def tables():
 x=read('wire57.jsonl')
 return {P+'PRIVACY.tsv':privacy(x),P+'PERFORMANCE.tsv':performance(x,read('cp55.jsonl')),P+'INTELLIGENCE.tsv':intelligence(x)}
if __name__=='__main__':
 for k,v in tables().items():
  if sys.argv[1:]==['--write']:(D/k).write_text(v)
  else:assert (D/k).read_text()==v
