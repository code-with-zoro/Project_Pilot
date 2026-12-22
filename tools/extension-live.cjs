const {Client}=require(process.env.PILOT_CLIENT || '../target/extension10/out/transport.js')
const assert=require('node:assert/strict'),{randomUUID}=require('node:crypto')
async function test(){
 const endpoint='http://localhost:'+process.env.PILOT_PORT
 let auth={}
 const request=async(path,body)=>{
  const r=await fetch(endpoint+'/api/v1'+path,{method:body?'POST':'GET',headers:{...auth,'Content-Type':'application/json'},body:JSON.stringify(body),redirect:'error'})
  if(!r.ok)throw Error('HTTP '+r.status)
  return r.json()
 }
 auth.Authorization='Bearer '+(await request('/auth/register',{email:randomUUID()+'@example.invalid',password:randomUUID()})).accessToken
 const projectId=(await request('/projects',{name:'Extension validation'})).id,workspaceId=randomUUID()
 const {token}=await request('/projects/'+projectId+'/integrations',{workspaceId})
 const client=new Client({endpoint,mode:'pilot',projectId,workspaceId},token)
 await client.pair();await client.pair(true)
 const send=(filePath,content,type,version,language,previousFilePath)=>client.send({filePath,content,type,language,previousFilePath,changedSymbols:[{symbolId:'<file>',kind:'FILE'}],references:[{symbolId:'<file>',filePath:'tests/Example.java',referenceType:'IMPORT',startLine:0,endLine:0}],relatedFiles:['tests/Example.java']},version)
 assert.equal(await send('A.java','class A {}','CREATED',1,'java'),'QUEUED')
 assert.equal(await send('B.java','class B {}','RENAMED',2,'java','A.java'),'QUEUED')
 assert.equal(await send('A.java','class A {}','RENAMED',3,'java','B.java'),'QUEUED')
 assert.equal(await send('src/app.tsx','export const App=()=>null','SYNC',4,'typescriptreact'),'QUEUED')
 assert.equal(await send('api/routes.cjs','module.exports = {}','MODIFIED',5,'javascript'),'QUEUED')
 assert.equal(await send('main.py','print(123)','MANUAL',6,'python'),'QUEUED')
 assert.equal(await send('main.py',undefined,'DELETED',7,'python'),'DELETED')
 const records=await request('/projects/'+projectId+'/files')
 assert.equal(records.length,4)
 assert.equal(records.find(f=>f.path==='A.java').revision,3)
 assert.equal(records.find(f=>f.path==='main.py').deleted,true)
 const original=records.find(f=>f.path==='src/app.tsx')
 const updated='export const App=()=>42'
 await client.pair()
 assert.equal(await send(original.path,updated,'MODIFIED',8,'typescriptreact'),'QUEUED')
 const refreshed=await request('/projects/'+projectId+'/files')
 assert.equal(refreshed.length,records.length)
 assert.deepEqual(refreshed.filter(f=>f.path===original.path).map(f=>f.id),[original.id])
 assert.equal((await request('/files/'+original.id)).sourceText,updated)
 assert.equal((await request('/files/'+original.id+'/history/4')).sourceText,'export const App=()=>null')
 console.log('Re-pair and repeat transfer preserved file ID, explorer count and prior revision')
 client.stop()
 console.log('Pilot handshake, heartbeat, Java rename round trip, TypeScript sync, Node save, Python manual and deletion passed')
}
test().catch(e=>{console.error(e.message);process.exitCode=1})
