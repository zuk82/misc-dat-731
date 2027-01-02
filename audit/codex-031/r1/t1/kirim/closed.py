"""Additional negative controls only. The locked UI score remains unchanged."""
import gzip,json,sys
rows={r['id']:r for r in map(json.loads,gzip.open(sys.argv[1],'rt'))}
for history in ('false','true'):
    r=rows['P3-full-'+history+'-claimed']
    events=r['events']
    assert [e[5] for e in events if e[1]=='committed']==[1]
    assert [e[5] for e in events if e[1]=='cut']==['full']
    for phase in ('before','scan','return','repeat'):
        row,=[e for e in events if e[1]=='row' and e[2]==phase]
        assert row[5:13]==['SUCCEEDED',True,False,False,0,True,True,history=='true']
    assert not any(e[2]!='send' and (e[1] in ('model','web','chat','tts','adapter','effect') or
        e[1]=='io' and e[5].startswith(('taken:','offer:','ack:'))) for e in events)
    assert not any('https://' in t for _,t,_ in r['history'])
    print(r['id'],'closed, absent from latest, no replay')
