// Usage: node tools/mixed-storage/tps-report.cjs 710 713 714 715 716
// Run from project root. One test id identifies a legacy and a modern run.
const fs=require('node:fs')
const path=require('node:path')
const ids=process.argv.slice(2)
if(!ids.length || ids.some(id=>!/^\d+$/.test(id))) throw Error('Supply numeric TPS run IDs')
const header='id,bd,phase,mode,stations,ticks,tps,mean_ms,p50_ms,p95_ms,p99_ms,max_ms,fixture_ms,over50'
const lines=[header]
for(const id of ids)for(const variant of ['legacy','modern']){
    const dir=path.join('runs','tps-'+variant+'-'+id)
    const log=fs.readFileSync(path.join(dir,'mixed.log'),'utf8')
    if(!log.includes('MIXED_TEST PASS tps'))throw Error('Unfinished '+dir)
    const rows=fs.readFileSync(path.join(dir,'station-tps.csv'),'utf8').trim().split(/\r?\n/).slice(1)
    const phases=new Map()
    for(const row of rows){
        const [phase,mode,n,sample,tick,fixture,interval,items]=row.split(',')
        if(!phases.has(phase))phases.set(phase,{mode,n,times:[],fixture:0,elapsed:0})
        const p=phases.get(phase)
        if(p.times.length!==+sample || +tick<+fixture || +interval<=0 || p.mode!==mode || p.n!==n ||
            +items!==(['MOVE','EMC','ALL'].includes(mode)?1024*n:0))throw Error('Invalid sample '+row)
        p.times.push(+tick/1e6)
        p.fixture+=+fixture/1e6
        p.elapsed+=+interval/1e9
    }
    for(const [phase,p] of phases){
        const t=p.times.sort((a,b)=>a-b),n=t.length
        if(n!==160)throw Error('Unexpected tick count')
        const pct=q=>t[Math.ceil(n*q)-1]
        const ms=[t.reduce((a,b)=>a+b,0)/n,pct(.5),pct(.95),pct(.99),pct(1),p.fixture/n].map(x=>x.toFixed(4))
        lines.push([id,variant==='modern'?'0.9.0':'0.7.30',phase,p.mode,p.n,n,(n/p.elapsed).toFixed(3),...ms,t.filter(x=>x>50).length].join(','))
    }
}
process.stdout.write(lines.join('\n')+'\n')
