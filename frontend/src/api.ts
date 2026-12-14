import type { AccessGrant, Account } from './types.ts';

export class ApiError extends Error {
  status: number;
  code: string;
  requestId: string;
  retryAfter?: number;
  constructor(status: number, code: string, message: string, requestId = '', retryAfter?: number) {
    super(message); this.status = status; this.code = code; this.requestId = requestId; this.retryAfter = retryAfter;
  }
}

async function readChatStream(body: NonNullable<Response['body']>, onStep: (step: string) => void) {
  const reader = body.getReader(), decoder = new TextDecoder('utf-8', { fatal: true });
  let pending = '';
  try {
    while (true) {
      const { value, done } = await reader.read();
      const lines = (pending + decoder.decode(value, { stream: !done })).split('\n');
      pending = done ? '' : lines.pop()!;
      for (const line of lines) {
        if (!line.trim()) continue;
        const frame = JSON.parse(line);
        if (frame?.error) throw new Error('Chat interrupted');
        if (frame?.result) return frame.result;
        if (typeof frame?.step !== 'string') throw new Error('Unexpected progress frame');
        onStep(frame.step);
      }
      if (done || pending.length > 262144) throw new Error('Missing chat result');
    }
  } finally {
    void reader.cancel().catch(() => {});
    reader.releaseLock();
  }
}

