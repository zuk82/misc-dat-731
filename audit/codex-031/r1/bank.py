"""Fixed public probes only. Never accepts a holdout file."""
import itertools, json, random, sys, pathlib
seed=310116
home=pathlib.Path(__file__).parent
cases=[]
def add(id,txt,mode="ok",answer="",expect="",web="",reason="",**kw):
    cases.append(dict(id=id,input=txt,answer=answer,mode=mode,change="",expect=expect,web=web,
                      reason=reason,group='open',lane='main',**kw))
for l,link in zip('ab',['serta','lalu']):
    add('P1'+l,f'Cari di web motif awan pesisir {link} hitung 37 tambah 8','empty',
        expect='45',web='motif awan pesisir',reason='empty')
for l,sep in zip('ab',[' ','-']):
    add('P2'+l,'Hitung 43 kurang 6 dan cari di web migrasi kupu'+sep+'kupu',expect='37',
        web='migrasi kupu kupu' if l=='a' else '',reason='v1' if l=='b' else '')
for l,event in zip('ab',['stable','pause']):
    add('P4'+l,'Hitung 84 kurang 31',event,expect='53' if l=='a' else '')
for event in ['stop','cancel','rotate','mode','regrant','history','damaged','marker','late','voice','slow']:
    add('gap-'+event,'Hitung 84 kurang 31',event,expect='53' if event in ('voice','slow') else '')
for t,txt,mode in [
    ('sapaan','Halo, hitungin 19 kali 3 dong dan cariin di web taman rempah','ok'),
    ('batas','Cari lewat internet seni dan budaya hari ini, lalu hitung 93 kurang 12','ok'),
    ('literal','Catat “🌱  cari di web, lalu 3” dan hitung 2,5 kali 4','ok'),
    ('metode','Hitung 6 kali 7 dan cari di web sawah tapi wajib lewat aplikasi lain','off'),
    ('asing','Hitung 15 tambah 8 dan lipat handuk','off'),
    ('ralat','Hitung 9 kali 2 dan cari di web awan, ralat jangan lakukan semua','off'),
    ('tanpa','Catat “LokalTiga” dan cari di web rawa','ok'),
    ('syarat','Cari di web ombak lalu kalau berhasil hitung 21 kali 2','empty'),
    ('harga','Cari di web teh dan hitung harganya kali dua','ok'),
    ('unknown','Cari di web seruling lalu hitung 8 tambah 6','uncertain'),
    ('preview','Pratinjau hitung 64 tambah 6 dan cari di web batu','ok'),
    ('awal','Cari di web seruling lalu hitung 8 tambah 6','off'),
    ('gagal','Cari di web seruling lalu hitung 8 tambah 6','down'),
    ('lalu','Cari di web seruling lalu hitung 8 tambah 6','ok')]:
    add('dev-'+t,txt,mode)
public=list(cases)
classes=[
 ('local','Hitung 84 kurang 31','ok',''),
 ('mix','Hitung 84 kurang 31 dan catat “Kelopak”','ok',''),
 ('hold','Pratinjau hitung 64 tambah 6 dan cari di web batu','ok',''),
 ('reply','Hitung 33 kurang 6 serta 5 ditambah 11 lalu catat hasilnya','ok','yang pertama'),
 ('project','Hitung 43 kurang 6 dan cari di web migrasi kupu kupu','ok',''),
 ('failed','Hitung 43 kurang 6 dan cari di web migrasi kupu kupu','down','')]
def build():
    rng=random.Random(seed)
    for cache,n in [('warmup',3),('hot',30),('cold',30)]:
        for rep in range(n):
            rows=list(itertools.product(classes,['worker','main']))
            rng.shuffle(rows)
            for (c,txt,mode,reply),lane in rows:
                yield dict(group=cache,id=f'{cache}-{lane}-{c}-{rep:02}',lane=lane,input=txt,
                           mode=mode,answer=reply,change='')
cost=list(build())
if __name__=='__main__':
    if sys.argv[1]=='roster':
        pairs=[(k,str(i+1),str(1+i//2) if k=='F' else '-') for k,n in zip('FPKG',[12,8,6,6]) for i in range(n)]
        random.Random(seed).shuffle(pairs)
        print('order\tid\tfamily\tarm')
        for i,(k,p,f) in enumerate(pairs):
            for j in range(2):
                arm='ab'[(i+j)%2]
                print(f'{2*i+j+1}\t{k}{int(p):02}{arm}\t{f}\t{arm}')
    else:
        for r in dict(open=public,cost=cost)[sys.argv[1]]: print(json.dumps(r,ensure_ascii=False))
