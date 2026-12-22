import {createServer} from 'node:http';
import {randomUUID} from 'node:crypto';
import {once} from 'node:events';
import {setTimeout as wait} from 'node:timers/promises';
import assert from 'node:assert/strict';

const {PILOT_PORT,PILOT_ACCESS_TOKEN} = process.env;
assert(PILOT_PORT && PILOT_ACCESS_TOKEN, 'Set PILOT_PORT and PILOT_ACCESS_TOKEN');
const origin = new URL('http://localhost:'+PILOT_PORT).origin;
const api = origin+'/api/v1';
const auth = {Authorization:'Bearer '+PILOT_ACCESS_TOKEN};
const model = createServer(async (req,res)=>{
    let body='';
    for await (const chunk of req) body+=chunk;
    try {
        const input=JSON.parse(body);
        res.setHeader('Content-Type','application/json');
        if(req.url==='/api/embed') return res.end(JSON.stringify({embeddings:[[1,2,3]]}));
        const context=JSON.parse(input.messages.at(-1).content);
        if(context.question) {
            if(!context.documentation.length || !context.previousReviews.length || !context.currentCode)
                throw new Error('Missing project context');
            if(context.question==='Check bounded history' && (context.recent.length!==12 || !context.earlierExcerpts.includes('Explain this file')))
                throw new Error('Incorrect historical window')
            if(!input.stream) return res.end(JSON.stringify({message:{content:'Stored answer'}}));
            if(!context.recent.some(row=>row.text==='Stored answer')) throw new Error('Missing earlier turn');
            res.setHeader('Content-Type','application/x-ndjson');
            res.write(JSON.stringify({message:{content:'Remembered'}})+'\n');
            await wait(50);
            return res.end(JSON.stringify({message:{content:' context'},done:true})+'\n');
        }
        const report={
            summary:'Test only', observations:'One variable', inferredIntent:'Demonstration',
            changes:'Initial version', alternatives:'More descriptive name',
            findings:[{category:'Readability',severity:'LOW',confidence:0.9,symbol:'x',
                startLine:1,endLine:1,evidence:'int x',problem:'Short name',consequences:'Ambiguity',
                explanation:'The name does not describe its role',solution:'Rename it',
                citations:[{chunkId:context.documentation[0].chunkId,quote:'Use descriptive names'}]}]
        };
        res.end(JSON.stringify({message:{content:JSON.stringify(report)}}));
    } catch { res.writeHead(400); res.end(); }
});
model.listen(0,'127.0.0.1');
await once(model,'listening');
async function request(url,body,headers=auth,method=body?'POST':'GET') {
    assert.equal(new URL(url).origin,origin);
    const form=body instanceof FormData;
    const response=await fetch(url,{method,redirect:'error',signal:AbortSignal.timeout(30000),
        headers:form?headers:{...headers,'Content-Type':'application/json'},body:form?body:JSON.stringify(body)});
    if(!response.ok) throw new Error('API status '+response.status);
    if(response.status!==204) return response.json();
}
async function poll(url) {
    for(let n=0;n<60;n++) {
        const data=await request(url);
        if(data.state==='COMPLETED') return data;
        if(data.state==='FAILED') throw new Error(data.failure);
        await wait(1000);
    }
    throw new Error('Timed out waiting for worker');
}
let project;
try {
    const {id}=await request(api+'/projects',{name:'Review smoke '+randomUUID()});
    project=api+'/projects/'+id;
    for(const purpose of ['CHAT','EMBEDDING']) {
        const provider=await request(api+'/providers',{projectId:id,provider:'OLLAMA',purpose,
            settings:{model:'simulation',baseUrl:'http://localhost:'+model.address().port}});
        await request(project+'/provider',{providerId:provider.id},auth,'PUT');
    }
    const form=new FormData();
    form.set('file',new Blob(['Use descriptive names.']),'Guide.md');
    const doc=await request(project+'/documents/upload',form);
    await poll(api+'/documents/'+doc.id+'/status');
    const pair={workspaceId:randomUUID(),projectId:id};
    const {token}=await request(project+'/integrations',{workspaceId:pair.workspaceId});
    const headers={'X-Integration-Token':token};
    const {webhookUrl}=await request(api+'/integrations/handshake',pair,headers);
    const ack=await request(webhookUrl,{...pair,eventId:randomUUID(),eventType:'FILE_SAVED',
        timestamp:new Date().toISOString(),fileVersion:1,filePath:'Demo.java',content:'int x;',
        changedSymbols:['Demo.x'],referenceCoverage:'PARTIAL',
        references:[{symbol:'Demo.x',filePath:'DemoTest.java',startLine:3,endLine:3,referenceType:'TEST'}]},headers);
    const review=await poll(api+'/reviews/'+ack.receipt);
    assert.equal(review.result.findings[0].citations[0].documentId,doc.id);
    const fileId=review.fileId;
    const analysis=await request(project+'/impact-analysis',{fileId,maxDepth:2});
    const impact=await poll(api+'/impact-analysis/'+analysis.id);
    assert.equal(impact.evidence.partial,true);
    assert.deepEqual(impact.result.dependentTests,['DemoTest.java']);
    const chat=await request(project+'/conversations',{title:'Pilot smoke'});
    const base=api+'/conversations/'+chat.id;
    const answer=await request(base+'/messages',{fileId,message:'Explain this file'});
    assert.equal(answer.answer,'Stored answer');
    const streamed=await fetch(base+'/stream',{method:'POST',headers:{...auth,'Content-Type':'application/json'},
        body:JSON.stringify({fileId,message:'Recall previous answer'}),signal:AbortSignal.timeout(30000)});
    const text=await streamed.text();
    assert.match(text,/event:delta/);
    assert.match(text,/event:done/);
    const messages=await request(base+'/messages');
    assert.equal(messages.length,4);
    assert.equal(messages.at(-1).body,'Remembered context');
    console.log('Verified partial impact, dependent tests, project-aware chat, SSE and saved history.');
    if(process.env.PILOT_EXTENDED_SMOKE==='true'){
        for(let n=0;n<10;n++) await request(base+'/messages',{fileId,message:'Synthetic question '+n})
        await request(base+'/messages',{fileId,message:'Check bounded history'})
        assert.equal((await request(base+'/messages')).length,26)
        console.log('Verified 13 persisted exchanges, 12 recent messages and older excerpts')
    }
    const stream=await fetch(project+'/events/stream',{headers:auth,signal:AbortSignal.timeout(10000)});
    let events='';
    for await (const data of stream.body) {
        events+=Buffer.from(data).toString();
        if(events.includes('REVIEW_COMPLETED')) break;
    }
    assert.match(events,/DOCUMENT_COMPLETED/);
    assert.match(events,/REVIEW_COMPLETED/);
    console.log('Verified document indexing, review delivery, source citation and SSE using synthetic data.');
} finally {
    model.close();
    if(project) await request(project,undefined,auth,'DELETE');
}
