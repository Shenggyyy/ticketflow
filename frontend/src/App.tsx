import { useEffect, useRef, useState } from 'react';
import { ApiClient, ApiError } from './api.ts';
import { holdOperation, money, remainingSeconds, sessionTime } from './format.ts';
import type { Account, Attempt, Event, Hold, Order, Seat, Session, Ticket, TicketDetail } from './types.ts';
import './style.css';

const api = new ApiClient(import.meta.env.VITE_API_BASE_URL ?? '/api/v1');
type Route = 'events' | 'orders' | 'tickets' | 'account';
const routeFromHash = (): Route => ['orders', 'tickets', 'account'].includes(location.hash.slice(1)) ? location.hash.slice(1) as Route : 'events';

export default function App() {
  const [route, setRoute] = useState<Route>(routeFromHash);
  const [user, setUser] = useState<Account | null>(null);
  const identity = useRef<string | null>(null);
  const [events, setEvents] = useState<Event[]>([]), [event, setEvent] = useState<Event | null>(null);
  const [sessions, setSessions] = useState<Session[]>([]), [session, setSession] = useState<Session | null>(null);
  const [seats, setSeats] = useState<Seat[]>([]), [selected, setSelected] = useState<string[]>([]);
  const [hold, setHold] = useState<Hold | null>(null), [order, setOrder] = useState<Order | null>(null);
  const [orders, setOrders] = useState<Order[]>([]), [tickets, setTickets] = useState<Ticket[]>([]);
  const [detail, setDetail] = useState<TicketDetail | null>(null), [qr, setQr] = useState<string | null>(null);
  const [pendingHold, setPendingHold] = useState<{ sessionId: string; seatIds: string[] } | null>(null);
  const [receivedAt, setReceivedAt] = useState(0), [now, setNow] = useState(Date.now());
  const [busy, setBusy] = useState(false), [error, setError] = useState(''), [notice, setNotice] = useState('');
  const [catalogLoading, setCatalogLoading] = useState(true), [privateLoading, setPrivateLoading] = useState(false);
  const busyRef = useRef(false);
  const [register, setRegister] = useState(false), [email, setEmail] = useState(''), [password, setPassword] = useState(''), [name, setName] = useState('');
  const navigate = (next: Route) => { location.hash = next; setRoute(next); };
  async function run(task: () => Promise<void>) {
    if (busyRef.current) return;
    busyRef.current = true; setBusy(true); setError(''); setNotice('');
    try { await task(); }
    catch (failure) { setError(failure instanceof ApiError ? `${failure.message}${failure.requestId ? ' · Request ' + failure.requestId : ''}` : 'Request could not be completed. Please retry.'); }
    finally { busyRef.current = false; setBusy(false); }
  }
  useEffect(() => {
    const changed = () => setRoute(routeFromHash()); window.addEventListener('hashchange', changed);
    api.onSession(account => {
      if (identity.current !== (account?.id ?? null)) {
        setHold(null); setOrder(null); setOrders([]); setTickets([]); setDetail(null); setQr(null); setPendingHold(null); setSelected([]);
      }
      identity.current = account?.id ?? null; setUser(account);
    });
    api.get<Event[]>('/events', false).then(setEvents).catch(() => setError('Catalog unavailable. Please reload.')).finally(() => setCatalogLoading(false));
    api.refresh().catch(failure => { if (!(failure instanceof ApiError && [401, 403].includes(failure.status))) setError('Session recovery unavailable. You can still browse events.'); });
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => { window.removeEventListener('hashchange', changed); clearInterval(timer); api.onSession(() => {}); };
  }, []);
  useEffect(() => {
    if (!user || !['orders', 'tickets'].includes(route)) return;
    const actor = user.id; let alive = true; setPrivateLoading(true);
    const finished = () => { if (alive) setPrivateLoading(false); };
    if (route === 'orders') api.get<Order[]>('/me/orders').then(value => { if (alive && identity.current === actor) setOrders(value); }).catch(() => { if (alive) setError('Orders unavailable. Please retry.'); }).finally(finished);
    else api.get<Ticket[]>('/me/tickets').then(value => { if (alive && identity.current === actor) setTickets(value); }).catch(() => { if (alive) setError('Tickets unavailable. Please retry.'); }).finally(finished);
    return () => { alive = false; };
  }, [route, user?.id]);
  useEffect(() => () => { if (qr) URL.revokeObjectURL(qr); }, [qr]);
  const seconds = hold ? remainingSeconds(hold.expiresAt, hold.serverTime, receivedAt, now) : 0;
  const activeHold = hold?.status === 'ACTIVE' && seconds > 0;
  async function pickEvent(chosen: Event) {
    setEvent(chosen); setSession(null); setSeats([]); setSelected([]);
    setSessions(await api.get<Session[]>(`/events/${chosen.id}/sessions`, false));
  }
  async function pickSession(chosen: Session) {
    setSession(chosen); setSelected([]); setSeats(await api.get<Seat[]>(`/sessions/${chosen.id}/seats`, false));
  }
  async function reloadSeats() { if (session) setSeats(await api.get<Seat[]>(`/sessions/${session.id}/seats`, false)); }
  async function createHold() {
    if (!user) { navigate('account'); return; }
    const request = pendingHold ?? (session ? { sessionId: session.id, seatIds: selected } : null);
    if (!request || request.seatIds.length < 1) return;
    const actor = identity.current, operation = holdOperation(request.sessionId, request.seatIds); setPendingHold(request);
    try {
      const result = await api.write<Hold>('/holds', request, api.key(operation));
      if (identity.current !== actor) return;
      setHold(result); setOrder(null); setReceivedAt(Date.now()); setPendingHold(null); setSelected([]); api.forgetKey(operation);
      setNotice('All selected seats are held. The server deadline is unchanged.'); await reloadSeats();
    } catch (failure) {
      if (failure instanceof ApiError && failure.status >= 400 && failure.status < 500) {
        setPendingHold(null); api.forgetKey(operation);
        if (failure.status === 409) { setSelected([]); await reloadSeats(); }
      }
      throw failure;
    }
  }
  async function createOrder() {
    if (!hold) return; const actor = identity.current;
    const result = await api.write<Order>('/orders', { holdId: hold.id });
    if (identity.current === actor) { setOrder(result); setNotice('Order created from server prices. This does not extend the hold.'); }
  }
  async function pay(outcome: 'confirm' | 'fail') {
    if (!order) return; const actor = identity.current, operation = `payment:${order.id}:${outcome}`;
    const attempt = await api.write<Attempt>(`/payments/${order.id}/${outcome}`, undefined, api.key(operation));
    if (identity.current !== actor) return;
    api.forgetKey(operation); setOrder(await api.get<Order>(`/orders/${order.id}`));
    if (hold) { setHold(await api.get<Hold>(`/holds/${hold.id}`)); setReceivedAt(Date.now()); }
    setNotice(attempt.status === 'SUCCEEDED' ? 'Simulated payment succeeded. Your tickets are ready.' : 'Simulated payment failed. You may retry before the original deadline.'); await reloadSeats();
  }
  async function cancel() {
    if (!hold) return;
    await api.write<void>(`/holds/${hold.id}`, undefined, undefined, 'DELETE');
    setHold(await api.get<Hold>(`/holds/${hold.id}`)); if (order) setOrder(await api.get<Order>(`/orders/${order.id}`));
    setPendingHold(null); setNotice('The unpaid hold and order were cancelled together.'); await reloadSeats();
  }
  async function resume(candidate: Order) {
    const actor = identity.current; const current = await api.get<Order>(`/orders/${candidate.id}`);
    const value = await api.get<Hold>(`/holds/${current.holdId}`);
    if (identity.current !== actor) return;
    setOrder(current); setHold(value); setReceivedAt(Date.now()); navigate('events');
  }
  async function showTicket(ticket: Ticket) {
    const actor = identity.current; const value = await api.get<TicketDetail>(`/tickets/${ticket.id}`);
    const image = await api.blob(`/tickets/${ticket.id}/qr`);
    if (identity.current === actor) { setDetail(value); setQr(URL.createObjectURL(image)); }
  }
  return <>
    <header className="topbar"><a className="brand" href="#events"><span className="brand-mark">T</span> TicketFlow</a>
      <nav aria-label="Main navigation"><a href="#events" aria-current={route === 'events' ? 'page' : undefined}>Explore</a><a href="#orders" aria-current={route === 'orders' ? 'page' : undefined}>My orders</a><a href="#tickets" aria-current={route === 'tickets' ? 'page' : undefined}>My tickets</a></nav>
      <a className="account-link" href="#account">{user ? user.displayName : 'Sign in'}</a>
    </header>
    <main className="shell">
      <div className="demo-label"><span className="status-dot" /> V1 demo · Synthetic events · Simulated payments</div>
      {error && <div role="alert" className="message error">{error}<button onClick={() => setError('')} aria-label="Dismiss error">×</button></div>}
      {notice && <div role="status" className="message success">{notice}</div>}
      {route === 'account' && <section className="account-panel panel"><p className="eyebrow">YOUR TICKETFLOW ACCOUNT</p><h1>{user ? 'Welcome, ' + user.displayName : register ? 'Make room for your next night out.' : 'Good to see you.'}</h1>
        {user ? <><p>{user.email} · {user.role}</p><p>You are signed in. Your orders and tickets are available from the navigation above.</p><button disabled={busy} onClick={() => void run(async () => { await api.logout(); setNotice('Signed out.'); })}>Sign out</button></> :
          <form onSubmit={e => { e.preventDefault(); void run(async () => { if (register) await api.register(email, password, name); else await api.login(email, password); setPassword(''); navigate('events'); }); }}>
            {register && <label>Display name<input value={name} onChange={e => setName(e.target.value)} required maxLength={80} autoComplete="name" /></label>}
            <label>Email<input type="email" value={email} onChange={e => setEmail(e.target.value)} required maxLength={254} autoComplete="email" /></label>
            <label>Password<input type="password" value={password} onChange={e => setPassword(e.target.value)} required minLength={register ? 12 : 1} maxLength={128} autoComplete={register ? 'new-password' : 'current-password'} /></label>
            <button className="primary" disabled={busy} type="submit">{busy ? 'Please wait…' : register ? 'Create account' : 'Sign in'}</button>
            <button className="text-button" type="button" onClick={() => setRegister(!register)}>{register ? 'Already registered? Sign in' : 'New here? Create an account'}</button>
          </form>}
      </section>}
      {route === 'events' && <>
        <section className="hero"><div><p className="eyebrow">FIND YOUR NEXT MOMENT</p><h1>A great night starts<br />with the right seat.</h1><p>Browse upcoming events. Choose your group.<br />One clear, server-confirmed booking.</p></div><div className="hero-art" aria-hidden="true"><span className="ticket-stub"><small>TICKETFLOW</small><strong>YOUR<br />NEXT<br />MOMENT</strong><span>ROW A · SEAT 01</span></span><span className="art-circle" /></div></section>
        {hold && <section className="checkout panel" aria-label="Current booking"><div><p className="eyebrow">YOUR BOOKING · SESSION {hold.sessionId}</p><h2>{order ? 'Order ' + order.id : 'Hold ' + hold.id}</h2><p className="booking-state">{order?.status ?? hold.status} · <span aria-label="Hold countdown">{Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}</span></p><small>Countdown is a hint. The server decides eligibility; creating an order never extends the deadline.</small></div>
          <div className="checkout-actions">{order && <strong>{money(order.totalAmountMinor, order.currency)}</strong>}
            {!order && <button className="primary" disabled={busy || !activeHold} onClick={() => void run(createOrder)}>Create order</button>}
            {order?.status === 'PENDING_PAYMENT' && <><button className="primary" disabled={busy || !activeHold} onClick={() => void run(() => pay('confirm'))}>Simulate success</button><button disabled={busy || !activeHold} onClick={() => void run(() => pay('fail'))}>Simulate failure</button></>}
            {hold.status === 'ACTIVE' && <button disabled={busy} onClick={() => void run(cancel)}>Cancel booking</button>}
            {order && <button disabled={busy} onClick={() => void run(async () => { setOrder(await api.get<Order>(`/orders/${order.id}`)); setHold(await api.get<Hold>(`/holds/${hold.id}`)); setReceivedAt(Date.now()); })}>Refresh order status</button>}
            {order?.status === 'PAID' && <button className="primary" onClick={() => navigate('tickets')}>View my tickets</button>}
          </div></section>}
        <div className="section-heading"><div><p className="eyebrow">ON THE CALENDAR</p><h2>Explore events</h2></div><span>{events.length} events shown</span></div>
        {catalogLoading ? <div className="empty panel" aria-live="polite">Loading events…</div> : events.length === 0 ? <div className="empty panel"><h3>No published events yet.</h3><p>An administrator can create and publish synthetic events using the documented API demo.</p></div> :
          <div className="event-grid">{events.map((item, index) => <button key={item.id} className={'event-card tone-' + index % 3} disabled={busy || !!pendingHold} onClick={() => void run(() => pickEvent(item))}><div className="event-art"><span>{item.category}</span><strong>{String(index + 1).padStart(2, '0')}</strong><i aria-hidden="true">↗</i></div><div className="event-copy"><h3>{item.name}</h3><p>{item.description.slice(0, 100)}</p><span>Choose a session →</span></div></button>)}</div>}
        {event && <section className="session-panel panel"><p className="eyebrow">{event.category}</p><h2>{event.name}</h2><p>{event.description}</p><div className="session-list">{sessions.map(item => <button key={item.id} disabled={busy || !!pendingHold} className={session?.id === item.id ? 'selected-session' : ''} onClick={() => void run(() => pickSession(item))}><strong>{sessionTime(item.startTime, item.timezone)}</strong><span>Sales {sessionTime(item.salesStartTime, item.timezone)} — {sessionTime(item.salesEndTime, item.timezone)}</span></button>)}</div></section>}
        {session && <section className="panel seat-panel"><div className="section-heading"><div><p className="eyebrow">CHOOSE 1–4 SEATS</p><h2>Make it a group.</h2></div><button disabled={busy} onClick={() => void run(reloadSeats)}>Refresh seats</button></div>
          <div className="seat-legend"><span>○ Available</span><span>● Selected</span><span>● Held / sold</span></div><div className="stage">STAGE</div>
          <SeatMap seats={seats} selected={selected} disabled={busy || !!pendingHold || !!activeHold} toggle={id => setSelected(value => value.includes(id) ? value.filter(item => item !== id) : value.length < 4 ? [...value, id] : value)} />
          <div className="seat-summary"><span>{selected.length} selected · {money(seats.filter(s => selected.includes(s.id)).reduce((total, s) => total + BigInt(s.amountMinor), 0n).toString())}</span><button className="primary" disabled={busy || !!activeHold || (!pendingHold && selected.length === 0)} onClick={() => void run(createHold)}>{busy ? 'Please wait…' : pendingHold ? 'Retry hold request' : user ? 'Hold selected seats' : 'Sign in to hold seats'}</button></div>
        </section>}
      </>}
      {['orders', 'tickets'].includes(route) && <><div className="section-heading"><div><p className="eyebrow">YOUR TICKETFLOW</p><h1>{route === 'orders' ? 'My orders' : 'My tickets'}</h1></div></div>
        {!user ? <div className="empty panel"><h3>Sign in to see your bookings.</h3><button className="primary" onClick={() => navigate('account')}>Sign in</button></div> : privateLoading ? <div className="empty panel" aria-live="polite">Loading your bookings…</div> : route === 'orders' ?
          orders.length === 0 ? <div className="empty panel">No orders yet. Find an event to get started.</div> : <div className="list-grid">{orders.map(item => <article className="panel" key={item.id}><p className="eyebrow">ORDER {item.id} · SESSION {item.sessionId}</p><h2>{money(item.totalAmountMinor, item.currency)}</h2><p>{item.status}</p><p>{item.items.map(seat => `${seat.sectionName} ${seat.rowLabel}${seat.seatNumber}`).join(' · ')}</p><button disabled={busy} onClick={() => void run(() => resume(item))}>{item.status === 'PENDING_PAYMENT' ? 'Continue booking' : 'View booking'}</button></article>)}</div> :
          tickets.length === 0 ? <div className="empty panel">No tickets yet. Tickets appear after a successful simulated payment.</div> : <div className="list-grid">{tickets.map(item => <article className="panel ticket-card" key={item.id}><p className="eyebrow">{item.status} · TICKET {item.id}</p><h2>{item.eventName}</h2><p>{sessionTime(item.startTime, item.timezone)}</p><p>{item.venueName} · {item.sectionName} · {item.rowLabel}{item.seatNumber}</p><p>{money(item.unitAmountMinor, item.currency)}</p><button disabled={busy || item.status !== 'ISSUED'} onClick={() => void run(() => showTicket(item))}>Show ticket</button></article>)}</div>}
      </>}
      {detail && user && <section className="panel ticket-detail" aria-label="Ticket credential"><button className="close" onClick={() => { setDetail(null); setQr(null); }} aria-label="Close ticket">×</button><div><p className="eyebrow">OWNER-ONLY CREDENTIAL</p><h2>{detail.ticket.eventName}</h2><p>{detail.ticket.sectionName} · {detail.ticket.rowLabel}{detail.ticket.seatNumber}</p><code>{detail.ticketCode}</code><p className="muted">This QR carries a credential. It is not a redemption or replay-prevention service.</p></div>{qr && <img src={qr} width="256" height="256" alt="Ticket credential QR" />}</section>}
    </main><footer>TicketFlow · V1 demonstration<span>Authoritative inventory. Server prices. Simulated payment only.</span></footer>
  </>;
}

