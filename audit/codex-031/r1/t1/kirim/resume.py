"""Read the two P3 series independently. Fail on missing cut or unexpected consumption."""
import sys,gzip,json,itertools
for f in sys.argv[1:]:
    rows=[json.loads(s) for s in gzip.open(f,'rt')]
    shapes=['partial'] if 'managed' in f else ['full','partial']
    assert [r['id'] for r in rows]==['P3-'+'-'.join(v) for v in itertools.product(shapes,['false','true'],['active','noop','rotate','ambiguous','claimed','race'])]
    for r in rows:
        _,shape,h,who=r['id'].split('-')
        ev=r['events']
        assert [e[5] for e in ev if e[1]=='cut']==[shape]
        def phases(kind):
            return [e[2] for e in ev if e[1]=='io' and e[5]==kind+':false' and e[2]!='send']
        expected=[] if who in ('rotate','claimed') else ['return' if who=='noop' else 'scan']
        links=sum('https://' in m[1] for m in r['history'])
        assert phases('taken')==expected and phases('ack')==([] if who=='ambiguous' else expected),r['id']
        assert links==int(h=='true' and bool(expected) and who!='ambiguous'),r['id']
        assert not any(e[1] in ('adapter','web','model','effect','tts') and e[2]!='send' for e in ev)
        if who=='noop':
            scan,=[e for e in ev if e[1]=='row' and e[2]=='scan']
            assert scan[6:10]==[False,False,True,1]
    print(f,len(rows),'ok')
