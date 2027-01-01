"""Cross-index all FunctionN sites against the same authority policy, including CP41 prior bindings."""
from resolve import *
def transit():
 m={r[0]:r for r in graph('methods')}
 extra={r[0]:r for r in rows(P+'CALLBACK-RESOLUTION.tsv')}
 families={r[0] for r in rows('b14/receivers.tsv')}
 body=[]
 for e,mid,l,q,src,cands,gap in graph('bindings'):
  ids=[] if cands=='-' else cands.split(',')
  assert ids or e in extra
  provenance=set()
  for i in ids:
   provenance.update(m[i][-1].split(','))
  provenance.discard('-')
  # Merge static closure and explicit indirect routes. Absence of a static terminal never waives controls.
  policy=provenance.copy()
  if e in extra:policy.update(extra[e][14].split())
  policy.add('CALLBACK')
  assert policy<=families|{'ACT'},policy-families
  body.append([e,mid,l,q,cands,','.join(sorted(provenance)) or '-',extra[e][11] if e in extra else 'CP41_BINDING',','.join('F.'+f if f!='ACT' else 'O5.ACT' for f in sorted(policy))])
 assert len(body)==len({r[0] for r in body})==554
 return table('event caller line ordinal CP41_candidates possible_local_closure review required_policy_union',body)
def verify(write=False):
 p=D/'closure/transit.tsv'
 data=transit()
 if write:p.write_text(data)
 assert p.read_text()==data
if __name__=='__main__':verify('--write' in sys.argv)
