"""Export only non-sensitive counts from the local qualification run. Never publish logs."""
from pathlib import Path
import json, re, csv
from collections import Counter
from xml.etree import ElementTree as ET

def read(name):
    return Path(name).read_text(encoding='utf-8-sig',errors='replace')

assert 'BUILD SUCCESS' in read('maven-final10.log')
target=Path('target/final10/target')
tests={}
for suite in ('surefire-reports','failsafe-reports'):
    for file in (target/suite).glob('TEST-*.xml'):
        root=ET.parse(file).getroot()
        assert not any(int(root.get(key,'0')) for key in ('errors','skipped','failures'))
        tests[root.get('name').split('.')[-1]]=int(root.get('tests'))
assert sum(tests.values())==57
assert re.search(r'pass 12\b', read('target/test-real.log'))
ids=json.loads(read('phase10-artifacts.json'))
backend=next(i['dockerId'] for i in ids['images'] if i['tag']=='pilot10/backend:candidate')
for log in ('contract-final10.log','restore-final10.log'):
    data=read(log)
    assert backend in data and 'Removed disposable stack' in data and '15' in data.splitlines()
assert 'Confirmed content erasure after restart and restore' in read('restore-final10.log')
assert 'Verified Swagger and 67 documented operations' in read('contract-final10.log')
assert 'Verified large source' in read('contract-final10.log')
assert 'Control requests 1, isolated requests 0' in read('egress-final10.log')
assert 'Restored version 8' in read('rehearsal10c.log') and 'preservation through 15' in read('rehearsal10c.log')
schema=json.loads(read('openapi.json'))
ops=[op for v in schema['paths'].values() for op in v.values()]
matches=list(csv.DictReader(read('phase10-advisories.csv').splitlines()))
cases=json.loads(read('src/test/resources/guardrail-cases.json'))
out={
 'scope':'Synthetic and isolated checks only. See AUDIT_PHASE_10.md for limits.',
 'candidate':backend,'suites':tests,'extensionTestsPassed':12,
 'sharedFixtureCounts':{k:len(v) for k,v in cases.items()},
 'host':json.loads(read('target/host10-result.log')),
 'importControls':json.loads(read('benchmark10.log')),
 'springFixtureChecks':[line[5:] for line in read('controls10.log').splitlines() if line.startswith('PASS ')],
 'operations':len(ops),'protectedOperations':sum(bool(op.get('security')) for op in ops),
 'restoredSchema':8,'migratedSchema':15,'oldProviderRecords':0,
 'postDeletionRestore':'checked selected API and table counts','oldBackupReplay':'not automated',
 'syntheticNetworkRequests':{'control':1,'internal':0},
 'matches':Counter(row['severity'] for row in matches),
 'distinctAdvisories':len(set(row['advisory'] for row in matches))
}
assert len(out['springFixtureChecks'])==11 and out['protectedOperations']==64
Path('phase10-evidence.json').write_text(json.dumps(out,indent=2)+'\n',encoding='utf8')
