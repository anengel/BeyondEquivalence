const fs = require('node:fs')
const {spawn} = require('node:child_process')
const path = require('node:path')
process.chdir(path.resolve(__dirname, '../..'))
const variant = process.argv[2]
const limit = Number(process.argv[3] || 512)
if (!['modern','legacy'].includes(variant) || ![512,4096].includes(limit)) throw Error('Use legacy|modern [512|4096]')
const n = Number(process.argv[4]||3000)
if (![3000,5000].includes(n)) throw Error('Expected 3000 or 5000 items per group')
const restart = process.env.BEYONDEMC_RESTART
if(restart && !/^\d+$/.test(restart)) throw Error('Use numeric restart test ID')
const station=process.env.BEYONDEMC_STATION
if(station && !/^\d+$/.test(station))throw Error("Numeric station test id required")
const tps=process.env.BEYONDEMC_TPS
if(tps && (!/^\d+$/.test(tps) || station || restart)) throw Error('Use an independent numeric TPS test ID')
const dir = tps?'runs/tps-'+variant+'-'+tps:station?'runs/station-'+variant+'-'+station:restart ? 'runs/restart-'+variant+'-'+restart : 'runs/mixed-' + variant + '-' + limit + '-' + n
if(tps && fs.existsSync(dir))throw Error('Use a fresh TPS test ID')
fs.mkdirSync(dir + '/config/ProjectE', {recursive: true})
if (!/^eula=true\s*$/m.test(fs.readFileSync('run/eula.txt','utf8'))) throw Error('No accepted development EULA')
fs.copyFileSync('run/eula.txt',dir+'/eula.txt')
fs.writeFileSync(dir+'/server.properties','server-ip=127.0.0.1\nserver-port=0\nview-distance=2\nsimulation-distance=2\ngenerate-structures=false\nmax-tick-time=120000\n')
fs.writeFileSync(dir+'/config/beyondemc-server.toml','[materialize]\nmaxMaterializedItems = '+limit+'\n')
const entries = Array.from({length:n},(_,i)=>({id:'beyondemc:priced_'+i,emc:i+1}))
fs.writeFileSync(dir+'/config/ProjectE/custom_emc.json', JSON.stringify({entries}))
const log=fs.createWriteStream(dir+'/mixed.log')
const args=['runServer','-PtestN='+n,'--offline','--console=plain','-Pisolated','-PwithCreate','-PtestLimit='+limit,'-I','tools/mixed-storage/test.gradle']
if(process.env.BEYONDEMC_STORAGE_TEST==='1') args.push('-PstorageTest')
if(tps && process.env.BEYONDEMC_TPS_MEDIA==='1')args.push('-PwithMekanism')
if(tps)args.push('-PtpsTest='+tps)
if(process.env.BEYONDEMC_PIPE==='1')args.push('-PwithMekanism','-PpipeTest')
if(station)args.push('-PstationTest='+station)
if(restart) args.push('-PrestartTest='+restart)
if(variant==='modern') args.push('-Pmodern')
const child=spawn('cmd.exe',['/d','/c','tools\\gradlew-here.cmd',...args],{windowsHide:true})
let started=false,ended=false,passed=false
function stop() {
  if (!ended) { ended=true; child.stdin.write('stop\r\n') }
}
const timeout=setTimeout(stop,tps?360000:150000)
function data(chunk) {
  log.write(chunk)
  const t=chunk.toString()
  for(const line of t.split(/\r?\n/)) {
    if (line.includes('Done (') && !started) { started=true;child.stdin.write('reload\r\n') }
    if (/MIXED_TEST|BUILD FAILED|BUILD SUCCESSFUL/.test(line)) console.log(line)
    if (/MIXED_TEST (PASS|FAIL)/.test(line)) {passed=line.includes('MIXED_TEST PASS');stop()}
  }
}
child.stdout.on('data',data)
child.stderr.on('data',data)
child.on('close',code=>{clearTimeout(timeout);log.end();process.exitCode=code || (passed?0:1)})
