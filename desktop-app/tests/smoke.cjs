// Test entry only. Never packaged. No request reaches a real server.
const { app } = require('electron');
const { join } = require('node:path');
const assert = require('node:assert/strict');
const { setTimeout: delay } = require('node:timers/promises');
app.setAppPath(join(__dirname, '..'));
app.setPath('userData', require('node:fs').mkdtempSync(join(app.getPath('temp'), 'desk01-')));
const log = message => require('node:fs').appendFileSync('smoke.log',message+'\n');
log('started');
const seen = new Set();
let expired = false;
global.fetch = async (url, init) => {
  const path = new URL(url).pathname.slice(7);
  seen.add(path);
  if (path === '/health') return Response.json({status:'UP'});
  if (path === '/auth/login') return Response.json({accessToken:'test.parent.token',expiresIn:120});
  if (expired || init.headers.get('authorization') !== 'Bearer test.parent.token') {
    return Response.json({code:'unauthorized'}, {status:401});
  }
  if (path === '/auth/me') return Response.json({id:1,displayName:'Fixture',email:'test@example.org'});
  return Response.json([]);
};
setTimeout(() => app.exit(2), 25000);
app.once('browser-window-created', (_, win) => {
  log('window');
  const run = script => win.webContents.executeJavaScript(script);
  async function until(script) {
    for (let i=0; i<80; i++) {
      if (await run(script)) return;
      await delay(60);
    }
    throw Error('Timeout ' + script + ' ' + [...seen]);
  }
  win.webContents.once('did-finish-load', async () => {
    try {
      await until("location.hash === '#/login' && !!document.querySelector('form')");
      assert.equal(await run("typeof require === 'undefined' && typeof process === 'undefined' && isSecureContext"),true);
      assert.equal(await run("window.open('https://example.invalid') === null"),true);
      await run("location.hash='/register'");
      await until("document.querySelectorAll('input').length >= 4");
      await run("location.hash='/devices'");
      await until("location.hash === '#/login' && !!document.querySelector('form')");
      await run(`{
        const set = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set;
        for (const el of document.querySelectorAll('input')) {
          set.call(el,el.type==='password'?'fixture-only':'test@example.org');
          el.dispatchEvent(new Event('input',{bubbles:true}));
        }
        document.querySelector('form').requestSubmit();
      }`);
      await until("!!document.querySelector('main') && document.body.textContent.includes('Fixture')");
      for (const route of ['devices','applications','usage','policies','violations']) {
        await run("location.hash='/" + route + "'");
        await delay(250);
        assert.ok(await run("!!document.querySelector('main') && location.hash === '#/" + route + "'"));
      }
      assert.ok(seen.has('/auth/me') && seen.has('/devices') && seen.has('/health'));
      expired = true;
      await run("location.hash='/'");
      await until("location.hash === '#/login'");
      log('PASS Electron routes, isolation, login, bearer, 401');
      app.exit(0);
    } catch (e) {
      log(e.message);
      app.exit(1);
    }
  });
});
require('../main/main.cjs');
