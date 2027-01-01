"""Compare independently anchored CP37 IDs, CP38 input and reviewed inventories after local rehash."""
from pathlib import Path
import csv,gzip,hashlib
D=Path(__file__).resolve().parent.parent
if not __debug__:raise SystemExit(2)
def digest(b):return hashlib.sha256(b).hexdigest()
matrix='ASU-WO031-R2-0-AUTHORITY-MATRIX.tsv'
def rows(b):return list(csv.reader(b.decode().splitlines(),delimiter='\t'))[1:]
def verify(files):
 # Trusted checker comes from remote Git. Local hashes alone are never an anchor.
 for k,v in pins.items():assert digest(files[k])==v,k
 tool=rows(files['b14/tools.tsv'])
 assert len(tool)==len({r[0] for r in tool})==20 and all(len(r)==12 and all(r) for r in tool)
 controls=files['b14/controls.txt'].decode().splitlines()
 assert {l.split()[2] for l in controls if l.startswith('B14 tool ')}=={r[0] for r in tool}
 for a,b in [('controls',5),('branches',4),('relay',3)]:
  assert files['b14/'+a+'.txt'].decode().splitlines()[0]==f'STATUS {b} 0 0'
 r=rows(files['b14/receivers.tsv'])
 assert len(r)==len(set(x[0] for x in r)) and all(len(x)==10 and all(x) for x in r)
 universe={x[0] for x in r}
 assert universe=={x[0] for x in rows(files['b14/families.tsv'])}
 groups=rows(gzip.decompress(files['b14/calls.tsv.gz']))
 assert universe=={x[6] for x in groups}
 events=[int(item.split('.')[0]) for x in groups for item in x[-1].split(',')]
 assert sorted(events)==list(range(1,50128))
 assert len({tuple(r[:5]) for r in groups})==len(groups)==30168
 assert {r[0] for r in rows(files[matrix])}=={r[0] for r in rows(gzip.decompress(files['b14/join.tsv.gz']))}
def test():
 files={n:(D/n).read_bytes() for n in pins}
 verify(files)
 tests=[]
 for name,field in [(matrix,1),('b14/receivers.tsv',0),('b14/tools.tsv',0)]:
  for kind in sorted(set(r[field] for r in rows(files[name]))):
   ls=files[name].splitlines(True)
   ls.remove(next(x for x in ls[1:] if x.split(b'\t')[field].decode()==kind))
   tests.append((name,b''.join(ls)))
 for name in ('calls','bindings','callbacks','lambda','entry','local','incoming'):
  n='b14/'+name+'.tsv.gz'
  ls=gzip.decompress(files[n]).splitlines(True);del ls[1]
  tests.append((n,gzip.compress(b''.join(ls),mtime=0)))
 for n,b in tests:
  changed={**files,n:b}
  fresh={k:digest(data) for k,data in changed.items()}
  assert all(digest(data)==fresh[k] for k,data in changed.items())
  try:verify(changed)
  except AssertionError as err:assert err.args==(n,)
  else:raise AssertionError(n)
 print('Independent anchor, deletions rejected after local rehash:',len(tests))

pins={
 'ASU-WO031-R2-0-AUTHORITY-MATRIX.tsv': '30a564ea65d5322d036d8a0e83cb0a90110182474ba2774b8e8839581463d893',
 'b14/controls.txt': '358ebf7529a261cc6c866fe6fede9b5cabf11794616148640e5c4abb005a83b3',
 'b14/branches.txt': '01a04c9a065ca02e1ef26315f9c86c671b63a91a8ecdfcd4c8cc706868c50ed9',
 'b14/relay.txt': '9ce705c8af25ab05159b16af9d2573e081f30c899ab83d7fd446a4ba56d0ab6c',
 'b14/tools.tsv': 'dc9b4dfdbe19a30b6191ec7b6e9abb5e3e05437f269c233273b61812348cf1f4',
 'b14/receivers.tsv': 'cc209e1054b21f304bbfa18ac32a1de61bf882c60d0e2d782caf830cee21f490',
 'b14/families.tsv': 'dc4fe2fb446d63098aef505148798da4088dc32146e677f656adee2a60f3efe7',
 'b14/components.tsv': 'b0f88600186e7d65321d5e03c936332a7c475e9666cf9f40ec1082701bf650b2',
 'b14/source.tsv': 'ca6788e9848c7289fe7bca635a2cd44b2b0d298e6a8a66a0cff30fae8f737eff',
 'b14/bindings.tsv.gz': '89d31f58a8409c3d4bbfa006365d5197b591f60bc9eca6345df28f1c4cf33d8f',
 'b14/callbacks.tsv.gz': '8f77e497291a7d5e4fc4789d2751aebc7f0bf278970f7a7f996e4378b07e6344',
 'b14/calls.tsv.gz': 'a4f66e1e406d649fc1a400127512ab04ca37bba253fdf9da1bc002056e7e8ea6',
 'b14/dispatch.tsv.gz': '844106f0e77b365ab9f87c91010a09c9676433c39afc99f356cefee810e6de2d',
 'b14/edges.tsv.gz': '5d9e9c2991d3c6956effd75871cc00258bf8e02d99d0831ef08ac618f90dbfa9',
 'b14/entry.tsv.gz': '299a1689e6a24d75befb2e8e4ec0f064e4d36f1dfe7d93a2a5192b2076c51b98',
 'b14/incoming.tsv.gz': '978160058c999686aea889af71227a05807849bddebdeca9a322f4433e7b2c3e',
 'b14/join.tsv.gz': '8579452d94d03bbfdcfcf7ba94e01917d96fbaffd1e288be9241e7693d8b0999',
 'b14/lambda.tsv.gz': '7a0f3d9a7efc9c6b59115ae15d10671c530c3daee13ed9094a9c036186a17aba',
 'b14/local.tsv.gz': '4dcd2aad3bf396540828776a8449fdf4b563fee94a4294900193f7b0d7876fb9',
 'b14/methods.tsv.gz': '3e2810c3c3c20ffca29b59d72b29809e41d0ea14d3f5d4365623f414ef0fb576',
 'b14/origins.tsv.gz': '3e165d4e5ac6aae4e07d771ea91170cdcb27370322f94c2629ab382712fb6981',
 'b14/outside.tsv.gz': 'fecc629d29f65b183c79bb47e39d0b6f0eab352e3f21801b79f2c7d609e7a217',
}
if __name__=='__main__':test()
