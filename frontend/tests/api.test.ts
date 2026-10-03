import { test } from 'node:test';
import assert from 'node:assert/strict';
import { ApiClient, ApiError } from '../src/api.ts';
import { holdOperation, money, remainingSeconds } from '../src/format.ts';

const user = { id: '9007199254740993', email: 'synthetic@example.com', displayName: 'User', role: 'USER' };
const grant = { accessToken: 'synthetic-access', tokenType: 'Bearer', expiresIn: 600, user };
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });

test('a malformed successful write response stays unconfirmed and retains the replay key', async () => {
  let writes = 0;
  const api = new ApiClient('/api/v1', (async () => { writes++; return new Response('malformed', { status: 201, headers: { 'Content-Type': 'application/json' } }); }) as typeof fetch);
  const key = api.key('hold:1:2');
  await assert.rejects(api.write('/holds', { sessionId: '1', seatIds: ['2'] }, key), error => error instanceof ApiError && error.code === 'NETWORK_UNCONFIRMED');
  assert.equal(api.key('hold:1:2'), key); assert.equal(writes, 1);
});

test('exact admin JSON integers reach the authenticated transport without Number conversion', async () => {
  let transmitted = '';
  const transport = (async (path: string, init: RequestInit) => {
    if (path.endsWith('/csrf')) return json({ token: 'masked', headerName: 'X-XSRF-TOKEN' });
    if (path.endsWith('/login')) return json(grant);
    transmitted = String(init.body); assert.equal(new Headers(init.headers).get('Authorization'), 'Bearer synthetic-access'); return json({ id: '1' });
  }) as typeof fetch;
  const api = new ApiClient('/api/v1', transport); await api.login('synthetic@example.com', 'synthetic-password');
  const body = '{"amountMinor":2305843009213693951,"currency":"CNY","name":"Standard","sectionIds":["1"]}';
  await api.writeJson('/admin/sessions/1/price-tiers', body); assert.equal(transmitted, body);
});

test('authentication fetches masked CSRF and keeps credentials in memory', async () => {
  const calls: { path: string; init: RequestInit }[] = [];
  const transport = (async (path: string, init: RequestInit) => {
    calls.push({ path, init }); return path.endsWith('/csrf') ? json({ token: 'masked-csrf', headerName: 'X-XSRF-TOKEN' }) : path.endsWith('/logout') ? new Response(null, { status: 204 }) : json(grant);
  }) as typeof fetch;
  const api = new ApiClient('/api/v1', transport); let session: unknown; api.onSession(value => { session = value; });
  await api.login('synthetic@example.com', 'synthetic-long-password'); assert.deepEqual(session, user);
  assert.equal(calls[1].init.credentials, 'include'); assert.equal((calls[1].init.headers as Record<string, string>)['X-XSRF-TOKEN'], 'masked-csrf');
  await api.get('/me'); assert.equal(new Headers(calls[2].init.headers).get('Authorization'), 'Bearer synthetic-access');
  await api.logout(); assert.equal(session, null);
});
test('simultaneous unauthorized reads share one refresh and replay each request once', async () => {
  let refreshes = 0; const reads = new Map<string, number>();
  const transport = (async (path: string, init: RequestInit) => {
    if (path.endsWith('/csrf')) return json({ token: 'masked', headerName: 'X-XSRF-TOKEN' });
    if (path.endsWith('/refresh')) { refreshes++; await new Promise(resolve => setTimeout(resolve, 5)); return json(grant); }
    const count = reads.get(path) ?? 0; reads.set(path, count + 1);
    return new Headers(init.headers).has('Authorization') ? json({ id: user.id }) : json({ code: 'INVALID_TOKEN', message: 'Sign in' }, 401);
  }) as typeof fetch;
  const api = new ApiClient('/api/v1', transport);
  await Promise.all([api.get('/me/orders'), api.get('/me/tickets')]); assert.equal(refreshes, 1); assert.deepEqual([...reads.values()], [2, 2]);
});
test('unknown write outcome preserves the same replay key', async () => {
  let writes = 0; const observed: string[] = [];
  const transport = (async (_path: string, init: RequestInit) => {
    writes++; observed.push(new Headers(init.headers).get('Idempotency-Key')!);
    if (writes === 1) throw new Error('Synthetic connection interruption'); return json({ id: '9007199254740993' });
  }) as typeof fetch;
  const api = new ApiClient('/api/v1', transport); const operation = holdOperation('9', ['9007199254740993', '2']);
  assert.equal(operation, holdOperation('9', ['2', '9007199254740993']));
  const key = api.key(operation);
  await assert.rejects(api.write('/holds', { sessionId: '9', seatIds: ['2'] }, key), (error: unknown) => error instanceof ApiError && error.code === 'NETWORK_UNCONFIRMED');
  await api.write('/holds', { sessionId: '9', seatIds: ['2'] }, api.key(operation)); assert.deepEqual(observed, [key, key]);
  api.forgetKey(operation); assert.notEqual(api.key(operation), key);
});
test('429 displays the retry delay and does not retry a business write automatically', async () => {
  let calls = 0;
  const api = new ApiClient('/api/v1', (async () => {
    calls++; return new Response(JSON.stringify({ code: 'RATE_LIMITED', message: 'Request budget exhausted', requestId: 'limited' }), { status: 429, headers: { 'Retry-After': '60' } });
  }) as typeof fetch);
  await assert.rejects(api.write('/holds', { sessionId: '1', seatIds: ['1'] }, 'stable-key'), (error: unknown) => error instanceof ApiError && error.requestId === 'limited' && error.retryAfter === 60);
  assert.equal(calls, 1);
});
test('untrusted backend messages and malformed error bodies never become display text', async () => {
  for (const body of [{ code: 'UNKNOWN_FAILURE', message: 'private SQL password ticket credential', requestId: 'safe-request' }, null, { code: 42, requestId: '<private-value>' }]) {
    const api = new ApiClient('/api/v1', (async () => json(body, 500)) as typeof fetch);
    await assert.rejects(api.get('/events', false), (error: unknown) => error instanceof ApiError && !error.message.includes('private') && (error.requestId === '' || error.requestId === 'safe-request'));
  }
});
test('money and IDs avoid Number conversion; countdown remains only a clamped hint', () => {
  assert.equal(money('900719925474099312'), 'CNY 9,007,199,254,740,993.12');
  assert.equal(money('0'), 'CNY 0.00'); assert.throws(() => money('-1'));
  assert.equal(remainingSeconds('2026-10-03T10:10:00Z', '2026-10-03T10:00:00Z', 1000, 301000), 300);
  assert.equal(remainingSeconds('2026-10-03T10:10:00Z', '2026-10-03T10:00:00Z', 1000, 901000), 0);
});
