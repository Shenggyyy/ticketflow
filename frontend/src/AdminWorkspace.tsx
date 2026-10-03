import { useEffect, useRef, useState, type FormEvent } from 'react';
import { ApiClient, ApiError } from './api.ts';
import { useI18n } from './i18n-react.tsx';
import { errorText, type ErrorInfo, type TranslationKey } from './i18n.ts';
import { demoTimes, priceBody, validDrafts, type Venue, type Layout, type Price, type DraftSeat } from './admin-model.ts';
import type { Event, Session } from './types.ts';
import { Empty, Icon } from './ui.tsx';

export function AdminWorkspace({ api, onPublished }: { api: ApiClient; onPublished: () => void }) {
  const { t, money, sessionTime, status } = useI18n();
  const [tab, setTab] = useState<'venue' | 'event' | 'publish'>('venue');
  const [venues, setVenues] = useState<Venue[]>([]), [events, setEvents] = useState<Event[]>([]);
  const [venueId, setVenueId] = useState(''), [eventId, setEventId] = useState(''), [sectionId, setSectionId] = useState(''), [sessionId, setSessionId] = useState('');
  const [layout, setLayout] = useState<Layout | null>(null), [sessions, setSessions] = useState<Session[]>([]), [prices, setPrices] = useState<Price[]>([]);
  const [venuePage, setVenuePage] = useState(0), [eventPage, setEventPage] = useState(0), [moreVenues, setMoreVenues] = useState(false), [moreEvents, setMoreEvents] = useState(false);
  const [drafts, setDrafts] = useState<DraftSeat[]>([]), [selected, setSelected] = useState('');
  const [busy, setBusy] = useState(false), [loading, setLoading] = useState(true), [uncertain, setUncertain] = useState(false);
  const busyRef = useRef(false);
  const [error, setError] = useState<ErrorInfo | null>(null), [notice, setNotice] = useState<TranslationKey | ''>(''), [confirm, setConfirm] = useState(false);
  const [venueForm, setVenueForm] = useState({ name: '', address: '', timezone: 'Asia/Shanghai' });
  const [sectionForm, setSectionForm] = useState({ name: '', displayOrder: '0' });
  const [eventForm, setEventForm] = useState({ name: '', description: '', category: 'MUSIC', posterUrl: '' });
  const [timeForm, setTimeForm] = useState(() => ({ ...demoTimes(), timezone: 'Asia/Shanghai' }));
  const [priceForm, setPriceForm] = useState({ name: '', amount: '12800', sections: [] as string[] });
  const [row, setRow] = useState('A'), [count, setCount] = useState('8');
  async function run(task: () => Promise<void>, writing = false) {
    if (busyRef.current || writing && uncertain) return;
    busyRef.current = true; setBusy(true); setError(null); setNotice('');
    try { await task(); }
    catch (failure) {
      const info = failure instanceof ApiError ? { code: failure.code, requestId: failure.requestId, retryAfter: failure.retryAfter } : { code: 'INVALID_INPUT' };
      setError(info); if (writing && (info.code === 'NETWORK_UNCONFIRMED' || failure instanceof ApiError && failure.status >= 500)) setUncertain(true);
    } finally { busyRef.current = false; setBusy(false); }
  }
  useEffect(() => {
    let alive = true;
    Promise.all([api.get<Venue[]>('/admin/venues'), api.get<Event[]>('/admin/events')]).then(([v, e]) => {
      if (alive) { setVenues(v); setEvents(e); setMoreVenues(v.length === 20); setMoreEvents(e.length === 20); }
    }).catch(failure => { if (alive) setError(failure instanceof ApiError ? { code: failure.code, requestId: failure.requestId } : { code: 'UNKNOWN_ERROR' }); }).finally(() => { if (alive) setLoading(false); });
    return () => { alive = false; };
  }, [api]);
  const chosenSession = sessions.find(s => s.id === sessionId);
  const section = layout?.sections.find(s => s.id === sectionId);
  const saved = section?.seats ?? [];
  const editing = drafts.find(s => s.draftId === selected);
  const mapped = new Set(prices.flatMap(p => p.sectionIds));
  const enabledSections = layout?.sections.filter(s => s.seats.some(seat => seat.enabled)) ?? [];
  const checks = [enabledSections.length > 0, enabledSections.length > 0 && enabledSections.every(s => mapped.has(s.id)), !!chosenSession && Date.parse(chosenSession.salesEndTime) > Date.now()];
  const canPublish = chosenSession?.status === 'DRAFT' && checks.every(Boolean);
  const disabled = busy || uncertain;
  function discard() { return !drafts.length || window.confirm(t('discardDraft')); }
  async function chooseVenue(id: string) {
    if (!discard()) return;
    const next = id ? await api.get<Layout>(`/admin/venues/${id}/layout`) : null;
    setVenueId(id); setLayout(next); setSectionId(next?.sections[0]?.id ?? ''); setDrafts([]); setSelected('');
  }
  async function chooseEvent(id: string) {
    const next = id ? await api.get<Session[]>(`/admin/events/${id}/sessions`) : [];
    setEventId(id); setSessions(next); setSessionId(''); setPrices([]); setConfirm(false);
  }
  async function chooseSession(id: string) {
    if (!discard()) return;
    const value = sessions.find(s => s.id === id);
    const [nextPrices, nextLayout] = id && value ? await Promise.all([api.get<Price[]>(`/admin/sessions/${id}/price-tiers`), api.get<Layout>(`/admin/venues/${value.venueId}/layout`)]) : [[], null];
    setSessionId(id); setPrices(nextPrices); setLayout(nextLayout); setVenueId(value?.venueId ?? ''); setDrafts([]); setSelected(''); setSectionId(nextLayout?.sections[0]?.id ?? ''); setPriceForm(f => ({ ...f, sections: [] })); setConfirm(false);
  }
  function form(event: FormEvent<HTMLFormElement>, task: () => Promise<void>) {
    event.preventDefault();
    if (!event.currentTarget.checkValidity()) { setError({ code: 'INVALID_INPUT' }); return; }
    void run(async () => { await task(); setNotice('adminSaved'); }, true);
  }
  async function refresh() {
    const [v, e] = await Promise.all([api.get<Venue[]>('/admin/venues?size=20'), api.get<Event[]>('/admin/events?size=20')]);
    setVenues(v.some(s => s.id === venueId) ? v : [...v, ...venues.filter(s => s.id === venueId)]);
    setEvents(e.some(s => s.id === eventId) ? e : [...e, ...events.filter(s => s.id === eventId)]);
    setVenuePage(0); setEventPage(0); setMoreVenues(v.length === 20); setMoreEvents(e.length === 20);
    if (venueId) setLayout(await api.get(`/admin/venues/${venueId}/layout`));
    if (eventId) setSessions(await api.get(`/admin/events/${eventId}/sessions`));
    if (sessionId) setPrices(await api.get(`/admin/sessions/${sessionId}/price-tiers`));
  }
  function generate(amount: number) {
    if (!sectionId || !row.trim() || row.length > 16 || drafts.length + amount > 100 || !Number.isInteger(amount) || amount < 1) { setError({ code: 'INVALID_INPUT' }); return; }
    const existing = [...saved, ...drafts].filter(s => s.rowLabel === row);
    const first = Math.max(0, ...existing.map(s => s.positionInRow)) + 1;
    const firstX = existing.length ? Math.max(...existing.map(s => s.xCoordinate)) + 45 : 40;
    const y = existing[0]?.yCoordinate ?? Math.max(0, ...[...saved, ...drafts].map(s => s.yCoordinate)) + 80;
    const newSeats = Array.from({ length: amount }, (_, i) => ({ draftId: crypto.randomUUID(), rowLabel: row, seatNumber: String(first + i), positionInRow: first + i, blockKey: 'main', xCoordinate: firstX + i * 45, yCoordinate: y, enabled: true }));
    setDrafts(value => [...value, ...newSeats]); setSelected(newSeats[0].draftId);
  }
  function updateDraft(change: Partial<DraftSeat>) { setDrafts(value => value.map(s => s.draftId === selected ? { ...s, ...change } : s)); }
  const select = (label: TranslationKey, value: string, options: { id: string; name: string }[], changed: (id: string) => void) => <label>{t(label)}<select aria-label={t(label)} value={value} disabled={busy} onChange={e => changed(e.target.value)}><option value="">— {t(label)} —</option>{options.map(v => <option key={v.id} value={v.id}>{v.name} · #{v.id}</option>)}</select></label>;
  return <section className="admin-workspace"><div className="section-heading page-heading"><div><p className="eyebrow">TicketFlow · ADMIN</p><h1>{t('adminTitle')}</h1><p className="muted">{t('adminHint')}</p></div><button disabled={busy} onClick={() => void run(refresh)}><Icon name="refresh"/>{t('refreshAdmin')}</button></div>
    {error && <div role="alert" className="message error">{errorText(t, error)}</div>}{notice && <div role="status" className="message success">{t(notice)}</div>}
    {uncertain && <div className="panel uncertain"><p>{t('adminUnknown')}</p><button disabled={busy} onClick={() => setUncertain(false)}>{t('acknowledgeUnknown')}</button></div>}
    <div className="admin-tabs" role="group" aria-label={t('admin')}>{(['venue', 'event', 'publish'] as const).map(value => <button key={value} aria-pressed={tab === value} onClick={() => setTab(value)}>{t(value === 'venue' ? 'adminVenue' : value === 'event' ? 'adminEvent' : 'adminPublish')}</button>)}<a className="button" href="#api">{t('adminApi')}</a></div>
    {loading ? <Empty title={t('wait')} loading/> : <>
    {tab === 'venue' && <><div className="admin-columns"><section className="panel"><h2>{t('createVenue')}</h2><form noValidate onSubmit={e => form(e, async () => {
      const v = await api.write<Venue>('/admin/venues', venueForm); setVenues(all => [v, ...all.filter(x => x.id !== v.id)]); setVenueId(v.id); setLayout(await api.get(`/admin/venues/${v.id}/layout`)); setSectionId(''); setDrafts([]);
    })}><Field label={t('venueName')} value={venueForm.name} max={120} onChange={name => setVenueForm(v => ({ ...v, name }))}/><Field label={t('venueAddress')} value={venueForm.address} max={255} onChange={address => setVenueForm(v => ({ ...v, address }))}/><Field label={t('timezone')} value={venueForm.timezone} max={64} onChange={timezone => setVenueForm(v => ({ ...v, timezone }))}/><button className="primary" disabled={disabled || !!drafts.length}>{t('createVenue')}</button></form></section>
      <section className="panel"><h2>{t('createSection')}</h2>{select('chooseVenue', venueId, venues, id => void run(() => chooseVenue(id)))}{moreVenues && <button disabled={busy} onClick={() => void run(async () => { const next = await api.get<Venue[]>(`/admin/venues?page=${venuePage + 1}&size=20`); setVenuePage(p => p + 1); setVenues(all => [...all, ...next.filter(v => !all.some(s => s.id === v.id))]); setMoreVenues(next.length === 20); })}>{t('loadMore')}</button>}
      <form noValidate onSubmit={e => form(e, async () => { const value = await api.write<{ id: string }>(`/admin/venues/${venueId}/sections`, { name: sectionForm.name, displayOrder: Number(sectionForm.displayOrder) }); setLayout(await api.get(`/admin/venues/${venueId}/layout`)); setSectionId(value.id); })}><Field label={t('sectionName')} value={sectionForm.name} max={80} onChange={name => setSectionForm(v => ({ ...v, name }))}/><Field label={t('displayOrder')} type="number" value={sectionForm.displayOrder} onChange={displayOrder => setSectionForm(v => ({ ...v, displayOrder }))}/><button disabled={disabled || !venueId || !!drafts.length}>{t('createSection')}</button></form></section></div>
      <section className="panel layout-editor"><div className="section-heading"><h2>{t('layoutPreview')}</h2><span>{t('savedCount', { count: layout?.sections.reduce((n, s) => n + s.seats.length, 0) ?? 0 })}</span></div><p className="muted">{t('layoutHint')}</p>
      {select('chooseSection', sectionId, layout?.sections ?? [], id => { if (discard()) { setSectionId(id); setDrafts([]); setSelected(''); } })}
      <div className="draft-tools"><Field label={t('rowLabel')} value={row} max={16} onChange={setRow}/><Field label={t('rowCount')} type="number" value={count} onChange={setCount}/><button disabled={disabled || !sectionId} onClick={() => generate(Number(count))}>{t('generateRow')}</button><button disabled={disabled || !sectionId} onClick={() => generate(1)}>{t('addDraft')}</button></div><p className="muted">{t('layoutInstructions')}</p>
      <DraftMap drafts={drafts} saved={layout?.sections.flatMap(s => s.seats) ?? []} selected={selected} disabled={disabled} choose={setSelected} update={(id, xCoordinate, yCoordinate) => setDrafts(all => all.map(s => s.draftId === id ? { ...s, xCoordinate, yCoordinate } : s))}/>
      {editing && <div className="draft-fields" role="group" aria-label={t('editDraft')}><Field label={t('rowLabel')} value={editing.rowLabel} max={16} onChange={rowLabel => updateDraft({ rowLabel })}/><Field label={t('seatNumber')} value={editing.seatNumber} max={16} onChange={seatNumber => updateDraft({ seatNumber })}/><Field label={t('position')} type="number" value={String(editing.positionInRow)} onChange={v => updateDraft({ positionInRow: Number(v) })}/><Field label={t('blockKey')} value={editing.blockKey} max={40} onChange={blockKey => updateDraft({ blockKey })}/><Field label={t('coordinateX')} type="number" value={String(editing.xCoordinate)} onChange={v => updateDraft({ xCoordinate: Number(v) })}/><Field label={t('coordinateY')} type="number" value={String(editing.yCoordinate)} onChange={v => updateDraft({ yCoordinate: Number(v) })}/><label className="check-label"><input type="checkbox" checked={editing.enabled} onChange={e => updateDraft({ enabled: e.target.checked })}/>{t('enabledSeat')}</label><button disabled={disabled} onClick={() => { setDrafts(all => all.filter(s => s.draftId !== selected)); setSelected(''); }}>{t('deleteDraft')}</button></div>}
      <div className="action-row"><span>{t('draftCount', { count: drafts.length })}</span><button disabled={disabled || !drafts.length} onClick={() => { if (discard()) { setDrafts([]); setSelected(''); } }}>{t('clearDraft')}</button><button className="primary" disabled={disabled || !sectionId || !drafts.length} onClick={() => {
        if (!validDrafts(drafts, saved)) { setError({ code: 'FORM_DRAFT' }); return; }
        void run(async () => { await api.write(`/admin/sections/${sectionId}/seats`, { seats: drafts.map(({ draftId: _id, ...seat }) => seat) }); setDrafts([]); setSelected(''); setLayout(await api.get(`/admin/venues/${venueId}/layout`)); setNotice('adminSaved'); }, true);
      }}>{t('saveDraft')}</button></div></section></>}
    {tab === 'event' && <div className="admin-columns"><section className="panel"><h2>{t('createEvent')}</h2><form noValidate onSubmit={e => form(e, async () => { const value = await api.write<Event>('/admin/events', { ...eventForm, posterUrl: eventForm.posterUrl || null }); setEvents(all => [value, ...all.filter(v => v.id !== value.id)]); setEventId(value.id); setSessions([]); setSessionId(''); setPrices([]); })}><Field label={t('eventName')} value={eventForm.name} max={120} onChange={name => setEventForm(v => ({ ...v, name }))}/><label>{t('eventDescription')}<textarea value={eventForm.description} maxLength={4000} onChange={e => setEventForm(v => ({ ...v, description: e.target.value }))}/></label><Field label={t('eventCategory')} value={eventForm.category} max={40} onChange={category => setEventForm(v => ({ ...v, category }))}/><Field label={t('posterUrl')} value={eventForm.posterUrl} max={2048} required={false} onChange={posterUrl => setEventForm(v => ({ ...v, posterUrl }))}/><button className="primary" disabled={disabled}>{t('createEvent')}</button></form></section>
    <section className="panel"><h2>{t('createSession')}</h2>{select('chooseEvent', eventId, events, id => void run(() => chooseEvent(id)))}{moreEvents && <button disabled={busy} onClick={() => void run(async () => { const next = await api.get<Event[]>(`/admin/events?page=${eventPage + 1}&size=20`); setEventPage(p => p + 1); setEvents(all => [...all, ...next.filter(v => !all.some(s => s.id === v.id))]); setMoreEvents(next.length === 20); })}>{t('loadMore')}</button>}{select('chooseVenue', venueId, venues, id => void run(() => chooseVenue(id)))}<p className="muted">{t('sessionUtcHint')}</p><button disabled={busy} onClick={() => setTimeForm(v => ({ ...v, ...demoTimes() }))}>{t('freshTimes')}</button>
    <form noValidate onSubmit={e => form(e, async () => { for (const value of [timeForm.startTime, timeForm.salesStartTime, timeForm.salesEndTime]) if (!/(Z|[+-]\d{2}:\d{2})$/.test(value) || !Number.isFinite(Date.parse(value))) throw new Error('Invalid time'); const value = await api.write<Session>(`/admin/events/${eventId}/sessions`, { ...timeForm, venueId }); setSessions(await api.get(`/admin/events/${eventId}/sessions`)); setSessionId(value.id); setPrices([]); setTab('publish'); })}>{(['startTime', 'salesStartTime', 'salesEndTime'] as const).map(key => <Field key={key} label={t(key === 'startTime' ? 'startTime' : key === 'salesStartTime' ? 'salesStart' : 'salesEnd')} value={timeForm[key]} onChange={v => setTimeForm(all => ({ ...all, [key]: v }))}/>)}<Field label={t('timezone')} value={timeForm.timezone} max={64} onChange={timezone => setTimeForm(v => ({ ...v, timezone }))}/><button className="primary" disabled={disabled || !eventId || !venueId || !!drafts.length}>{t('createSession')}</button></form></section></div>}
    {tab === 'publish' && <><div className="admin-columns"><section className="panel"><h2>{t('createPrice')}</h2>{select('chooseEvent', eventId, events, id => void run(() => chooseEvent(id)))}{select('chooseAdminSession', sessionId, sessions.map(s => ({ id: s.id, name: sessionTime(s.startTime, s.timezone) + ' · ' + status(s.status) })), id => void run(() => chooseSession(id)))}
    <form noValidate onSubmit={e => form(e, async () => { await api.writeJson(`/admin/sessions/${sessionId}/price-tiers`, priceBody(priceForm.name, priceForm.amount, priceForm.sections)); setPrices(await api.get(`/admin/sessions/${sessionId}/price-tiers`)); setPriceForm(v => ({ ...v, sections: [] })); })}><Field label={t('priceName')} value={priceForm.name} max={80} onChange={name => setPriceForm(v => ({ ...v, name }))}/><Field label={t('priceMinor')} value={priceForm.amount} onChange={amount => setPriceForm(v => ({ ...v, amount }))}/><p className="muted">{t('priceHint')}</p><fieldset><legend>{t('priceSections')}</legend>{layout?.sections.map(s => <label key={s.id} className="check-label"><input type="checkbox" disabled={disabled || mapped.has(s.id) || chosenSession?.status !== 'DRAFT'} checked={priceForm.sections.includes(s.id)} onChange={e => setPriceForm(v => ({ ...v, sections: e.target.checked ? [...v.sections, s.id] : v.sections.filter(id => id !== s.id) }))}/>{s.name}</label>)}</fieldset><button disabled={disabled || chosenSession?.status !== 'DRAFT'}>{t('createPrice')}</button></form><div className="price-list">{prices.map(p => <div key={p.id}><strong>{p.name}</strong><span>{money(p.amountMinor, p.currency)}</span></div>)}</div></section>
    <section className="panel publication-panel"><h2>{t('publicationTitle')}</h2>{chosenSession ? <><p className="badge">{status(chosenSession.status)}</p><p>{sessionTime(chosenSession.startTime, chosenSession.timezone)}</p><p>{layout?.venue.name}</p><p className="muted">{t('salesWindow', { start: sessionTime(chosenSession.salesStartTime, chosenSession.timezone), end: sessionTime(chosenSession.salesEndTime, chosenSession.timezone) })}</p><ul className="publication-checks">{(['checkSeats', 'checkPrices', 'checkWindow'] as const).map((key, i) => <li key={key} className={checks[i] ? 'met' : ''}><span aria-hidden="true">{checks[i] ? '✓' : '○'}</span>{t(key)}</li>)}</ul><p className="muted">{t('publicationHint')}</p><button className="primary" disabled={disabled || !canPublish} onClick={() => setConfirm(true)}>{t('publishSession')}</button></> : <Empty title={t('chooseResource')}/>}</section></div>
    {confirm && <section className="panel publish-confirm" role="region" aria-label={t('confirmPublish')}><h3>{t('confirmPublish')}</h3><p>{t('publicationHint')}</p><div className="action-row"><button disabled={busy} onClick={() => setConfirm(false)}>{t('cancelAction')}</button><button className="primary" disabled={disabled || !canPublish} onClick={() => void run(async () => { const value = await api.write<Session>(`/admin/sessions/${sessionId}/publish`); setSessions(all => all.map(s => s.id === value.id ? value : s)); setConfirm(false); setNotice('adminPublished'); onPublished(); }, true)}>{t('confirmPublish')}</button></div></section>}</>}
    </>}
    <aside className="panel demo-guide"><h3>{t('guideTitle')}</h3><ol><li>{t('guideOne')}</li><li>{t('guideTwo')}</li><li>{t('guideThree')}</li></ol></aside>
  </section>;
}
function Field({ label, value, onChange, type = 'text', max, required = true }: { label: string; value: string; onChange: (value: string) => void; type?: string; max?: number; required?: boolean }) {
  return <label>{label}<input type={type} value={value} maxLength={max} required={required} step={type === 'number' ? 'any' : undefined} onChange={e => onChange(e.target.value)}/></label>;
}
function DraftMap({ drafts, saved, selected, disabled, choose, update }: { drafts: DraftSeat[]; saved: Layout['sections'][number]['seats']; selected: string; disabled: boolean; choose: (id: string) => void; update: (id: string, x: number, y: number) => void }) {
  const { t } = useI18n();
  const drag = useRef<{ id: string; x: number; y: number; clientX: number; clientY: number; scale: number } | null>(null);
  const all = [...saved, ...drafts];
  const width = Math.max(620, ...all.map(s => Number.isFinite(s.xCoordinate) ? Math.min(10000, s.xCoordinate) + 60 : 0)), height = Math.max(260, ...all.map(s => Number.isFinite(s.yCoordinate) ? Math.min(10000, s.yCoordinate) + 60 : 0));
  const scale = 1;
  const coordinate = (value: number) => Math.max(0, Math.min(10000, Math.round(value * 1000) / 1000));
  return <div className="map-shell"><div className="stage"><span>{t('stage')}</span></div><div className="map-viewport"><div className="draft-map" style={{ width: width * scale, height: height * scale }} aria-label={t('layoutPreview')}>
    {saved.map(s => <span key={s.id} className="saved-seat" title={t('savedSeat', { seat: s.rowLabel + s.seatNumber })} style={{ left: s.xCoordinate * scale, top: s.yCoordinate * scale }}>{s.rowLabel}{s.seatNumber}</span>)}
    {drafts.map(s => <button key={s.draftId} type="button" disabled={disabled} className={'draft-seat' + (selected === s.draftId ? ' selected' : '')} aria-label={t('draftSeat', { seat: s.rowLabel + s.seatNumber })} aria-pressed={selected === s.draftId} style={{ left: (Number.isFinite(s.xCoordinate) ? s.xCoordinate : 0) * scale, top: (Number.isFinite(s.yCoordinate) ? s.yCoordinate : 0) * scale }}
      onClick={() => choose(s.draftId)} onPointerDown={e => { choose(s.draftId); e.currentTarget.setPointerCapture(e.pointerId); drag.current = { id: s.draftId, x: s.xCoordinate, y: s.yCoordinate, clientX: e.clientX, clientY: e.clientY, scale }; }}
      onPointerMove={e => { const d = drag.current; if (d?.id === s.draftId && e.buttons) update(d.id, coordinate(d.x + (e.clientX - d.clientX) / d.scale), coordinate(d.y + (e.clientY - d.clientY) / d.scale)); }} onPointerUp={() => { drag.current = null; }} onPointerCancel={() => { drag.current = null; }}
      onKeyDown={e => { const move = { ArrowLeft: [-5, 0], ArrowRight: [5, 0], ArrowUp: [0, -5], ArrowDown: [0, 5] }[e.key]; if (move) { e.preventDefault(); choose(s.draftId); update(s.draftId, coordinate(s.xCoordinate + move[0]), coordinate(s.yCoordinate + move[1])); } }}>{s.rowLabel}{s.seatNumber}</button>)}
  </div></div></div>;
}
