import { useEffect, useRef, useState } from 'react';
import { ApiClient, ApiError } from './api.ts';
import { holdOperation, remainingSeconds } from './format.ts';
import { useI18n } from './i18n-react.tsx';
import { errorText, type ErrorInfo, type TranslationKey } from './i18n.ts';
import type { Account, Attempt, Event, Hold, Order, Seat, Session, Ticket, TicketDetail } from './types.ts';
import { loadPreviews, sortEvents, sortSessions, type EventPreview } from './catalog.ts';
import { CredentialPanel, Empty, Icon, Poster, Steps } from './ui.tsx';
import { SessionOption } from './SessionOption.tsx';
import { demoVenue } from './demo-copy.ts';
import './style.css';
import { AdminWorkspace } from './AdminWorkspace.tsx';
import { ApiReference } from './ApiReference.tsx';
import { BookingAssistant } from './BookingAssistant.tsx';

const api = new ApiClient(import.meta.env.VITE_API_BASE_URL ?? '/api/v1');
type Route = 'events' | 'orders' | 'tickets' | 'account' | 'admin' | 'api';
const routeFromHash = (): Route => ['orders', 'tickets', 'account', 'admin', 'api'].includes(location.hash.slice(1)) ? location.hash.slice(1) as Route : 'events';
const describeError = (failure: unknown): ErrorInfo => failure instanceof ApiError ? { code: failure.code, requestId: failure.requestId, retryAfter: failure.retryAfter } : { code: 'UNKNOWN_ERROR' };

