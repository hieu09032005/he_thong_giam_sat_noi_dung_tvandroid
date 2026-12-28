import { app, BrowserWindow, protocol, session, dialog } from 'electron';
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { backendOrigin, forward } from './bridge.cjs';

protocol.registerSchemesAsPrivileged([{ scheme: 'tvapp', privileges: {
  standard: true, secure: true, supportFetchAPI: true, corsEnabled: true,
}}]);

const root = 'tvapp://desktop/';
const csp = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'";
const mime: Record<string,string> = { html:'text/html', js:'text/javascript', css:'text/css' };

app.whenReady().then(async () => {
  const config = join(app.isPackaged ? app.getPath('userData') : app.getAppPath(), 'backend.json');
  const origin = backendOrigin(existsSync(config)
    ? JSON.parse(readFileSync(config, 'utf8').replace(/^\uFEFF/, '')).origin
    : 'http://localhost:8080');
  const allow = (url: string | undefined, permission: string) =>
    permission === 'clipboard-sanitized-write' && !!url?.startsWith(root);
  session.defaultSession.setPermissionRequestHandler((wc, permission, callback) =>
    callback(allow(wc.getURL(), permission)));
  session.defaultSession.setPermissionCheckHandler((wc, permission) => allow(wc?.getURL(), permission));
  protocol.handle('tvapp', async req => {
    if (!req.url.startsWith(root)) return Response.error();
    if (req.url.startsWith(root + 'api/')) return forward(req, origin);
    const file = new URL(req.url).pathname.slice(1) || 'index.html';
    if (req.method !== 'GET' || !/^(index\.html|assets\/[\w.-]+\.(css|js))$/.test(file)) return Response.error();
    return new Response(readFileSync(join(app.getAppPath(),'dist',file)), {headers:{
      'Content-Type':mime[file.split('.').pop()!] + '; charset=utf-8',
      'Content-Security-Policy':csp, 'X-Content-Type-Options':'nosniff',
    }});
  });
  const win = new BrowserWindow({
    width:1360, height:860, minWidth:960, minHeight:640, autoHideMenuBar:true,
    webPreferences:{nodeIntegration:false, contextIsolation:true, sandbox:true, webSecurity:true, devTools:!app.isPackaged},
  });
  win.removeMenu();
  win.webContents.setWindowOpenHandler(() => ({action:'deny'}));
  win.webContents.on('will-navigate', event => event.preventDefault());
  win.webContents.on('will-frame-navigate', event => event.preventDefault());
  session.defaultSession.on('will-download', event => event.preventDefault());
  await win.loadURL(root);
}).catch(() => {
  dialog.showErrorBox('TVMonitoring', 'Không thể khởi động. Kiểm tra backend.json và bản build Desktop.');
  app.quit();
});
app.on('window-all-closed', () => app.quit());
