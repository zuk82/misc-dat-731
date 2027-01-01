"""Additional public boundary tests, evaluated by the unchanged preview oracle."""
import json,sys,preview
preview.cases.clear()
for lane in ['activity','fragment']:
    for tag,body,kind in [
        ('operand', 'Cari di web teh dan hitung harganya kali dua', 'protect'),
        ('tail', preview.query+' sekalian coba pratinjau saja', 'preview')]:
        preview.add('click-'+lane+'-'+tag,body,kind,lane=lane)
preview.add('quotedJoin','Catat “Pratinjau '+preview.query+' lalu hitung subtotal” dan '+preview.calc,'literal')
preview.add('newline',preview.query+'\nMohon, hitungkan total saya','protect')
preview.add('reverseAnd',preview.query+' dan '+preview.calc,'execute')
preview.add('plan','Buat rencana untuk catat kopi lalu pasang timer empat menit')
if sys.argv[1]=='cases':
    for x in preview.cases:print(json.dumps(x))
else:
    preview.verify(sys.argv[2])
