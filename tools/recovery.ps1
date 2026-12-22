param([switch]$Contract,[switch]$Candidate,[switch]$Restricted)
$ErrorActionPreference='Stop'
$project="pilot-audit-"+[guid]::NewGuid().ToString('N').Substring(0,12)
$runLog="$project.log"
$listener=[Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
$listener.Start()
$env:PILOT_PORT=$listener.LocalEndpoint.Port
$listener.Stop()
$env:WEBHOOK_PATH="/intake/"+[guid]::NewGuid().ToString('N')
$env:DB_USER='pilot'
foreach($name in @('JWT_SECRET','DB_PASSWORD','BROKER_PASSWORD','PROVIDER_ENCRYPTION_KEY')) { $bytes=New-Object byte[] 32; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes); [Environment]::SetEnvironmentVariable($name,[Convert]::ToBase64String($bytes),'Process') }
$definition=(Get-Content -Raw compose.yaml).Replace('    build: .','    image: project-pilot-project-pilot-backend:latest')
if ($definition -notmatch 'image: project-pilot-project-pilot-backend:latest' -or $project -notmatch '^pilot-audit-[a-f0-9]{12}$') {throw 'Unexpected test configuration'}
$definition=$definition.Replace('      RABBITMQ_DEFAULT_USER: pilot',"      RABBITMQ_SERVER_ADDITIONAL_ERL_ARGS: '+S 2:2'`n      RABBITMQ_DEFAULT_USER: pilot")