export default function App() {
  const { language, setLanguage, t, money, sessionTime, status, category, eventCopy, ticketEventName } = useI18n();
  const [route, setRoute] = useState<Route>(routeFromHash);
  const [user, setUser] = useState<Account | null>(null);
  const identity = useRef<string | null>(null);
  const [events, setEvents] = useState<Event[]>([]), [event, setEvent] = useState<Event | null>(null);
  const [previews, setPreviews] = useState<Record<string, EventPreview>>({});
  const [eventPage, setEventPage] = useState(0), [privatePage, setPrivatePage] = useState(0);
  const [moreEvents, setMoreEvents] = useState(false), [morePrivate, setMorePrivate] = useState(false);
  const [search, setSearch] = useState(''), [filter, setFilter] = useState('');
  const knownSeats = useRef(new Map<string, Seat>());
  const backToEvents = useRef<HTMLButtonElement>(null);
  const ticketTrigger = useRef<HTMLButtonElement | null>(null);
  const [sessions, setSessions] = useState<Session[]>([]), [session, setSession] = useState<Session | null>(null);
  const [seats, setSeats] = useState<Seat[]>([]), [selected, setSelected] = useState<string[]>([]);
  const [hold, setHold] = useState<Hold | null>(null), [order, setOrder] = useState<Order | null>(null);
  const [orders, setOrders] = useState<Order[]>([]), [tickets, setTickets] = useState<Ticket[]>([]);
  const [detail, setDetail] = useState<TicketDetail | null>(null), [qr, setQr] = useState<string | null>(null);
  const [pendingHold, setPendingHold] = useState<{ sessionId: string; seatIds: string[] } | null>(null);
  const [receivedAt, setReceivedAt] = useState(0), [now, setNow] = useState(Date.now());
  const [busy, setBusy] = useState(false), [error, setError] = useState<ErrorInfo | null>(null), [notice, setNotice] = useState<TranslationKey | ''>('');
  const [catalogLoading, setCatalogLoading] = useState(true), [privateLoading, setPrivateLoading] = useState(false);
  const busyRef = useRef(false);
  const [register, setRegister] = useState(false), [email, setEmail] = useState(''), [password, setPassword] = useState(''), [name, setName] = useState('');
  const navigate = (next: Route) => { location.hash = next; setRoute(next); };
  async function run(task: () => Promise<void>) {
    if (busyRef.current) return;
    busyRef.current = true; setBusy(true); setError(null); setNotice('');
    try { await task(); }
    catch (failure) { setError(describeError(failure)); }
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
    api.get<Event[]>('/events', false).then(value => { setEvents(value); setMoreEvents(value.length === 20); }).catch(failure => setError(describeError(failure))).finally(() => setCatalogLoading(false));
    api.refresh().catch(failure => { if (!(failure instanceof ApiError && [401, 403].includes(failure.status))) setError(describeError(failure)); });
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => { window.removeEventListener('hashchange', changed); clearInterval(timer); api.onSession(() => {}); };
  }, []);
  useEffect(() => {
    if (!user || !['orders', 'tickets'].includes(route)) return;
    const actor = user.id; let alive = true; setPrivateLoading(true); setPrivatePage(0); setMorePrivate(false);
    const finished = () => { if (alive) setPrivateLoading(false); };
    if (route === 'orders') api.get<Order[]>('/me/orders').then(value => { if (alive && identity.current === actor) { setOrders(value); setMorePrivate(value.length === 20); } }).catch(failure => { if (alive) setError(describeError(failure)); }).finally(finished);
    else api.get<Ticket[]>('/me/tickets').then(value => { if (alive && identity.current === actor) { setTickets(value); setMorePrivate(value.length === 20); } }).catch(failure => { if (alive) setError(describeError(failure)); }).finally(finished);
    return () => { alive = false; };
  }, [route, user?.id]);
  useEffect(() => () => { if (qr) URL.revokeObjectURL(qr); }, [qr]);
  useEffect(() => {
    let alive = true;
    void loadPreviews(events, path => api.get(path, false), (id, value) => setPreviews(current => ({ ...current, [id]: value })), () => alive);
    return () => { alive = false; };
  }, [events]);
  useEffect(() => {
    const back = backToEvents.current;
    if (!back) return;
    back.focus({ preventScroll: true });
    if (back.getBoundingClientRect().top < 0) back.scrollIntoView({ block: 'start' });
  }, [event?.id]);
  const seconds = hold ? remainingSeconds(hold.expiresAt, hold.serverTime, receivedAt, now) : 0;
  async function loadMore() {
    const target = route, actor = identity.current, next = (target === 'events' ? eventPage : privatePage) + 1;
    const path = target === 'events' ? '/events' : target === 'orders' ? '/me/orders' : '/me/tickets';
    const values = await api.get<(Event | Order | Ticket)[]>(`${path}?page=${next}&size=20`, target !== 'events');
    if (routeFromHash() !== target || target !== 'events' && identity.current !== actor) return;
    if (target === 'events') { setEvents(all => [...all, ...(values as Event[]).filter(v => !all.some(s => s.id === v.id))]); setEventPage(next); setMoreEvents(values.length === 20); }
    else { if (target === 'orders') setOrders(all => [...all, ...(values as Order[]).filter(v => !all.some(s => s.id === v.id))]); else setTickets(all => [...all, ...(values as Ticket[]).filter(v => !all.some(s => s.id === v.id))]); setPrivatePage(next); setMorePrivate(values.length === 20); }
  }
  const activeHold = hold?.status === 'ACTIVE' && seconds > 0;
  async function pickEvent(chosen: Event) {
    const available = await api.get<Session[]>(`/events/${chosen.id}/sessions`, false);
    setEvent(chosen); setSessions(sortSessions(available, Date.now())); setSession(null); setSeats([]); setSelected([]);
  }
  async function pickSession(chosen: Session) {
    const value = await api.get<Seat[]>(`/sessions/${chosen.id}/seats`, false);
    setSession(chosen); setSelected([]);
    value.forEach(seat => knownSeats.current.set(seat.id, seat)); setSeats(value);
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
      setNotice('holdNotice'); await reloadSeats();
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
    if (identity.current === actor) { setOrder(result); setNotice('orderNotice'); }
  }
  async function pay(outcome: 'confirm' | 'fail') {
    if (!order) return; const actor = identity.current, operation = `payment:${order.id}:${outcome}`;
    const attempt = await api.write<Attempt>(`/payments/${order.id}/${outcome}`, undefined, api.key(operation));
    if (identity.current !== actor) return;
    api.forgetKey(operation); setOrder(await api.get<Order>(`/orders/${order.id}`));
    if (hold) { setHold(await api.get<Hold>(`/holds/${hold.id}`)); setReceivedAt(Date.now()); }
    setNotice(attempt.status === 'SUCCEEDED' ? 'paidNotice' : 'failedNotice'); await reloadSeats();
  }
  async function cancel() {
    if (!hold) return;
    await api.write<void>(`/holds/${hold.id}`, undefined, undefined, 'DELETE');
    setHold(await api.get<Hold>(`/holds/${hold.id}`)); if (order) setOrder(await api.get<Order>(`/orders/${order.id}`));
    setPendingHold(null); setNotice('cancelledNotice'); await reloadSeats();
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
  const selectedSeats = seats.filter(seat => selected.includes(seat.id));
  const selectionAmount = selectedSeats.reduce((total, seat) => total + BigInt(seat.amountMinor), 0n).toString();
  // An inactive booking stays available until a new selection is made; starting a new purchase must remain possible.
  const summaryHold = hold && !(!activeHold && (selected.length > 0 || pendingHold)) ? hold : null;
  const summaryOrder = summaryHold ? order : null;
  const bookingAmount = summaryOrder?.totalAmountMinor ?? summaryHold?.items.reduce((total, item) => total + BigInt(item.unitAmountMinor), 0n).toString() ?? selectionAmount;
  const bookingCurrency = summaryOrder?.currency ?? summaryHold?.items[0]?.currency ?? selectedSeats[0]?.currency ?? 'CNY';
  function deadline(expiresAt: string, sessionId: string) {
    const match = session?.id === sessionId ? session : Object.values(previews).flatMap(value => value.sessions).find(value => value.id === sessionId);
    return match ? sessionTime(expiresAt, match.timezone) : `${sessionTime(expiresAt, 'UTC')} · ${t('utcTime')}`;
  }
  const bookingSeats = summaryHold ? summaryHold.items.map(item => {
    const seat = order?.items.find(value => value.sessionSeatId === item.sessionSeatId) ?? knownSeats.current.get(item.sessionSeatId);
    return { id: item.sessionSeatId, label: seat ? `${seat.sectionName} · ${seat.rowLabel}${seat.seatNumber}` : t('seatReference', { id: item.sessionSeatId }), amount: item.unitAmountMinor, currency: item.currency };
  }) : selectedSeats.map(seat => ({ id: seat.id, label: `${seat.sectionName} · ${seat.rowLabel}${seat.seatNumber}`, amount: seat.amountMinor, currency: seat.currency }));
  const query = search.trim().toLocaleLowerCase();
  const visibleEvents = sortEvents(events, previews, now).filter(item => {
    if (filter && item.category !== filter) return false;
    if (!query) return true;
    const venues = previews[item.id]?.sessions.map(s => demoVenue(s.venueId, language, item)) ?? [];
    return [eventCopy(item).name, item.name, category(item.category), ...venues].some(value => value.toLocaleLowerCase().includes(query));
  });
  const closeTicket = () => { setDetail(null); setQr(null); };
return <>
    <header className="topbar"><a className="brand" href="#events"><span className="brand-mark"><Icon name="ticket"/></span>TicketFlow<span className="brand-version">V1</span></a>
      <nav aria-label={t('navigation')}><a href="#events" aria-current={route === 'events' ? 'page' : undefined}>{t('explore')}</a><a href="#orders" aria-current={route === 'orders' ? 'page' : undefined}>{t('orders')}</a><a href="#tickets" aria-current={route === 'tickets' ? 'page' : undefined}>{t('tickets')}</a></nav>
      <div className="language-switch" role="group" aria-label={t('language')}><button type="button" lang="zh-CN" aria-pressed={language === 'zh-CN'} onClick={() => setLanguage('zh-CN')}>中文</button><button type="button" lang="en" aria-pressed={language === 'en'} onClick={() => setLanguage('en')}>English</button></div>
      <a className="account-link" href="#account"><Icon name="user"/><span>{user ? user.displayName : t('signIn')}</span></a>
    </header>
    {user?.role === 'ADMIN' && <div className="operator-bar"><a href="#admin" aria-current={route === 'admin' ? 'page' : undefined}>{t('admin')}<Icon name="arrow"/></a><a href="#api">{t('adminApi')}</a></div>}
    <main className={'shell' + (route === 'events' && (session || hold) ? ' has-booking' : '')}>
      <div className="demo-label"><span className="status-dot"/>{t('demo')}</div>
      {error && <div role="alert" className="message error"><Icon name="lock"/><span>{errorText(t, error)}</span><button onClick={() => setError(null)} aria-label={t('dismissError')}><Icon name="close"/></button></div>}
      {notice && <div role="status" className="message success"><Icon name="check"/><span>{t(notice)}</span></div>}
      {user?.role === 'USER' && <div hidden={route !== 'events'}>
        <BookingAssistant key={user.id} actor={user.id} api={api} now={now}
          onPaid={() => { setNotice('paidNotice'); navigate('tickets'); }}/>
      </div>}
      {route === 'admin' && (user?.role === 'ADMIN' ? <AdminWorkspace key={user.id} api={api} onPublished={() => { void api.get<Event[]>('/events', false).then(value => { setEvents(value); setEventPage(0); setMoreEvents(value.length === 20); }).catch(failure => setError(describeError(failure))); }}/> : <Empty title={t('adminAccess')}><a className="button primary" href="#account">{t('signIn')}</a></Empty>)}
      {route === 'api' && <ApiReference/>}
      {route === 'account' && <div className="account-layout"><aside className="account-art"><div className="account-art-top"><Icon name="ticket"/>TicketFlow</div><h2>{t('heroTitle')}</h2><p>{t('accountHint')}</p><div className="art-orbits" aria-hidden="true"><i/><i/><i/></div></aside>
        <section className="account-panel panel"><p className="eyebrow">{t('accountEyebrow')}</p><h1>{user ? t('welcome', { name: user.displayName }) : t(register ? 'registerHeading' : 'loginHeading')}</h1>
          {user ? <><p className="account-identity">{user.email} · {t(user.role === 'ADMIN' ? 'roleAdmin' : 'roleUser')}</p><p className="muted">{t('signedIn')}</p><button disabled={busy} onClick={() => void run(async () => { await api.logout(); setNotice('signedOutNotice'); })}>{t('signOut')}</button></> :
            <form noValidate onSubmit={e => {
              e.preventDefault();
              const invalid = [...e.currentTarget.querySelectorAll<HTMLInputElement>('input')].find(input => !input.validity.valid || input.value.length < input.minLength);
              if (invalid) { setError({ code: invalid.validity.valueMissing ? 'FORM_REQUIRED' : invalid.type === 'email' ? 'FORM_EMAIL' : invalid.type === 'password' ? 'FORM_PASSWORD' : 'FORM_NAME' }); invalid.focus(); return; }
              void run(async () => { if (register) await api.register(email, password, name); else await api.login(email, password); setPassword(''); navigate('events'); });
            }}>
              {register && <label>{t('displayName')}<input value={name} onChange={e => setName(e.target.value)} required maxLength={80} autoComplete="name"/></label>}
              <label>{t('email')}<input type="email" value={email} onChange={e => setEmail(e.target.value)} required maxLength={254} autoComplete="email"/></label>
              <label>{t('password')}<input type="password" value={password} onChange={e => setPassword(e.target.value)} required minLength={register ? 12 : 1} maxLength={128} aria-describedby={register ? 'password-hint' : undefined} autoComplete={register ? 'new-password' : 'current-password'}/></label>
              {register && <p id="password-hint" className="muted">{t('passwordHint')}</p>}
              <button className="primary" disabled={busy} type="submit">{t(busy ? 'wait' : register ? 'createAccount' : 'signIn')}<Icon name="arrow"/></button>
              <button className="text-button" type="button" onClick={() => setRegister(!register)}>{t(register ? 'toLogin' : 'toRegister')}</button>
            </form>}
        </section></div>}
      {route === 'events' && <>
        {!event && !hold && <section className="hero">
          <div className="hero-copy">
            <p className="eyebrow"><span/>{t('heroEyebrow')}</p>
            <h1>{t('heroTitle')}</h1>
            <p>{t('heroDescription')}</p>
            <a className="button primary" href="#catalog">{t('browseAction')}<Icon name="arrow"/></a>
          </div>
        </section>}
        {event ? <button ref={backToEvents} className="text-button browse-back" disabled={busy || !!pendingHold} onClick={() => { setEvent(null); setSession(null); setSeats([]); setSelected([]); }}><Icon name="arrow"/>{t('backToEvents')}</button> :
        <section className="catalog" id="catalog">
          <div className="section-heading"><h2>{t('exploreHeading')}</h2><span className="muted">{t('eventsShown', { count: visibleEvents.length })}</span></div>
          {events.length > 0 && <div className="catalog-tools"><label className="search-field"><Icon name="search"/><input type="search" aria-label={t('searchEvents')} placeholder={t('searchPlaceholder')} value={search} onChange={e => setSearch(e.target.value)}/></label><div className="category-filters"><button aria-pressed={!filter} onClick={() => setFilter('')}>{t('allCategories')}</button>{[...new Set(events.map(item => item.category))].map(value => <button key={value} aria-pressed={filter === value} onClick={() => setFilter(value)}>{category(value)}</button>)}</div></div>}
          {catalogLoading ? <Empty title={t('loadingEvents')} loading/> : events.length === 0 ? <Empty title={t('noEvents')} hint={t('noEventsHint')}/> :
            visibleEvents.length === 0 ? <Empty title={t('noMatches')} hint={t('noMatchesHint')}><button onClick={() => { setSearch(''); setFilter(''); }}>{t('clearFilters')}</button></Empty> :
            <div className="event-grid">{visibleEvents.map(item => {
              const preview = previews[item.id], first = preview?.first;
              const closed = first && preview.sessions.every(s => Date.parse(s.salesEndTime) <= now);
              const copy = eventCopy(item);
              return <button key={item.id} className="event-card" disabled={busy || !!pendingHold} onClick={() => void run(() => pickEvent(item))}>
                <Poster event={item} index={events.findIndex(value => value.id === item.id)}/>
                <div className="event-copy"><h3>{copy.name}</h3><p className="event-description">{copy.description}</p>
                  <div className="event-facts"><span title={t('firstSession')}><Icon name="calendar"/>{first ? sessionTime(first.startTime, first.timezone) : preview ? t('noSessions') : t('datePending')}</span>{first && <span><Icon name="pin"/>{demoVenue(first.venueId, language, item)}</span>}</div>
                  <div className="event-bottom"><strong title={t('previewHint')}>{preview?.price ? t('priceFrom', { amount: money(preview.price.amount, preview.price.currency) }) : t('pricePending')}</strong><span className={closed ? 'closed' : undefined}>{t(closed ? 'saleClosed' : 'chooseSession')}</span></div>
                </div>
              </button>;
            })}</div>}
        </section>}
        {(event || hold) && <><Steps step={summaryOrder?.status === 'PAID' ? 3 : summaryOrder ? 2 : summaryHold ? 1 : 0}/><div className={'booking-workspace' + (!session && !summaryHold ? ' choosing-session' : '')}><div className="booking-main">
          {event && <section className="session-panel panel">
            <div className="session-header">
              <Poster event={event} index={events.findIndex(value => value.id === event.id)}/>
              <div>
                <h2>{eventCopy(event).name}</h2>
                <p className="muted">{eventCopy(event).description}</p>
              </div>
            </div>
            <div className="session-heading"><h3>{t('sessionDetails')}</h3><span>{t('localTime')}</span></div>
            <div className="session-list">
              {sessions.length === 0 && <p className="muted">{t('noSessions')}</p>}
              {sessions.map(item => <SessionOption key={item.id} item={item} venue={demoVenue(item.venueId, language, event)} now={now}
                selected={session?.id === item.id} disabled={busy || !!pendingHold}
                onPick={() => void run(() => pickSession(item))}/>)}
            </div>
          </section>}
          {session && <section className="panel seat-panel"><div className="section-heading"><h2>{t('chooseSeats')}</h2><button className="icon-text" disabled={busy} onClick={() => void run(reloadSeats)}><Icon name="refresh"/>{t('refreshSeats')}</button></div>
            <div className="seat-legend"><span><i className="available"/>{t('available')}</span><span><i className="chosen"/>{t('selected')}</span><span><i className="held"/>{t('heldLegend')}</span><span><i className="sold"/>{t('soldLegend')}</span></div>
            <SeatMap seats={seats} selected={selected} disabled={busy || !!pendingHold || !!activeHold} toggle={id => setSelected(value => value.includes(id) ? value.filter(item => item !== id) : value.length < 4 ? [...value, id] : value)}/>
            <p className="map-guide"><Icon name="seat"/>{t('seatGuide')}</p>
          </section>}
        </div>
        <aside className="booking-sidebar">
          {(session || summaryHold) && <section className={'panel booking-summary' + (summaryHold ? ' checkout' : '')} aria-label={t(summaryHold ? 'booking' : 'selectionSummary')}>
            {summaryHold && <p className="eyebrow">{t('bookingEyebrow', { id: summaryHold.sessionId })}</p>}
            <h2>{summaryHold ? t(summaryOrder ? 'orderTitle' : 'holdTitle', { id: summaryOrder?.id ?? summaryHold.id }) : t('selectionSummary')}</h2>
            {summaryHold && <><span className={'badge status-' + (summaryOrder?.status ?? summaryHold.status).toLowerCase()}>{status(summaryOrder?.status ?? summaryHold.status)}</span>
              {(summaryHold.status === 'ACTIVE') && <div className={'countdown-card' + (!activeHold ? ' expired' : '')}><div><Icon name="clock"/>{t('timeLeft')}</div><strong aria-label={t('countdown')}>{Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}</strong><small>{t('deadline')}<br/>{deadline(summaryHold.expiresAt, summaryHold.sessionId)}</small></div>}
            </>}
            <div className="summary-seats">{bookingSeats.length ? <><h3 className="subheading">{summaryHold ? t('heldSeats') : t('seatCount', { count: selected.length })}</h3>{bookingSeats.map(item => <div className="summary-seat" key={item.id}><Icon name="seat"/><span>{item.label}<small>{money(item.amount, item.currency)}</small></span>{!summaryHold && <button className="icon-button" disabled={busy || !!pendingHold} aria-label={t('removeSeat', { seat: item.label })} onClick={() => setSelected(value => value.filter(id => id !== item.id))}><Icon name="close"/></button>}</div>)}</> : <p className="muted">{t('selectionHint')}</p>}</div>
            <div className="summary-total"><span>{t('total')}</span><strong>{money(bookingAmount, bookingCurrency)}</strong></div>
            <p className="summary-hint">{t(summaryHold ? 'countdownHint' : 'priceEstimate')}</p>
            {summaryHold && !activeHold && summaryHold.status === 'ACTIVE' && <p className="expired-note">{t('bookingExpired')}</p>}
            {summaryOrder?.status === 'PENDING_PAYMENT' && <p className="simulation-hint"><Icon name="lock"/>{t('simulationHint')}</p>}
            <div className="primary-action"><div className="mobile-total"><span>{t('total')}</span><strong>{money(bookingAmount, bookingCurrency)}</strong></div>
              {!summaryHold && <button className="primary" disabled={busy || !!activeHold || (!pendingHold && selected.length === 0)} onClick={() => void run(createHold)}>{t(busy ? 'wait' : pendingHold ? 'retryHold' : user ? 'holdSeats' : 'signInHold')}<Icon name="arrow"/></button>}
              {summaryHold && !summaryOrder && <button className="primary" disabled={busy || !activeHold} onClick={() => void run(createOrder)}>{t('createOrder')}<Icon name="arrow"/></button>}
              {summaryOrder?.status === 'PENDING_PAYMENT' && <button className="primary" disabled={busy || !activeHold} onClick={() => void run(() => pay('confirm'))}>{t('simulateSuccess')}<Icon name="arrow"/></button>}
              {summaryOrder?.status === 'PAID' && <button className="primary" onClick={() => navigate('tickets')}>{t('viewTickets')}<Icon name="ticket"/></button>}
            </div>
            {summaryHold && <div className="checkout-actions">
              {summaryOrder?.status === 'PENDING_PAYMENT' && <button disabled={busy || !activeHold} onClick={() => void run(() => pay('fail'))}>{t('simulateFailure')}</button>}
              {summaryHold.status === 'ACTIVE' && <button className="text-button danger" disabled={busy} onClick={() => void run(cancel)}>{t('cancelBooking')}</button>}
              {summaryOrder && <button className="text-button" disabled={busy} onClick={() => void run(async () => { setOrder(await api.get<Order>(`/orders/${summaryOrder.id}`)); setHold(await api.get<Hold>(`/holds/${summaryHold.id}`)); setReceivedAt(Date.now()); })}><Icon name="refresh"/>{t('refreshOrder')}</button>}
            </div>}
          </section>}
        </aside></div></>}
      </>}
      {['orders', 'tickets'].includes(route) && <><div className="section-heading page-heading"><div><p className="eyebrow">{t('yourTicketflow')}</p><h1>{t(route === 'orders' ? 'orders' : 'tickets')}</h1></div><Icon name="ticket"/></div>
        {!user ? <Empty title={t('signInBookings')}><button className="primary" onClick={() => navigate('account')}>{t('signIn')}</button></Empty> : privateLoading ? <Empty title={t('loadingBookings')} loading/> : route === 'orders' ?
          orders.length === 0 ? <Empty title={t('noOrders')}><button className="primary" onClick={() => navigate('events')}>{t('browseAction')}</button></Empty> :
          <div className="list-grid">{orders.map(item => <article className="panel order-card" key={item.id}><div className="card-heading"><p className="eyebrow">{t('orderEyebrow', { id: item.id, sessionId: item.sessionId })}</p><span className={'badge status-' + item.status.toLowerCase()}>{status(item.status)}</span></div><h2>{money(item.totalAmountMinor, item.currency)}</h2><p className="muted">{t('orderSeats', { count: item.items.length })}</p><div className="order-seat-list">{item.items.map(seat => <span key={seat.id}><Icon name="seat"/>{seat.sectionName} · {seat.rowLabel}{seat.seatNumber}</span>)}</div>{item.status === 'PENDING_PAYMENT' && <p className="order-deadline"><Icon name="clock"/>{t('orderDeadline')}: {deadline(item.expiresAt, item.sessionId)}</p>}<button className={item.status === 'PENDING_PAYMENT' ? 'primary' : ''} disabled={busy} onClick={() => void run(() => resume(item))}>{t(item.status === 'PENDING_PAYMENT' ? 'continueBooking' : 'viewBooking')}<Icon name="arrow"/></button></article>)}</div> :
          tickets.length === 0 ? <Empty title={t('noTickets')}><button className="primary" onClick={() => navigate('events')}>{t('browseAction')}</button></Empty> :
          <div className="list-grid">{tickets.map(item => <article className="panel ticket-card" key={item.id}><div className="ticket-band"><Icon name="ticket"/><span>TicketFlow</span><span className={'badge status-' + item.status.toLowerCase()}>{status(item.status)}</span></div><div className="ticket-body"><p className="eyebrow">{t('ticketEyebrow', { id: item.id, status: status(item.status) })}</p><h2>{ticketEventName(item)}</h2><dl className="ticket-facts"><div><dt><Icon name="calendar"/>{t('ticketDate')}</dt><dd>{sessionTime(item.startTime, item.timezone)}</dd></div><div><dt><Icon name="pin"/>{t('ticketVenue')}</dt><dd>{item.venueName}</dd></div><div><dt><Icon name="seat"/>{t('ticketSeat')}</dt><dd>{item.sectionName} · {item.rowLabel}{item.seatNumber}</dd></div></dl><div className="ticket-bottom"><strong>{money(item.unitAmountMinor, item.currency)}</strong><button disabled={busy || item.status !== 'ISSUED'} onClick={e => { ticketTrigger.current = e.currentTarget; void run(() => showTicket(item)); }}>{t('showTicket')}<Icon name="arrow"/></button></div></div></article>)}</div>}
      </>}
      {detail && user && <CredentialPanel onClose={closeTicket} returnFocus={ticketTrigger.current}><button className="close icon-button" onClick={closeTicket} aria-label={t('closeTicket')}><Icon name="close"/></button><div><p className="eyebrow">{t('ownerCredential')}</p><h2>{ticketEventName(detail.ticket)}</h2><p>{detail.ticket.venueName} · {detail.ticket.sectionName} · {detail.ticket.rowLabel}{detail.ticket.seatNumber}</p><code>{detail.ticketCode}</code><p className="muted">{t('credentialHint')}</p></div>{qr && <img src={qr} width="256" height="256" alt={t('qrAlt')}/>}</CredentialPanel>}
      {(route === 'events' && !event && moreEvents || ['orders', 'tickets'].includes(route) && !!user && morePrivate) && <button className="load-more" disabled={busy || privateLoading} onClick={() => void run(loadMore)}>{t('loadMore')}</button>}
    </main><footer><a className="brand" href="#events"><Icon name="ticket"/>TicketFlow</a><div>{t('footer')}<span>{t('footerHint')}</span></div><a href="#api">{t('adminApi')}</a></footer>
  </>;
}

