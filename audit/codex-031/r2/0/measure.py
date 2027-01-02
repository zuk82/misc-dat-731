"""CSV/TSV tab, satu baris per observasi. Durasi us dan penghitung nonnegatif."""
import collections,csv,math,sys,statistics
fields='initial_us final_us provider_us conflict_us delivery_us sql files main_files main_sql cpu_us allocated_bytes model web http payload_bytes tokens retries fallback'.split()
groups=collections.defaultdict(list)
for r in csv.DictReader(sys.stdin,delimiter='\t'):
 key=tuple(r[x] for x in ['arm','work','output','status','temperature','lane'])
 assert all(key)
 groups[key].append(r)
print('arm work output status temperature lane metric measured total p50 p95 p99'.replace(' ','\t'))
for key,rows in sorted(groups.items()):
 for k in fields:
  a=sorted(int(x[k]) for x in rows if x.get(k) not in (None,'','NA'))
  assert not a or min(a)>=0
  def q(p,n):return a[math.ceil(p*len(a))-1] if len(a)>=n else 'NA'
  print(*key,k,len(a),len(rows),q(.5,1),q(.95,20),q(.99,100),sep='\t')
