"""Build the release register only from complete offline scans and verified local artifacts."""
import csv, hashlib, html, json, sys, zipfile
from collections import Counter
from pathlib import Path
ext = Path(sys.argv[1])
build = Path(sys.argv[2])
vsix = ext / 'project-pilot-0.3.0.vsix'
jar = build / 'project-pilot-0.1.0.jar'
def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

with zipfile.ZipFile(vsix) as package:
    entries = package.namelist()
    assert len(entries)==len(set(entries))
    for name in entries:
        if name in ['extension.vsixmanifest','[Content_Types].xml']:
            continue
        assert name in ('extension/package.json','extension/readme.md','extension/.gitignore','extension/out/guardrails.json') or (
            name.startswith('extension/out/') and name.endswith('.js') and name.count('/')==2)
        assert package.read(name)==(ext/name[len('extension/'):]).read_bytes()
    for path in (ext/'out').glob('*.js'):
        assert 'extension/out/'+path.name in entries
    assert json.loads(package.read('extension/out/guardrails.json'))==json.loads(Path('src/main/resources/guardrails.json').read_bytes())
assert json.loads((ext/'src/test/guardrail-cases.json').read_bytes())==json.loads(Path('src/test/resources/guardrail-cases.json').read_bytes())
with zipfile.ZipFile(jar) as z:
    assert json.loads(z.read('BOOT-INF/classes/guardrails.json'))==json.loads((ext/'src/guardrails.json').read_bytes())
def export(name,fields,content):
    with open(name,'w',newline='',encoding='utf-8-sig') as file:
        out=csv.writer(file)
        out.writerow(fields)
        out.writerows(content)
matches=[]
inventory=[]
severity=['CRITICAL','HIGH','MEDIUM','LOW','UNKNOWN']
identity={'vsix_sha256':sha(vsix),'vsix_entries':len(entries),'lock_sha256':sha(ext/'package-lock.json'),'backend_jar_sha256':sha(jar)}
for label in ['backend','postgres','redis','broker','extension']:
    scan=json.loads(Path('target/phase10-'+label+'.log').read_bytes())
    results=scan['Results']
    assert results and any(x.get('Packages') for x in results)
    if label!='extension':
        identity[label]=scan['Metadata']['ImageID']
    else:
        label='extension-dev'
    for r in results:
        for p in r.get('Packages',[]):
            inventory.append([label,r['Type'],p['Name'],p.get('Version'),p.get('Identifier',{}).get('PURL'),','.join(p.get('Licenses',[]))])
        for v in r.get('Vulnerabilities',[]):
            tier=v['Severity']
            blocking=tier in ('CRITICAL','HIGH')
            desc='Version match. Reachability unverified.'
            action='Review upstream patch and runtime usage'
            if label=='postgres':
                action='Keep isolated. Qualify patched PostgreSQL 16 and pgvector base before release.'
                desc='Installed in database image. Package-specific reachability unverified.'
                if v['PkgName']=='libxml2':
                    desc='Installed XML library. Database XML input paths unqualified. No scanner fix listed.'
            elif r['Type']=='jar':
                action='Review supported framework BOM and retest integration and isolation.'
                if v['VulnerabilityID']=='CVE-2026-47884':
                    desc='Affected library. No XsltView or server view rendering in reviewed source.'
                if v['VulnerabilityID']=='CVE-2026-47890':
                    desc='Affected library. SSE controllers send event data and maps, no rendered fragments.'
            elif label=='extension-dev':
                action='Build-only. Upgrade parent tooling and repackage.'
            elif label=='backend':
                action='Refresh JRE base and retest service.'
            matches.append([label,r['Type'],v['PkgName'],v['InstalledVersion'],v['VulnerabilityID'],tier,v.get('FixedVersion',''),v.get('Status',''),v.get('PrimaryURL',''),desc,action,'HOLD' if blocking else 'REVIEW'])
matches.sort(key=lambda v:(severity.index(v[5]),v[0],v[2],v[4]))
fields=['image','type','package','version','advisory','severity','fix','status','reference','applicability','mitigation','release']
export('phase10-advisories.csv',fields,matches)
export('phase10-sbom.csv',['component','type','package','version','purl','licenses'],inventory+[
    ['extension','vsix','project-pilot','0.3.0','',''],['backend','application','project-pilot','0.1.0','','']])
Path('phase10-artifacts.json').write_text(json.dumps(identity,indent=2)+'\n')
counts=Counter(v[5] for v in matches)
print(identity,len(inventory),len(matches),len(set(v[4] for v in matches)),counts)
table=['| Component | Critical | High | Medium | Low | Unknown | Total |','|---|---:|---:|---:|---:|---:|---:|']
for label in ['backend','postgres','redis','broker','extension-dev','All']:
    current=[v for v in matches if v[0]==label or label=='All']
    tally=Counter(v[5] for v in current)
    table.append('| '+' | '.join([label]+[str(tally[k]) for k in severity]+[str(len(current))])+' |')
print(*table,sep='\n')
template=Path('advisory-register.html').read_text(encoding='utf8').replace('14 DEC 2026','15 DEC 2026')
page=template.split('<p>')[0]+'<p>Phase 10 candidates · '+str(len(matches))+' version matches. All critical and high matches require disposition before release. Scanner results do not prove exploitability. The CSV includes release decisions and controls.</p><label>Component <select id=component><option value="">All</option>'
page+=''.join('<option>'+k+'</option>' for k in ('backend','postgres','broker','redis','extension-dev'))
page+='</select></label>'+template.split('</select></label>',1)[1].split('<tbody>')[0]+'<tbody>'
for match in matches:
    i,t,p,v,a,s,f,_,u=[html.escape(x) for x in match[:9]]
    if u.startswith('https://'):
        a=f'<a href="{u}" rel="noreferrer" target="_blank">{a}</a>'
    page+=f'<tr><td class="{s}">{s}</td><td>{i}</td><td>{t}</td><td>{p}</td><td>{v}</td><td>{a}</td><td>{f or "—"}</td></tr>'
page+='</tbody>'+template.split('</tbody>')[1]
assert page.count('<tr>')==len(matches)+1
Path('phase10-register.html').write_text(page,encoding='utf8')