function SeatMap({ seats, selected, disabled, toggle }: { seats: Seat[]; selected: string[]; disabled: boolean; toggle: (id: string) => void }) {
  const xs = seats.map(s => s.xCoordinate), ys = seats.map(s => s.yCoordinate);
  const minX = Math.min(...xs), maxX = Math.max(...xs), minY = Math.min(...ys), maxY = Math.max(...ys);
  return <div className="seat-map" aria-label="Seat map">{seats.map(seat => <button key={seat.id} data-seat-id={seat.id}
    aria-label={`${seat.sectionName} ${seat.rowLabel}${seat.seatNumber} ${seat.status}`} aria-pressed={selected.includes(seat.id)}
    title={`${seat.sectionName} ${seat.rowLabel}${seat.seatNumber} · ${money(seat.amountMinor, seat.currency)}`}
    className={`seat ${seat.status.toLowerCase()} ${selected.includes(seat.id) ? 'chosen' : ''}`}
    style={{ left: `${maxX === minX ? 50 : 5 + 90 * (seat.xCoordinate - minX) / (maxX - minX)}%`, top: `${maxY === minY ? 50 : 10 + 80 * (seat.yCoordinate - minY) / (maxY - minY)}%` }}
    disabled={disabled || seat.status !== 'AVAILABLE' || selected.length === 4 && !selected.includes(seat.id)} onClick={() => toggle(seat.id)}>{seat.rowLabel}{seat.seatNumber}</button>)}</div>;
}
