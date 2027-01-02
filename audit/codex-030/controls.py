"""Export only aggregate markers and JUnit identities of relevant synthetic controls."""
from pathlib import Path
from xml.etree import ElementTree as ET
import csv,re
a=Path('audit/codex-030')
tests=Path('app/build/test-results/testDebugUnitTest')
wanted=['Guard29Test','Challenge28Test','Recovery28Test','Continuity28Test','RetryGuard28Test','R1TerminalTest',
        'PackageDependencyArchitectureTest','SearchEvaluationTest','Codec30Test','Guard30Test','Challenge30Test']
with (a/'control-tests.tsv').open('w') as file,(a/'legacy-markers.txt').open('w') as markers:
    write=csv.writer(file,delimiter='\t',lineterminator='\n').writerow
    write(['suite','case','outcome','time_s'])
    for suite in wanted:
        path,=tests.glob('TEST-*.'+suite+'.xml')
        root=ET.parse(path).getroot()
        assert sum(int(root.get(k)) for k in ('failures','errors','skipped'))==0
        for case in root.findall('testcase'):
            assert not any(case.find(tag) is not None for tag in ('failure','error','skipped'))
            write([suite,case.get('name'),'PASS',case.get('time')])
        lines=root.findtext('system-out','').splitlines()
        for line in lines:
            if re.match(r'^(AC01\||AC10\||GUARD30\||SLOTS30\||CODEC30\||GUARD29\||HISTORY28\||R1 (append|reused|planner|concurrent|stored|rejected|reopened|negative)|EXPORT28\||TAIL28\|)',line):
                print(line,file=markers)
