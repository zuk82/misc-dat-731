"""Apply the unmodified R4 trace oracle to a single fresh local run."""
import sys
from pathlib import Path
sys.path.insert(0,"audit/codex-030/r4")
import score

path = Path(sys.argv[1]).resolve()
assert path.name.endswith(".jsonl.gz")
score.A = path.parent
score.run(path.name[:-9], score.normal)