function SeatMap({ seats, selected, disabled, toggle }: { seats: Seat[]; selected: string[]; disabled: boolean; toggle: (id: string) => void }) {
  const { t, status, money } = useI18n();
  const [zoom, setZoom] = useState(1);
  const ref = useRef<HTMLDivElement>(null);
  const xs = seats.map(s => s.xCoordinate), ys = seats.map(s => s.yCoordinate);
  const minX = seats.length ? Math.min(...xs) : 0, maxX = seats.length ? Math.max(...xs) : 0;
  const minY = seats.length ? Math.min(...ys) : 0, maxY = seats.length ? Math.max(...ys) : 0;
  const spanX = Math.max(maxX - minX, (new Set(xs).size - 1) * 54);
  const spanY = Math.max(maxY - minY, (new Set(ys).size - 1) * 50, 40);
  const centerX = (minX + maxX) / 2, centerY = (minY + maxY) / 2;
  const scaleX = spanX * zoom / (maxX - minX || 1), scaleY = spanY * zoom / (maxY - minY || 1);
  const reset = () => { setZoom(1); ref.current?.scrollTo({ left: 0, top: 0 }); };
  return <div className="map-shell"><div className="stage"><span>{t('stage')}</span></div><div className="map-controls" role="group" aria-label={t('mapControls')}><button aria-label={t('zoomOut')} disabled={zoom <= 0.8} onClick={() => setZoom(value => Math.max(0.8, +(value - 0.2).toFixed(1)))}>−</button><span>{Math.round(zoom * 100)}%</span><button aria-label={t('zoomIn')} disabled={zoom >= 1.8} onClick={() => setZoom(value => Math.min(1.8, +(value + 0.2).toFixed(1)))}>+</button><button aria-label={t('resetMap')} onClick={reset}><Icon name="refresh"/></button></div>
    <div className="map-viewport" ref={ref}><div className="seat-map" aria-label={t('seatMap')} style={{ width: (spanX + 100) * zoom, height: (spanY + 100) * zoom }}>
      {seats.length === 0 && <p className="empty">{t('noSeats')}</p>}
      {seats.map(seat => <button key={seat.id} data-seat-id={seat.id}
        aria-label={`${seat.sectionName} ${seat.rowLabel}${seat.seatNumber} ${selected.includes(seat.id) ? t('selected') : status(seat.status)}`} aria-pressed={selected.includes(seat.id)}
        title={`${seat.sectionName} ${seat.rowLabel}${seat.seatNumber} · ${money(seat.amountMinor, seat.currency)}`}
        className={`seat ${seat.status.toLowerCase()} ${selected.includes(seat.id) ? 'chosen' : ''}`}
        style={{ left: `calc(50% + ${(seat.xCoordinate - centerX) * scaleX}px)`, top: `calc(50% + ${(seat.yCoordinate - centerY) * scaleY}px)` }}
        disabled={disabled || seat.status !== 'AVAILABLE' || selected.length === 4 && !selected.includes(seat.id)} onClick={() => toggle(seat.id)}
        onKeyDown={e => {
          const direction = { ArrowLeft: [-1, 0], ArrowRight: [1, 0], ArrowUp: [0, -1], ArrowDown: [0, 1] }[e.key];
          if (!direction) return;
          e.preventDefault();
          const eligible = seats.filter(value => value.id !== seat.id && value.status === 'AVAILABLE' && (selected.length < 4 || selected.includes(value.id)));
          const candidates = eligible.map(value => ({ value, dx: value.xCoordinate - seat.xCoordinate, dy: value.yCoordinate - seat.yCoordinate })).filter(value => value.dx * direction[0] + value.dy * direction[1] > 0);
          candidates.sort((a, b) => Math.hypot(a.dx, a.dy) - Math.hypot(b.dx, b.dy));
          if (candidates[0]) ref.current?.querySelector<HTMLButtonElement>(`[data-seat-id="${candidates[0].value.id}"]`)?.focus();
        }}>{seat.rowLabel}{seat.seatNumber}</button>)}
    </div></div></div>;
}
