"""Normalize only the synthetic trace lines. Never copy raw logs or test XML."""
import gzip,json,sys
from pathlib import Path
from xml.etree import ElementTree
def read(path):
    if path.suffix=='.xml':
        return ElementTree.parse(path).findtext('system-out','')
    return path.read_text()
def extract(path):
    return [json.loads(s.split('OUTER30\t')[1]) for s in read(path).splitlines() if 'OUTER30\t' in s]
def encode(rows):
    return (''.join(json.dumps(d,ensure_ascii=False,separators=(',',':'))+'\n' for d in rows)).encode()
if __name__=='__main__':
    rows=extract(Path(sys.argv[1]))
    assert rows
    Path(sys.argv[2]).write_bytes(gzip.compress(encode(rows),mtime=0))
    print(len(rows),'traces,',sum(bool(d.get('fixture')) for d in rows),'complete')
