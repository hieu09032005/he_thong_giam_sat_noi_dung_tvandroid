export function backendOrigin(value: unknown): string {
  if (typeof value !== 'string') throw Error('Missing origin');
  const u = new URL(value);
  const local = ['localhost', '127.0.0.1', '[::1]'].includes(u.hostname);
  if ((u.protocol !== 'https:' && !(local && u.protocol === 'http:')) ||
      u.username || u.password || u.href !== u.origin + '/') throw Error('Invalid origin');
  return u.origin;
}

const routes: Record<string, RegExp> = {
  GET: /^\/(health|auth\/me|devices(\/[1-9]\d*(\/(info|applications|usage(\/summary)?|policies(\/[1-9]\d*)?|violations))?)?)$/,
  POST: /^\/(auth\/(login|register)|pairing\/codes|devices\/[1-9]\d*\/policies)$/,
  PUT: /^\/devices\/[1-9]\d*\/policies\/[1-9]\d*$/,
  DELETE: /^\/devices\/[1-9]\d*(\/policies\/[1-9]\d*)?$/,
};

function validQuery(path: string, params: URLSearchParams) {
  const allowed = new Set<string>();
  if (/\/(applications|usage|policies|violations)$/.test(path)) {
    allowed.add('page').add('size');
  }
  if (/\/(usage(\/summary)?|violations)$/.test(path)) {
    allowed.add('from').add('to').add('packageName');
  }
  if (path.endsWith('/applications')) allowed.add('includeAbsent');
  if (path.endsWith('/violations')) allowed.add('violationType');
  if (/\/policies\/\d+$/.test(path)) allowed.add('expectedVersion');
  for (const [key, value] of params) {
    if (!allowed.delete(key) || !/^[\w.-]{1,255}$/.test(value)) return false;
  }
  return true;
}

export async function forward(req: Request, origin: string): Promise<Response> {
  const url = new URL(req.url);
  const path = url.pathname.slice('/api/v1'.length);
  const method = req.method;
  const invalid = () => Response.json({code:'invalid_request'}, {status:400});
  if (!url.href.startsWith('tvapp://desktop/api/v1/') || !routes[method]?.test(path) ||
      !validQuery(path, url.searchParams)) return invalid();
  const headers = new Headers({Accept:'application/json'});
  const token = req.headers.get('authorization');
  if (token && !['/auth/login','/auth/register','/health'].includes(path)) {
    if (!/^Bearer [\w.-]+$/.test(token)) return invalid();
    headers.set('Authorization', token);
  }
  let body;
  if ((method === 'POST' && path !== '/pairing/codes') || method === 'PUT') {
    body = await req.text();
    if (body.length > 16384) return invalid();
    try {
      const data = JSON.parse(body);
      const keys = path === '/auth/login' ? ['email','password']
        : path === '/auth/register' ? ['email','password','displayName']
        : ['policyType','dailyLimitMinutes','enabled',method === 'PUT' ? 'expectedVersion' : 'packageName'];
      if (!data || typeof data !== 'object' || Array.isArray(data) ||
          Object.keys(data).length !== keys.length ||
          !keys.every(k => Object.hasOwn(data,k) && (data[k] === null || ['string','number','boolean'].includes(typeof data[k])))) return invalid();
    } catch { return invalid(); }
    headers.set('Content-Type','application/json');
  }
  try {
    const response = await fetch(origin + url.pathname + url.search, {
      headers, method, body, redirect:'error', credentials:'omit',
      signal: AbortSignal.any([req.signal, AbortSignal.timeout(10000)]),
    });
    const content = response.status === 204 ? null : await response.arrayBuffer();
    return new Response(content, {status:response.status, headers:{
      'content-type':'application/json', 'cache-control':'no-store', 'x-content-type-options':'nosniff',
    }});
  } catch {
    return Response.json({code:'network_error'}, {status:502});
  }
}
