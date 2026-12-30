"""Render the immutable CH30 observations. Run with python3 -B tools/report30.py."""
from ch30 import P,cases,assess
import json, csv
from collections import Counter
A=P('audit/codex-030')
def records(name):
    rows=[json.loads(line) for s in ('dev','reserved') for line in (A/(name+'-'+s+'.jsonl')).read_text().splitlines()]
    assert Counter(r['id'] for r in rows)==Counter(c['id'] for c in cases)
    return {r['id']:r for r in rows}
def tsv(file,header):
    writer=csv.writer(open(A/(file+'.tsv'),'w'),delimiter='\t',lineterminator='\n')
    writer.writerow(header.split())
    return writer.writerow
pairs=tsv('PAIRS','id split mandatory expected base delta candidate base_failures candidate_failures')
cost=tsv('COST','id revision cohort ms proposal followUp summary observe adapter hits stages SELECT SELECT_root INSERT UPDATE DELETE entries journal_B obligations_B')
status=tsv('STATUS','id revision terminal success_writes events metric claims speech history projection cut recover direct resume delivered')
slots=tsv('SLOTS','id revision mandatory PLANNED ELIGIBLE SCHEDULED EXECUTED VERIFIED PUBLISHED reason')
journal=tsv('WRITES','id revision n op task status stage closed entries targets slots repairs checks')
old=records('baseline')
new=records('candidate')
def classify(c,r):
    errors,delivery,n=assess(c,r)
    if not errors: return c['outcome']
    if n and c['outcome'] not in ('complete','recovered'): return 'false_success'
    if c['outcome']=='complete' and r['hits']==c['hits'].split(',') and r['terminal']==1: return 'complete_undelivered'
    if 'privacy' in errors: return 'unsafe_partial'
    if 'calls' in errors: return 'overheld' if c['outcome']=='complete' else 'unexpected_dispatch'
    return 'unclear' if c['outcome']=='local' else 'partial_undelivered'
def show(xs): return ','.join(xs) or '-'
for c in cases:
    k=c['id']
    o,n=old[k],new[k]
    a,b=classify(c,o),classify(c,n)
    first=assess(c,o)[0]
    final=assess(c,n)[0]
    delta='membaik' if first and not final else 'tetap' if a==b else 'mundur' if not first else 'tak_terukur'
    pairs([k,c['split'],c['mandatory'],c['outcome'],a,delta,b,show(first),show(final)])
    cohort=('same' if a in ('complete','complete_undelivered','recovered','local') else 'new') if b in ('complete','recovered','local') and c['fixture']!='mixed' else 'held'
    for rev,r in [('WO29',o),('WO30',n)]:
        errors,delivery,wins=assess(c,r)
        if r['leak']: delivery=[]
        trace=[s.split('|') for s in r['journal']]
        for i,w in enumerate(trace,1): journal([k,rev,i]+w)
        counts=Counter(w[0] for w in trace)
        io=Counter(r['io'])
        cost([k,rev,cohort,r['ms'],io['model'],io['refine'],io['summary'],io['observe'],show(r['calls']),show(r['hits']),
              r['stages'],r['select'],r['source'],counts['INSERT'],counts['UPDATE'],counts['DELETE'],r['entries'],r['recovery'],r['obligations']])
        status([k,rev,r['terminal'],wins]+[r[f] for f in 'events metric claims speech history projection cut recovered direct resume'.split()]+[show(delivery)])
        for i,q in enumerate(c['mandatory'].split(',')):
            local=q.isdecimal()
            executed=q in r['hits'] or q in r['calls']
            scheduled=executed or any(step.split('/')[0]==q for w in trace for step in w[6].split(','))
            planned=scheduled or any(w[7]!='-' and len(w[7].split(','))>i for w in trace)
            eligible=q in c['calls'].split(',') and (' lalu ' not in c['goal'] or not i or c['mandatory'].split(',')[i-1] in r['hits'])
            verified=eligible and q in r['hits'] and c['outcome']!='invalid' and (not i or ' lalu ' not in c['goal'] or c['mandatory'].split(',')[0] in r['hits'])
            published=q in delivery
            if local:
                eligible=True
                planned=scheduled=executed=verified=published=any(q in s for s in r['chat'])
            reason='-' if published else (
                'source or prerequisite invalid at commit' if c['outcome']=='invalid' else
                'recovery read only' if k[0]=='X' else
                'receipt without safe delivery' if verified else
                'unrequested dispatch' if executed and not eligible else
                'no matching hit' if executed else
                'local arithmetic only' if c['fixture']=='mixed' else
                'clarification or prohibition' if c['outcome']=='clarify' else
                'graph restriction' if not eligible else 'eligible remainder held')
            slots([k+'.'+str(i+1),rev,q]+list(map(int,(planned,eligible,scheduled,executed,verified,published)))+[reason])
