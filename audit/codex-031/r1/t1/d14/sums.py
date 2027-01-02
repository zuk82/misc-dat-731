"""All non-warmup episodes, no outlier exclusion. Keep distinct profile and trial."""
import csv,sys,pathlib,statistics
fields="validates readWall readCpu allocBytes mainSum otherSum gcEpisode gcMs throttleNear stampOps".split()
print("series","arm","n",*fields,"median_us","p95_us",sep="\t")
for name in sys.argv[1:]:
    p=pathlib.Path(name)
    rows=list(csv.DictReader(open(p/"episodes.tsv"),delimiter="\t"))
    for arm in ["base","t1"]:
        cases=[r for r in rows if r["side"]==arm and not r["id"].startswith("warmup-")]
        assert len(cases)==len(set(r["id"] for r in cases))==720
        for c in ["all","local","mix","failed","hold","reply","project"]:
            sub=[r for r in cases if c=="all" or r["id"].split("-")[2]==c]
            assert len(sub)==(720 if c=="all" else 120)
            d=sorted(int(r["final"]) for r in sub)
            print(p.name+"-"+c,arm,len(sub),*(sum(int(r[k]) for r in sub) for k in fields),d[len(d)//2-1],d[len(d)*95//100-1],sep="\t")
