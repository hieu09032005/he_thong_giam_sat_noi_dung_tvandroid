import test from 'node:test';
import assert from 'node:assert/strict';
import { createServer } from 'node:http';
import bridge from '../main/bridge.cjs';
import { validateDailyLimitInput, isProtectedPackage } from '../src/utils/policies.ts';
import { getCalendarDaysBetween, formatCalendarDate, formatDurationMs } from '../src/utils/formatters.ts';
import { apiClient, setInMemoryToken, setUnauthorizedHandler, isRequestCanceled } from '../src/services/apiClient.ts';
import axios from 'axios';

const { backendOrigin, forward } = bridge;
const root = 'tvapp://desktop/api/v1';
test('Only HTTPS or loopback HTTP origin', () => {
  for (const url of ['http://localhost:8080','https://api.example.org','http://127.0.0.1']) {
    assert.equal(backendOrigin(url),url);
  }
  for (const url of ['http://example.org','https://u:p@example.org','file:///','https://example.org/path','http://localhost.example.org']) {
    assert.throws(() => backendOrigin(url));
  }
});
test('Reject device endpoints, unsupported operations and extra fields', async () => {
  for (const [method,path,body] of [['GET','/devices/me'],['POST','/devices/me/sync'],['POST','/devices/pair'],
    ['DELETE','/auth/me'],['GET','/devices/2/usage?redirect=a'],['PUT','/devices/1/policies/1','{"extra":true}']]) {
    assert.equal((await forward(new Request(root+path,{method,body}),'')).status,400);
  }
});
test('Loopback fixture preserves version, 409 and blocks redirects and cookies', async t => {
  const seen = [];
  const server = createServer((req,res) => {
    seen.push([req.method,req.url,req.headers.authorization,req.headers.cookie]);
    if (req.url.endsWith('/health')) res.writeHead(302,{Location:'/unexpected'});
    else res.writeHead(409,{'Set-Cookie':'x=1'});
    res.end('{}');
  });
  await new Promise(resolve => server.listen(0,'127.0.0.1',resolve));
  t.after(()=>server.close());
  const origin = 'http://127.0.0.1:'+server.address().port;
  const headers = {authorization:'Bearer fixture',cookie:'x=2'};
  const result = await forward(new Request(root+'/devices/1/policies/2?expectedVersion=5',{headers,method:'DELETE'}),origin);
  assert.equal(result.status,409);
  assert.equal(result.headers.get('set-cookie'),null);
  assert.equal((await forward(new Request(root+'/health',{headers}),origin)).status,502);
  assert.deepEqual(seen,[['DELETE','/api/v1/devices/1/policies/2?expectedVersion=5','Bearer fixture',undefined],['GET','/api/v1/health',undefined,undefined]]);
});
test('Daily policy boundaries and protected packages',()=>{
  for (const raw of ['0','-1','1.5','1441','']) assert.ok(validateDailyLimitInput(raw).error);
  for (const n of [1,1440]) assert.equal(validateDailyLimitInput(String(n)).value,n);
  assert.ok(isProtectedPackage('com.tvmonitoring.agent') && isProtectedPackage('com.android.settings'));
});
test('Calendar dates and zero versus absent',()=>{
  assert.equal(getCalendarDaysBetween('2026-03-01','2026-03-31'),30);
  assert.equal(formatCalendarDate('2026-01-01'),'01/01/2026');
  assert.notEqual(formatDurationMs(null),formatDurationMs(0));
});
test('Policy conflict propagates without retry',async ()=>{
  let calls=0;
  await assert.rejects(apiClient.put('/devices/1/policies/2',{expectedVersion:3},{adapter:async config=>{
    calls++;
    assert.equal(JSON.parse(config.data).expectedVersion,3);
    throw new axios.AxiosError('conflict',undefined,config,null,{status:409,data:{code:'conflict',message:'Policy version conflict'}});
  }}),e=>e.isVersionConflict && e.status===409);
  assert.equal(calls,1);
});
test('Old 401 does not clear a new session',async ()=>{
  let calls=0;
  setUnauthorizedHandler(()=>calls++);
  setInMemoryToken('old');
  const adapter=async config=>{
    setInMemoryToken('new');
    throw new axios.AxiosError('expired',undefined,config,null,{status:401,data:{}});
  };
  await assert.rejects(apiClient.get('/devices',{adapter}));
  assert.equal(calls,0);
  await assert.rejects(apiClient.get('/devices',{adapter}));
  assert.equal(calls,1);
});
test('Cancellation survives interceptors',async ()=>{
  await assert.rejects(apiClient.get('/devices',{signal:AbortSignal.abort()}),isRequestCanceled);
});
