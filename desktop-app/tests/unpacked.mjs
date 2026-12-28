import {createServer} from 'node:http';
import {spawn} from 'node:child_process';
import {mkdtempSync, writeFileSync} from 'node:fs';
import {resolve,join} from 'node:path';
import {tmpdir} from 'node:os';
import {once} from 'node:events';

const profile = mkdtempSync(join(tmpdir(),'desk01-unpacked-'));
const server = createServer((req,res) => {
  res.writeHead(200,{'Content-Type':'application/json'});
  res.end('{"status":"UP"}');
});
server.listen(0,'127.0.0.1');
await once(server,'listening');
writeFileSync(join(profile,'backend.json'),JSON.stringify({origin:'http://127.0.0.1:'+server.address().port}));
const env = {...process.env};
delete env.ELECTRON_RUN_AS_NODE;
const exe = spawn(resolve('release/win-unpacked/TVMonitoring.exe'),['--user-data-dir='+profile],{env,windowsHide:true});
try {
  const [req] = await once(server,'request',{signal:AbortSignal.timeout(20000)});
  if (req.method !== 'GET' || req.url !== '/api/v1/health') throw Error('Unexpected startup request');
  console.log('PASS packaged renderer reached loopback health fixture');
} finally {
  exe.kill();
  server.close();
}
