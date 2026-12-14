import { test } from 'node:test';
import assert from 'node:assert/strict';
import { ApiClient, ApiError } from '../src/api.ts';
import { confirmPurchase, readReply, type Option } from '../src/booking.ts';

const hold = {
  id: '9007199254740993', sessionId: '4', status: 'ACTIVE',
  expiresAt: '2026-12-12T10:10:00Z', serverTime: '2026-12-12T10:00:00Z',
  items: [{ sessionSeatId: '7', unitAmountMinor: '12000', currency: 'CNY' }],
};
const card: Option = {
  hold, optionId: 'one', sessionId: '4', eventName: 'Starlight', startTime: '2026-12-12T11:30:00Z',
  timezone: 'Asia/Shanghai', seatIds: ['7'], labels: ['A1'], totalAmountMinor: '12000', currency: 'CNY',
};
const order = { ...hold, id: '5', holdId: hold.id, totalAmountMinor: '12000', currency: 'CNY', status: 'PENDING_PAYMENT' };
const reply = { reply: 'Buy now', steps: ['hold_seats', 'purchase'], cards: [card] };
const chat = { conversationId: crypto.randomUUID(), language: 'en' as const, message: 'Hold one seat' };
const grant = { user: { id: '1' }, accessToken: crypto.randomUUID() };

async function signedIn(respond: (path: string, options: RequestInit) => Response) {
  const api = new ApiClient('/api/v1', async (input, options = {}) => {
    const path = String(input);
    if (path.endsWith('/csrf')) return Response.json({ headerName: 'X-XSRF-TOKEN', token: 'masked' });
    if (path.endsWith('/login')) return Response.json(grant);
    return respond(path, options);
  });
  await api.login('visitor@synthetic.invalid', crypto.randomUUID());
  return api;
}

test('chat sends only the request and access header to the local service, never performs checkout', async () => {
  const calls: string[] = [];
  const api = await signedIn((path, options) => {
    calls.push(path);
    assert.equal(options.credentials, 'omit');
    assert.equal(options.redirect, 'error');
    assert.ok(new Headers(options.headers).get('Authorization')?.endsWith(grant.accessToken));
    assert.deepEqual(JSON.parse(String(options.body)), chat);
    return Response.json(reply);
  });
  assert.deepEqual(readReply(await api.chat('1', chat)), reply);
  await assert.rejects(api.chat('2', chat), ApiError);
  assert.deepEqual(calls, ['/agent/chat']);
});

test('refresh never replays a conversation as another user', async () => {
  const calls: string[] = [];
  const api = await signedIn(path => {
    calls.push(path);
    return path.endsWith('/refresh') ? Response.json({ ...grant, user: { id: '2' } }) : new Response(null, { status: 401 });
  });
  await assert.rejects(api.chat('1', chat), ApiError);
  assert.deepEqual(calls, ['/agent/chat', '/api/v1/auth/refresh']);
});

test('streaming chat reports live steps after refresh and decodes split UTF-8 and JSON lines', async () => {
  const headers = { 'Content-Type': 'application/x-ndjson; charset=utf-8' };
  const encoder = new TextEncoder();
  let calls = 0;
  let controller: ReadableStreamDefaultController<Uint8Array>;
  const stream = new ReadableStream<Uint8Array>({ start(c) { controller = c; } });
  const api = await signedIn((path, options) => {
    if (path.endsWith('/refresh')) return Response.json(grant);
    assert.equal(new Headers(options.headers).get('Accept'), 'application/x-ndjson');
    assert.deepEqual(JSON.parse(String(options.body)), chat);
    if (++calls === 1) return new Response(null, { status: 401 });
    return new Response(stream, { headers });
  });
  const steps: string[] = [];
  const first = Promise.withResolvers<void>();
  const result = api.chat('1', chat, name => { steps.push(name); first.resolve(); });
  controller!.enqueue(encoder.encode('{"step":"search_'));
  controller!.enqueue(encoder.encode('events"}\r\n'));
  await first.promise;
  assert.deepEqual(steps, ['search_events']);
  const answer = { ...reply, reply: '已预留' };
  const bytes = encoder.encode('{"step":"hold_seats"}\n' + JSON.stringify({ result: answer }));
  const split = bytes.findIndex(byte => byte >= 128) + 1;
  controller!.enqueue(bytes.slice(0, split));
  controller!.enqueue(bytes.slice(split));
  controller!.close();
  assert.deepEqual(await result, answer);
  assert.deepEqual(steps, ['search_events', 'hold_seats']);
  assert.equal(calls, 2);
});

test('an error or interruption never counts as a completed booking reply', async () => {
  for (const tail of ['', '{"error":true}\n', '{"result":']) {
    const api = await signedIn(() => new Response('{"step":"hold_seats"}\n' + tail, {
      headers: { 'Content-Type': 'application/x-ndjson' },
    }));
    const steps: string[] = [];
    await assert.rejects(api.chat('1', chat, name => steps.push(name)));
    assert.deepEqual(steps, ['hold_seats']);
  }
});

test('reject malformed identifiers, incorrect totals, invalid timezones and substituted seats', () => {
  for (const replacement of [
    { hold: { ...hold, id: '../orders' } }, { seatIds: ['8'] }, { timezone: 'invalid' },
    { totalAmountMinor: '11999' }, { totalAmountMinor: 12000 }, { sessionId: '2' },
  ]) assert.throws(() => readReply({ ...reply, cards: [{ ...card, ...replacement }] }));
});

test('a changed hold prevents order creation and a changed order prevents payment', async () => {
  for (const changedHold of [true, false]) {
    const writes: string[] = [];
    const api = await signedIn((path, options) => {
      if (options.method === 'POST') { writes.push(path); return Response.json({ ...order, totalAmountMinor: '12100' }); }
      return Response.json(changedHold ? { ...hold, sessionId: '5' } : hold);
    });
    await assert.rejects(confirmPurchase(api, '1', card), ApiError);
    assert.deepEqual(writes, changedHold ? [] : ['/api/v1/orders']);
  }
});

test('unknown order and payment responses reuse the hold and payment key on explicit retry', async () => {
  const keys: string[] = [], bodies: string[] = [];
  const api = await signedIn((path, options) => {
    if (path.endsWith('/' + hold.id)) return Response.json(hold);
    if (path === '/api/v1/orders') {
      bodies.push(String(options.body));
      return bodies.length === 1 ? new Response('malformed', { status: 201 }) : Response.json(order);
    }
    assert.equal(path, '/api/v1/payments/5/confirm');
    keys.push(new Headers(options.headers).get('Idempotency-Key')!);
    if (keys.length === 1) throw new Error('Connection closed');
    return Response.json({ orderId: order.id, amountMinor: order.totalAmountMinor, currency: 'CNY', status: 'SUCCEEDED' });
  });
  await assert.rejects(confirmPurchase(api, '1', card), ApiError);
  await assert.rejects(confirmPurchase(api, '1', card), ApiError);
  await confirmPurchase(api, '1', card);
  assert.deepEqual(bodies, Array(3).fill(JSON.stringify({ holdId: hold.id })));
  assert.ok(keys[0]); assert.deepEqual(keys, [keys[0], keys[0]]);
});
