import {writeFileSync} from 'node:fs'
import {randomUUID} from 'node:crypto'
import assert from 'node:assert/strict'
const port=process.env.PILOT_PORT,hook=process.env.WEBHOOK_PATH
assert(/^\d+$/.test(port)&&hook?.startsWith('/'))
const origin='http://localhost:'+port
const fetchLocal=(path,options={})=>fetch(origin+path,{...options,redirect:'error',signal:AbortSignal.timeout(60000)})
const res=await fetchLocal('/v3/api-docs')
assert.equal(res.status,200)
const spec=await res.json()
assert(spec.paths[hook].post)
delete spec.servers
spec.paths['/{webhookPath}']=spec.paths[hook]
delete spec.paths[hook]
const intake=spec.paths['/{webhookPath}'].post
intake.parameters??=[]
intake.parameters.push({name:'webhookPath',in:'path',required:true,schema:{type:'string'},description:'Template only. Use the entire webhookUrl returned by handshake, including nested path segments.'})
const rows=[]
const schemaName=s=>s?.$ref?.split('/').at(-1)??(s?.items?'array of '+schemaName(s.items):s?.type??'—')
const fmt=content=>Object.entries(content??{}).map(([type,v])=>type==='text/event-stream'?'SSE':schemaName(v.schema)).join(', ')||'—'
for(const [route,obj] of Object.entries(spec.paths).sort()){
 for(const [verb,op] of Object.entries(obj)){
   if(!['get','post','patch','delete','put'].includes(verb))continue
   const auth=op.security?.[0]?Object.keys(op.security[0])[0]:'public'
   assert.equal(auth,route.includes('/auth/')?'public':op===intake||/integrations\/(handshake|heartbeat)$/.test(route)?'integration':'bearer')
   assert(op.summary&&op.responses['400'])
   if(auth!=='public'){
     const url=op===intake?hook:route.replace(/\{[^}]+\}/g,()=>randomUUID())
     const pair={projectId:randomUUID(),workspaceId:randomUUID()}
     const body=auth!=='integration'?undefined:JSON.stringify(op===intake?
       {...pair,eventId:randomUUID(),eventType:'FILE_SAVED',timestamp:new Date().toISOString(),
        fileVersion:1,filePath:'Test.java',content:'class Test {}'}:pair)
     const probe=await fetchLocal(url,{method:verb.toUpperCase(),headers:{'Content-Type':'application/json'},body})
     assert([401,403].includes(probe.status),verb+' '+route+' unauthenticated '+probe.status)
     await probe.body?.cancel()
   }
   const params=(op.parameters??[]).filter(p=>p.in!=='path').map(p=>p.name+(p.required?'':'?'))
   const success=Object.entries(op.responses).filter(([code])=>code.startsWith('2')).map(([code,v])=>code+' '+fmt(v.content)).join(', ')
   assert(success)
   rows.push('| '+[verb.toUpperCase()+' '+route,auth,op.summary,[fmt(op.requestBody?.content),...params].join(' '),success].join(' | ')+' |')
 }
}
const exported=JSON.stringify(spec,null,2)
assert(!exported.includes(hook))
assert.equal((await fetchLocal('/api/v1/projects')).status,401)
assert.equal((await fetchLocal('/swagger-ui/index.html')).status,200)
writeFileSync('openapi.json',exported+'\n')
writeFileSync('API_INVENTORY.md','# API inventory\n\n'+rows.length+' operations from the disposable backend. See [OpenAPI](openapi.json) for schemas and [API guide](API_GUIDE.md) for constraints and examples. The intake row is a placeholder for the handshake URL. A question mark marks an optional parameter. Bearer uses the account JWT and integration uses X-Integration-Token.\n\n| Route | Auth | Purpose | Body and parameters | Success |\n|---|---|---|---|---|\n'+rows.join('\n')+'\n')
console.log('Verified Swagger and '+rows.length+' documented operations')
const register=async()=>{
 const response=await fetchLocal('/api/v1/auth/register',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({email:randomUUID()+'@example.invalid',password:randomUUID()})})
 assert.equal(response.status,201)
 return (await response.json()).accessToken
}
const tokens=await Promise.all([register(),register()])
const projects=await Promise.all(tokens.map(async token=>{
 const r=await fetchLocal('/api/v1/projects',{method:'POST',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:JSON.stringify({name:'Independent'})})
 assert.equal(r.status,201)
 return (await r.json()).id
}))
for(const [n,id] of projects.entries()) {
 for(const path of ['/projects/'+id+'/risks','/usage/summary?projectId='+id,'/projects/'+id+'/retention']){
   const status=async token=>(await fetchLocal('/api/v1'+path,{headers:{Authorization:'Bearer '+token}})).status
   assert.equal(await status(tokens[n]),200)
   assert.equal(await status(tokens[1-n]),404)
 }
}
console.log('Verified concurrent account creation and owner boundaries')
process.env.PILOT_ACCESS_TOKEN=tokens[0]
process.env.PILOT_EXTENDED_SMOKE='true'
await import('./mock-review.mjs')
const account={Authorization:'Bearer '+tokens[1]}
const pid=projects[1],workspaceId=randomUUID(),pair={projectId:pid,workspaceId}
const json=async (path,body,headers=account)=>{
 const r=await fetchLocal(path,{method:body?'POST':'GET',headers:{...headers,'Content-Type':'application/json'},body:JSON.stringify(body)})
 assert(r.ok,'HTTP '+r.status)
 return r.json()
}
const prefix='/api/v1/projects/'+pid
const issued=await json(prefix+'/integrations',{workspaceId})
const auth={'X-Integration-Token':issued.token}
const endpoint=new URL((await json('/api/v1/integrations/handshake',pair,auth)).webhookUrl)
assert.equal(endpoint.origin,origin)
const large='// Synthetic source\n'.repeat(40000)
for(let fileVersion=1;fileVersion<=52;fileVersion++){
 const event={...pair,fileVersion,filePath:'Big.java',eventType:'FILE_SAVED',eventId:randomUUID(),
   timestamp:new Date().toISOString(),content:(fileVersion===1?large:'')+'class V'+fileVersion+' {}'}
 const ack=await json(endpoint.pathname,event,auth)
 assert.equal(ack.outcome,'QUEUED')
}
const [file]=await json(prefix+'/files')
const history='/api/v1/files/'+file.id+'/history'
const first=await json(history),last=await json(history+'?page=1')
assert.equal(first.length,50)
assert.equal(last.length,2)
assert(first.concat(last).every(row=>row.sourceText==null))
assert.equal((await json(history+'/1')).sourceText,large+'class V1 {}')
console.log('Verified large source, two metadata pages and exact on-demand recovery of revision one')
