// Independent control and restricted Docker networks. Synthetic listener and one fixed public-free probe.
import {createServer} from 'node:http'
import {once} from 'node:events'
import {execFile} from 'node:child_process'
import {promisify} from 'node:util'
import {randomUUID} from 'node:crypto'
import assert from 'node:assert/strict'
const docker=(...args)=>promisify(execFile)('docker',args,{windowsHide:true,timeout:60000})
const id='pilot-egress-'+randomUUID()
let arrivals=0
const sink=createServer((req,res)=>{
  if(req.url!=='/synthetic'){res.writeHead(404).end();return}
  arrivals++
  res.end('synthetic')
})
sink.listen(0,'127.0.0.1')
await once(sink,'listening')
const url='http://host.docker.internal:'+sink.address().port+'/synthetic'
const probe=net=>docker('run','--rm','--network',net,'--entrypoint','curl','pilot10/backend:candidate',
  '--noproxy','*','--max-time','5','-fsS',url)
try{
  assert.equal((await probe('bridge')).stdout,'synthetic')
  assert.equal(arrivals,1)
  await docker('network','create','--internal',id)
  try{
    let failed=false
    try{await probe(id)}catch(error){
      if(![6,7,28].includes(error.code))throw error
      failed=true
    }
    console.log('Control requests 1, isolated requests '+(arrivals-1))
    assert(failed&&arrivals===1,'Internal bridge alone did not isolate the listener')
  }finally{await docker('network','rm',id)}
}finally{sink.close()}