$definition=$definition.Replace('  retries: 10','  retries: 45').Replace('      BIND_ADDRESS: 0.0.0.0',"      JAVA_TOOL_OPTIONS: '-XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2 -Xmx384m'`n      BIND_ADDRESS: 0.0.0.0")
if($Restricted -and !$Candidate){throw 'Restricted test requires candidate images'}
if($Candidate){
    $definition=$definition.Replace('project-pilot-project-pilot-backend:latest','pilot10/backend:candidate').Replace('pgvector/pgvector:pg16','pilot10/postgres:candidate').Replace('rabbitmq:4-alpine','pilot10/broker:candidate').Replace('redis:7-alpine','pilot10/redis:candidate')
    if($Restricted){$definition=$definition.Replace('  private: {}','  private: { internal: true }')}
}
$env:AUDIT_STACK=$project
$env:AUDIT_CANDIDATE=[string]$Candidate.IsPresent
try {
 $definition | docker compose -p $project -f - up --no-build --pull never -d --wait --wait-timeout 540 *> $runLog
 if ($LASTEXITCODE -ne 0) {
    docker logs "$project-rabbitmq-1" 2>&1 | Select-String 'failed|error|exception' | Select-Object -Last 8
    docker logs "$project-project-pilot-backend-1" 2>&1 | Select-String 'failed|error|exception' | Select-Object -Last 8
    throw 'Disposable stack did not start'
 }
 if($Candidate){
    docker exec "$project-postgres-pgvector-1" psql -U pilot -d pilot -Atc 'select max(installed_rank) from flyway_schema_history where success'
    if($LASTEXITCODE){throw 'Migration verification failed'}
    docker inspect -f '{{.Image}}' "$project-project-pilot-backend-1"
 }
 if($Restricted){
    if((docker network inspect "${project}_private" --format '{{.Internal}}') -ne 'true'){throw 'Expected isolated bridge'}
    docker exec "$project-project-pilot-backend-1" sh -ec 'curl -fsS "http://127.0.0.1:$PILOT_PORT/actuator/health" && ! curl --max-time 3 --noproxy "*" -fsS http://192.0.2.1/'
    if($LASTEXITCODE){throw 'Restricted network check failed'}
    Write-Output 'Internal bridge and local health passed, external test address unavailable'
    return
 }
 if($Contract) {
    if($Candidate){
        node tools/extension-live.cjs
        if($LASTEXITCODE){throw 'Extension protocol validation failed'}
    }
    node tools/contract.mjs
    if($LASTEXITCODE){throw 'Contract validation failed'}
    return
 }
 @'
import {randomUUID} from 'node:crypto'
import {createServer} from 'node:http'
import {once} from 'node:events'
import {execFileSync} from 'node:child_process'
import assert from 'node:assert/strict'
import {setTimeout as wait} from 'node:timers/promises'
const origin='http://localhost:'+process.env.PILOT_PORT,api=origin+'/api/v1'
let auth={}
async function req(path,body,headers=auth,method=body?'POST':'GET'){
 const url=path.startsWith('/')?api+path:path
 assert.equal(new URL(url).origin,origin)
 const r=await fetch(url,{method,headers:{...headers,'Content-Type':'application/json'},body:JSON.stringify(body),redirect:'error',signal:AbortSignal.timeout(20000)})
 if(!r.ok)throw Error('HTTP '+r.status)
 return r.json()
}
const secret=randomUUID()
let verified=0
const model=createServer(async(req,res)=>{
 if(req.headers.authorization!=='Bearer '+secret){res.writeHead(401).end();return}
 verified++
 let body='';for await (const c of req)body+=c
 const ctx=JSON.parse(JSON.parse(body).messages.at(-1).content)
 res.end(JSON.stringify({message:{content:ctx.question?'Saved text':JSON.stringify({summary:'summary',observations:'example',inferredIntent:'demo',alternatives:'none',changes:'new',findings:[]})}}))
})
model.listen(0,'127.0.0.1');await once(model,'listening')
try{
 const user=await req('/auth/register',{email:randomUUID()+'@example.invalid',password:randomUUID()})
 auth={Authorization:'Bearer '+user.accessToken}
 const {id}=await req('/projects',{name:'Restart check'})
 const project='/projects/'+id
 const provider=await req('/providers',{projectId:id,provider:'OLLAMA',purpose:'CHAT',settings:{apiKey:secret,model:'synthetic',baseUrl:'http://localhost:'+model.address().port}})
 await req(project+'/provider',{providerId:provider.id},auth,'PUT')
 const pair={projectId:id,workspaceId:randomUUID()}
 const issued=await req(project+'/integrations',{workspaceId:pair.workspaceId})
 const h={'X-Integration-Token':issued.token}
 const {webhookUrl}=await req('/integrations/handshake',pair,h)
 for(const version of [1,2]) await req(webhookUrl,{...pair,eventId:randomUUID(),eventType:'FILE_SAVED',timestamp:new Date().toISOString(),fileVersion:version,filePath:'Sample.java',content:'int value = '+version+';'},h)
 const [file]=await req(project+'/files')
 const chat=await req(project+'/conversations',{title:'History'})
 const messages='/conversations/'+chat.id+'/messages'
 await req(messages,{fileId:file.id,message:'Synthetic question'})
 const history='/files/'+file.id+'/history'
 const before=await req(history),lines=await req(messages)
 assert.equal(before.length,2);assert.equal(lines.length,2);assert.equal(lines[1].body,'Saved text')
 const name=process.env.AUDIT_STACK
 assert.match(name,/^pilot-audit-[a-f0-9]{12}$/)
 const docker=(...args)=>execFileSync('docker',args,{windowsHide:true,timeout:120000})
 const app=name+'-project-pilot-backend-1',pg=name+'-postgres-pgvector-1'
 const pgRun=(...args)=>docker('exec',pg,...args)
 const health=async()=>{
 let ready=false
 for(let i=0;i<120;i++){await wait(2000);try{if((await fetch(origin+'/actuator/health',{signal:AbortSignal.timeout(3000)})).ok){ready=true;break}}catch{}}
 assert(ready)}
 docker('kill',app)
 docker('start',app)
 await health()
 console.log('Crash restart healthy')
 for(const service of ['rabbitmq','redis','postgres-pgvector']){
    docker('restart',name+'-'+service+'-1')
    await health()
    assert.deepEqual(await req(history),before)
    console.log(service+' restarted and history readable')
 }
 docker('stop',app)
 pgRun('pg_dump','-U','pilot','-Fc','-f','/tmp/pilot.dump','pilot')
 pgRun('createdb','-U','pilot','restored')
 pgRun('pg_restore','-U','pilot','-e','-d','restored','/tmp/pilot.dump')
 for(const sql of ['ALTER DATABASE pilot RENAME TO original','ALTER DATABASE restored RENAME TO pilot'])
    pgRun('psql','-v','ON_ERROR_STOP=1','-U','pilot','-d','postgres','-c',sql)
 docker('start',app)
 await health()
 assert.deepEqual(await req(history),before);assert.deepEqual(await req(messages),lines)
 const old=verified
 await req(messages,{fileId:file.id,message:'After restore'})
 assert(verified>old)
 console.log('Restored provider credential verified by synthetic loopback server')
 console.log('Isolated backend restart passed. Both snapshots and both chat rows matched exactly.')
 if(process.env.AUDIT_CANDIDATE==='True'){
   const erase=async value=>fetch(api+project+'/retention/purge',{method:'POST',
     headers:{...auth,'X-Erase-Project-Content':value},redirect:'error'})
   assert.equal((await erase('ERASE '+randomUUID())).status,400)
   assert.deepEqual(await req(history),before)
   assert((await erase('ERASE '+id)).ok)
   const empty=async()=>{
     assert.deepEqual(await req(project+'/files'),[])
     assert.deepEqual(await req(project+'/conversations'),[])
     const count=pgRun('psql','-U','pilot','-At','-d','pilot','-c',
       'select (select count(*) from snapshots)+(select count(*) from code_events)+(select count(*) from review_jobs)+(select count(*) from chat_messages)+(select count(*) from integrations)+(select count(*) from project_memory)+(select count(*) from impact_reports)').toString().trim()
     assert.equal(count,'0')
   }
   await empty()
   docker('restart',app)
   await health();await empty()
   docker('stop',app)
   pgRun('pg_dump','-U','pilot','-Fc','-f','/tmp/erased.dump','pilot')
   pgRun('createdb','-U','pilot','sanitized')
   pgRun('pg_restore','-U','pilot','-e','-d','sanitized','/tmp/erased.dump')
   for(const sql of ['ALTER DATABASE pilot RENAME TO erased','ALTER DATABASE sanitized RENAME TO pilot'])
     pgRun('psql','-v','ON_ERROR_STOP=1','-U','pilot','-d','postgres','-c',sql)
   docker('start',app);await health();await empty()
   console.log('Confirmed content erasure after restart and restore of post-deletion backup')
 }
}finally{model.close()}
'@ | node --input-type=module
 if($LASTEXITCODE -ne 0){throw 'Restart validation failed'}
} finally {
 $definition | docker compose -p $project -f - down -v
 if($LASTEXITCODE -ne 0){throw "Cleanup failed for $project"}
 Write-Output "Removed disposable stack $project"
}
