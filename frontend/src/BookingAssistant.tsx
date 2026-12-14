import { useEffect, useRef, useState } from 'react';
import { ApiClient, ApiError } from './api.ts';
import { confirmPurchase, readReply, type Option } from './booking.ts';
import { remainingSeconds } from './format.ts';
import { useI18n } from './i18n-react.tsx';
import { errorText, type TranslationKey } from './i18n.ts';
import { Icon } from './ui.tsx';
import './booking.css';

type Turn = { message: string; reply: string; steps: string[] };
type Progress = 'assistantPending' | 'assistantCheckout' | 'assistantReleasing';
const tools: Record<string, TranslationKey> = {
  search_events: 'assistantSearch', find_seat_options: 'assistantOptions', hold_seats: 'assistantHold',
  get_hold: 'assistantCheck', release_hold: 'assistantRelease', list_my_orders: 'orders', list_my_tickets: 'tickets',
};

export function BookingAssistant({ api, actor, now, onPaid }: {
  api: ApiClient; actor: string; now: number; onPaid: () => void;
}) {
  const { t, language, sessionTime, money, status } = useI18n();
  const [conversationId, startConversation] = useState(() => crypto.randomUUID());
  const [draft, setDraft] = useState('');
  const [history, setHistory] = useState<Turn[]>([]);
  const [cards, setCards] = useState<Option[]>([]);
  const [receivedAt, setReceivedAt] = useState(0);
  const [pending, setPending] = useState<Progress | null>(null);
  const [step, setStep] = useState<TranslationKey | null>(null);
  const [failure, setFailure] = useState<ApiError | null>(null);
  const [notice, setNotice] = useState<TranslationKey | null>(null);
  const lock = useRef(false);
  const request = useRef<AbortController | null>(null);
  const log = useRef<HTMLDivElement>(null);
  useEffect(() => () => request.current?.abort(), []);

  function showLatest() {
    const container = log.current;
    const reply = container?.lastElementChild?.querySelector<HTMLElement>('.assistant-reply');
    // A long reply should open at its first line, without scrolling the page.
    if (container && reply) container.scrollTop = reply.offsetTop - 8;
  }
  useEffect(showLatest, [history]);

  async function run(progress: Progress, action: () => Promise<void>) {
    if (lock.current) return;
    lock.current = true;
    setPending(progress); setFailure(null); setNotice(null);
    try { await action(); }
    catch (error) {
      setFailure(error instanceof ApiError && (progress !== 'assistantPending' || error.status === 429)
        ? error : new ApiError(0, progress === 'assistantPending' ? 'CHAT_FAILED' : 'NETWORK_UNCONFIRMED', 'Request unavailable'));
    } finally { lock.current = false; request.current = null; setPending(null); setStep(null); }
  }

  function send(message: string, fromInput = false, optionId?: string) {
    if (!message) return;
    void run('assistantPending', async () => {
      request.current = new AbortController();
      const payload = optionId === undefined ? { message } : { action: 'hold' as const, optionId };
      const result = readReply(await api.chat(actor,
        { conversationId, language: language === 'en' ? 'en' : 'zh', ...payload },
        name => setStep(Object.hasOwn(tools, name) ? tools[name] : null),
        request.current.signal,
      ));
      setHistory(old => [...old.slice(-19), { message, reply: result.reply, steps: result.steps }]);
      setCards(result.cards); setReceivedAt(Date.now());
      if (fromInput) setDraft('');
    });
  }

  function finish(card: Option, purchase: boolean) {
    const hold = card.hold;
    if (!hold || hold.status !== 'ACTIVE') return;
    void run(purchase ? 'assistantCheckout' : 'assistantReleasing', async () => {
      api.requireUser(actor);
      if (purchase) await confirmPurchase(api, actor, card);
      else await api.write<void>(`/holds/${hold.id}`, undefined, undefined, 'DELETE');
      api.requireUser(actor);
      setCards([]); startConversation(crypto.randomUUID());
      setNotice(purchase ? 'paidNotice' : 'assistantReleased');
      if (purchase) onPaid();
    });
  }

  return <details className="assistant panel" onToggle={event => { if (event.currentTarget.open) showLatest(); }}>
    <summary><Icon name="seat"/>{t('assistant')}<Icon name="arrow"/></summary>
    <p className="muted">{t('assistantHint')}</p>
    <div className="assistant-shortcuts">
      <button type="button" disabled={!!pending} onClick={() => send(t('assistantHelp'))}>{t('assistantHelp')}</button>
      <button type="button" disabled={!!pending} onClick={() => send(t('assistantSuggest'))}><Icon name="ticket"/>{t('assistantSuggest')}</button>
    </div>
    <div ref={log} className="assistant-log" role="log" tabIndex={history.length ? 0 : undefined} aria-label={t('assistant')}>
      {history.map(({ message, reply, steps }, i) => <div key={i}>
        <p className="assistant-ask">{message}</p>
        <p className="assistant-reply">{reply}</p>
        {steps.length > 0 && <ol aria-label={t('assistantSteps')}>
          {steps.filter(tool => Object.hasOwn(tools, tool)).map((tool, j) =>
            <li key={j}><Icon name="check"/>{t(tools[tool])}</li>)}
        </ol>}
      </div>)}
    </div>
    {pending === 'assistantPending' && <p role="status" className="assistant-progress">
      <Icon name="clock"/>{step ? t('assistantStep', { label: t(step) }) : t(pending)}
    </p>}
    <form onSubmit={e => { e.preventDefault(); send(draft.trim(), true); }}>
      <input aria-label={t('assistantInput')} placeholder={t('assistantExample')} maxLength={500} autoComplete="off"
        disabled={!!pending} value={draft} onChange={e => setDraft(e.target.value)}/>
      <button className="primary" disabled={!!pending || !draft.trim()}>{t('assistantSend')}<Icon name="arrow"/></button>
    </form>
    <div className="assistant-options">
      {cards.map((card, index) => {
        const number = index + 1, { hold } = card;
        const seconds = hold ? remainingSeconds(hold.expiresAt, hold.serverTime, receivedAt, Math.max(receivedAt, now)) : 0;
        return <article key={card.optionId}>
          <span className="eyebrow">{t('assistantOption', { number })} · {t('bookingEyebrow', { id: card.sessionId })}</span>
          <h3>{card.eventName}</h3>
          <p><Icon name="calendar"/>{sessionTime(card.startTime, card.timezone)}</p>
          <p><Icon name="seat"/>{card.labels.join(' · ')}</p>
          <div className="assistant-total">{t('total')}<strong>{money(card.totalAmountMinor, card.currency)}</strong></div>
          {!hold ? <button disabled={!!pending} onClick={() => send(t('assistantChoose', { number }), false, card.optionId)}>{t('assistantHoldCard')}</button>
            : hold.status !== 'ACTIVE' ? <p>{status(hold.status)}</p>
            : seconds === 0 ? <p>{t('bookingExpired')}</p> : <>
              <div className="assistant-remaining">
                <Icon name="clock"/>{t('timeLeft')}
                <strong aria-label={t('countdown')}>{Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}</strong>
              </div>
              <small>{t('deadline')} · {sessionTime(hold.expiresAt, card.timezone)}</small>
              <div className="assistant-actions">
                <button className="primary" disabled={!!pending} onClick={() => finish(card, true)}>{t('assistantConfirm')}</button>
                <button disabled={!!pending} onClick={() => finish(card, false)}>{t('assistantCancel')}</button>
              </div>
              <small>{t('simulationHint')}</small>
            </>}
        </article>;
      })}
    </div>
    {pending && pending !== 'assistantPending' && <p role="status" className="assistant-progress"><Icon name="clock"/>{t(pending)}</p>}
    {notice && <p role="status" className="message success">{t(notice)}</p>}
    {failure && <p role="alert" className="message error">{failure.code === 'CHAT_FAILED' ? t('assistantError') : errorText(t, failure)}</p>}
  </details>;
}
