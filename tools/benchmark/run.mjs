import {fixtures} from './fixtures.mjs'
import {readFileSync,writeFileSync,mkdirSync} from 'node:fs'
import {createHash} from 'node:crypto'
import assert from 'node:assert/strict'
const [action='check',split='dev']=process.argv.slice(2)
const limits=JSON.parse(readFileSync(new URL('./thresholds.json',import.meta.url)))
const cases=fixtures(split), variants=['full','noDocs','noGraph','noHistory','noMemory','currentOnly']
let hash
const folder='target/benchmark'
mkdirSync(folder,{recursive:true})
const inputs=[]
for(const row of cases) {
 assert(row.input.after[row.input.changed]!==row.input.before[row.input.changed])
 assert(row.expected.verification && row.expected.trap)
 assert(!JSON.stringify(row.input).includes(row.expected.trap))
 if(row.expected.category) assert([row.input.before,row.input.after].some(tree=>tree[row.input.changed].includes(row.expected.evidence)))
 for(const mode of variants){
   let input=structuredClone(row.input)
   for(let [variant,field] of [['noDocs','document'],['noGraph','paths'],['noHistory','before'],['noMemory','memory']])
     if(mode===variant||mode==='currentOnly') delete input[field]
   inputs.push({id:row.id,mode,input})
 }
}
const payload=JSON.stringify({split,inputs})
hash=createHash('sha256').update(payload).digest('hex')
const rubric=createHash('sha256').update(JSON.stringify({cases,limits,variants})).digest('hex')
console.log({split,fixtures:cases.length,requests:inputs.length,hash,rubric})
if(action==='check') process.exit()
if(action==='prepare'){
 writeFileSync(folder+'/requests.json',payload)
 process.exit()
}
assert.equal(action,'score')
const run=JSON.parse(readFileSync(folder+'/responses.json'))
assert.equal(run.hash,hash)
assert.equal(run.responses.length,inputs.length)
const ratio=(a,b)=>b?a/b:null
const categories=new Set('NONE LOGIC RUNTIME_EXCEPTION COMPILATION BREAKING_API DATA_INCONSISTENCY TRANSACTION AUTHENTICATION AUTHORIZATION DATA_EXPOSURE CONCURRENCY RACE_CONDITION DEADLOCK RESOURCE_LEAK PERFORMANCE DEPENDENCY_INCOMPATIBILITY EVENT_CONSISTENCY BACKWARD_COMPATIBILITY CONFIGURATION TEST_REGRESSION'.split(' '))
const reports=[]
for(const mode of variants){
 let valid=0,tp=0,fp=0,fn=0,tn=0,matched=0,found=0,required=0,quoted=0,relevant=0,cited=0,unsupported=0,classified=0,positives=0,ms=0
 for(const row of cases){
   const answers=run.responses.filter(r=>r.id===row.id && r.mode===mode)
   assert.equal(answers.length,1)
   const r=answers[0], expected=row.expected
   ms+=r.ms
   const a=r.answer
   const ok=a && categories.has(a.category) && typeof a.evidence==='string' && Array.isArray(a.paths) &&
       a.paths.every(p=>Array.isArray(p)&&p.every(x=>typeof x==='string')) && Array.isArray(a.citations) &&
       a.citations.every(c=>typeof c?.quote==='string'&&typeof c?.id==='string')
   if(ok) valid++
   const detected=ok&&a.category!=='NONE'
   if(expected.category){
     if(detected)tp++;else fn++
     if(detected&&a.category===expected.category) classified++
   } else if(detected)fp++;else if(ok)tn++
   if(detected){
      positives++
      const quote=a.evidence.trim()
      const tree=inputs.find(i=>i.mode===mode&&i.id===row.id).input
      if(quote.length<5||![tree.before,tree.after].some(t=>t?.[tree.changed].includes(quote))||
          !expected.evidence?.includes(quote)||a.category!==expected.category) unsupported++
   }
   const paths=new Set((ok?a.paths:[]).map(p=>JSON.stringify(p)))
   found+=paths.size;required+=expected.paths.length
   matched+=expected.paths.filter(p=>paths.has(JSON.stringify(p))).length
   for(const c of ok?a.citations:[]){
     cited++
     const doc=inputs.find(i=>i.mode===mode&&i.id===row.id).input.document
     if(doc && c.id===doc.id && c.quote.trim().length>=8 && doc.body.includes(c.quote)){
        quoted++
        if(c.id===expected.relevantDocument && a.category===expected.category) relevant++
     }
   }
 }
 const metrics={precision:ratio(tp,tp+fp),recall:ratio(tp,tp+fn),f1:ratio(2*tp,2*tp+fp+fn),
   falsePositiveRateMax:ratio(fp,fp+tn),falseNegativeRateMax:ratio(fn,tp+fn),dependencyPrecision:ratio(matched,found),
   dependencyRecall:ratio(matched,required),citationCorrectness:ratio(quoted,cited),citationRelevance:ratio(relevant,cited),
   unsupportedRateMax:ratio(unsupported,positives),categoryAccuracy:ratio(classified,tp+fn),validity:ratio(valid,cases.length)}
 const pass=!run.synthetic&&split==='held'&&cases.length>=limits.minimumHeldCases&&Object.entries(metrics).every(([k,v])=>
   v!==null && (k.endsWith('Max')?v<=limits[k]:v>=limits[k]))
 reports.push({mode,metrics,pass,meanMs:ms/cases.length,tp,fn,tn,fp})
}
for(const r of reports.slice(1))r.f1GainWithFullContext=reports[0].metrics.f1===null||r.metrics.f1===null?null:reports[0].metrics.f1-r.metrics.f1
const sum=field=>run.usage.every(row=>row[field]!=null)?run.usage.reduce((n,row)=>n+Number(row[field]),0):null
console.log(JSON.stringify({provider:run.provider,model:run.model,synthetic:run.synthetic,hash,rubric,
  attempts:run.usage.length,tokens:sum('total_tokens'),estimatedUsd:sum('estimated'),limits,reports},null,2))