/** Access tokens, replay keys and refresh coordination stay in this tab's memory. */
export class ApiClient {
  private token: string | null = null;
  private actor: string | null = null;
  private refreshFlight: Promise<Account> | null = null;
  private sessionListener: (account: Account | null) => void = () => {};
  private keys = new Map<string, string>();
  private base: string;
  private transport: typeof fetch;
  constructor(base: string, transport: typeof fetch = fetch.bind(globalThis)) {
    if (!(base.startsWith('/') && !base.startsWith('//')) && !/^https?:\/\//.test(base)) throw new Error('Invalid API base URL');
    this.base = base.replace(/\/$/, ''); this.transport = transport;
  }
  onSession(listener: (account: Account | null) => void) { this.sessionListener = listener; }
  key(operation: string) {
    let key = this.keys.get(operation);
    if (!key) { key = crypto.randomUUID(); this.keys.set(operation, key); }
    return key;
  }
  forgetKey(operation: string) { this.keys.delete(operation); }
  private clearSession() { this.actor = null; this.token = null; this.keys.clear(); this.sessionListener(null); }
  private accept(grant: AccessGrant) {
    if (grant.user.id !== this.actor) this.keys.clear();
    this.actor = grant.user.id; this.token = grant.accessToken; this.sessionListener(grant.user); return grant.user;
  }
  requireUser(id: string) {
    if (this.actor !== id || !this.token) throw new ApiError(401, 'UNAUTHENTICATED', 'Session changed');
  }
  private async error(response: Response): Promise<never> {
    let body: { code?: unknown; requestId?: unknown } = {};
    try { const value = await response.json(); if (value && typeof value === 'object') body = value; } catch { /* A proxy may return a non-JSON error. */ }
    const retry = response.headers.get('Retry-After');
    const delay = response.status === 429 && retry && /^\d{1,5}$/.test(retry) ? Number(retry) : undefined;
    const id = typeof body.requestId === 'string' ? body.requestId : response.headers.get('X-Request-ID') ?? '';
    throw new ApiError(response.status, typeof body.code === 'string' ? body.code : 'HTTP_ERROR', 'Request could not be completed', /^[A-Za-z0-9_-]{1,64}$/.test(id) ? id : '', delay);
  }
  private async send(path: string, options: RequestInit): Promise<Response> {
    try { return await this.transport(this.base + path, { ...options, credentials: 'include', cache: 'no-store' }); }
    catch { throw new ApiError(0, 'NETWORK_UNCONFIRMED', 'The response was not received. Retry to reuse the same request key.'); }
  }
  private async auth<T>(path: string, body?: object): Promise<T> {
    const csrf = await this.send('/auth/csrf', {});
    if (!csrf.ok) return this.error(csrf);
    const token: { token: string; headerName: string } = await csrf.json();
    const response = await this.send(path, { method: 'POST', headers: { 'Content-Type': 'application/json', [token.headerName]: token.token }, ...(body ? { body: JSON.stringify(body) } : {}) });
    if (!response.ok) return this.error(response);
    return response.status === 204 ? undefined as T : response.json();
  }
  async login(email: string, password: string) { return this.accept(await this.auth<AccessGrant>('/auth/login', { email, password })); }
  async register(email: string, password: string, displayName: string) {
    await this.auth<Account>('/auth/register', { email, password, displayName }); return this.login(email, password);
  }
  refresh(): Promise<Account> {
    if (!this.refreshFlight) {
      this.refreshFlight = this.auth<AccessGrant>('/auth/refresh').then(grant => this.accept(grant)).catch(error => { this.clearSession(); throw error; }).finally(() => { this.refreshFlight = null; });
    }
    return this.refreshFlight;
  }
  async logout() { try { await this.auth<void>('/auth/logout'); } finally { this.clearSession(); } }
  private headers(authenticated: boolean, initial?: HeadersInit) {
    const headers = new Headers(initial);
    if (authenticated && this.token) headers.set('Authorization', 'Bearer ' + this.token);
    return headers;
  }
  async chat(
    actor: string, body: { conversationId: string; language: 'en' | 'zh' } &
      ({ message: string } | { action: 'hold'; optionId: string }),
    onStep?: (step: string) => void, signal?: AbortSignal, retry = true,
  ): Promise<unknown> {
    this.requireUser(actor);
    const timeout = AbortSignal.timeout(65_000);
    const response = await this.transport('/agent/chat', {
      method: 'POST', credentials: 'omit', redirect: 'error', cache: 'no-store',
      headers: this.headers(true, { 'Content-Type': 'application/json', Accept: 'application/x-ndjson' }),
      body: JSON.stringify(body), signal: signal ? AbortSignal.any([signal, timeout]) : timeout,
    });
    this.requireUser(actor);
    if (retry && response.status === 401) {
      await this.refresh();
      return this.chat(actor, body, onStep, signal, false);
    }
    if (!response.ok) return this.error(response);
    const result = response.body && response.headers.get('Content-Type')?.startsWith('application/x-ndjson')
      ? await readChatStream(response.body, step => { this.requireUser(actor); onStep?.(step); })
      : await response.json();
    this.requireUser(actor);
    return result;
  }
  private async response(path: string, options: RequestInit, authenticated: boolean, retry = true): Promise<Response> {
    const actor = this.actor, headers = this.headers(authenticated, options.headers);
    const response = await this.send(path, { ...options, headers });
    if (response.status === 401 && authenticated && retry) {
      if (actor) this.requireUser(actor);
      await this.refresh();
      if (actor) this.requireUser(actor);
      return this.response(path, options, true, false);
    }
    if (!response.ok) return this.error(response);
    return response;
  }
  async get<T>(path: string, authenticated = true): Promise<T> { return (await this.response(path, {}, authenticated)).json(); }
  async write<T>(path: string, body?: object, key?: string, method = 'POST'): Promise<T> {
    return this.writeJson(path, body ? JSON.stringify(body) : undefined, key, method);
  }
  async writeJson<T>(path: string, body?: string, key?: string, method = 'POST'): Promise<T> {
    const headers: Record<string, string> = { 'Content-Type': 'application/json' }; if (key) headers['Idempotency-Key'] = key;
    const response = await this.response(path, { method, headers, ...(body ? { body } : {}) }, true);
    if (response.status === 204) return undefined as T;
    try { return await response.json(); }
    catch { throw new ApiError(0, 'NETWORK_UNCONFIRMED', 'The write response could not be read; the outcome is unconfirmed.'); }
  }
  async blob(path: string) { return (await this.response(path, {}, true)).blob(); }
}
