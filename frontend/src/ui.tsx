import { useEffect, useRef, useState, type ReactNode } from 'react';
import { useI18n } from './i18n-react.tsx';
import { demoPoster } from './demo-copy.ts';
import type { Event } from './types.ts';

type IconName = 'ticket' | 'calendar' | 'pin' | 'arrow' | 'search' | 'clock' | 'check' | 'seat' | 'user' | 'close' | 'refresh' | 'lock';
const paths: Record<IconName, ReactNode> = {
  ticket: <><path d="M4 5h16v5a2 2 0 0 0 0 4v5H4v-5a2 2 0 0 0 0-4Z"/><path d="M15 5v3m0 3v2m0 3v3"/></>,
  calendar: <><rect x="3" y="5" width="18" height="16" rx="3"/><path d="M7 3v4m10-4v4M3 11h18m-14 5h3"/></>,
  pin: <><path d="M20 10c0 6-8 11-8 11S4 16 4 10a8 8 0 1 1 16 0Z"/><circle cx="12" cy="10" r="2.5"/></>,
  arrow: <path d="M5 12h14m-6-6 6 6-6 6"/>, search: <><circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 5 5"/></>,
  clock: <><circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/></>, check: <path d="m5 12 4 4L19 6"/>,
  seat: <><path d="M6 12V5a2 2 0 0 1 2-2h8a2 2 0 0 1 2 2v7M4 10v7h16v-7M7 17v4m10-4v4M4 13h16"/></>,
  user: <><circle cx="12" cy="8" r="4"/><path d="M4 21v-2a8 8 0 0 1 16 0v2"/></>, close: <path d="m6 6 12 12M6 18 18 6"/>,
  refresh: <><path d="M20 7v5h-5M4 17v-5h5"/><path d="M6 6a8 8 0 0 1 14 6M4 12a8 8 0 0 0 14 6"/></>,
  lock: <><rect x="5" y="10" width="14" height="11" rx="3"/><path d="M8 10V7a4 4 0 0 1 8 0v3m-4 5v2"/></>,
};
export function Icon({ name }: { name: IconName }) {
  return <svg className="icon" width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{paths[name]}</svg>;
}
const soundWaves = <svg className="poster-graphic" aria-hidden="true" viewBox="0 0 420 230" preserveAspectRatio="xMidYMid slice">
  <circle cx="285" cy="101" r="65" fill="var(--disc)"/>
  <g fill="none" stroke="currentColor">
    {Array.from({ length: 30 }, (_, i) => <path key={i}
      d={`M -10 ${116 + 5*i} C 100 ${-12 + 5*i} 137 ${277 - 4*i} 248 ${157 + 2*i} S 374 ${36 + 5*i} 440 ${114 - 3*i}`}/>)}
  </g>
</svg>;

/** Public poster only; original artwork remains available for missing or failed images. */
export function Poster({ event, index = 0 }: { event: Event; index?: number }) {
  const { category } = useI18n();
  const url = event.posterUrl && /^https:\/\//i.test(event.posterUrl) ? event.posterUrl : demoPoster(event);
  const [failed, setFailed] = useState<string | null>(null);
  return <div className={`event-art tone-${index % 3}`}>
    <span>{category(event.category)}</span>
    {url && url !== failed ? <img src={url} alt="" loading="lazy" referrerPolicy="no-referrer" onError={() => setFailed(url)}/> : soundWaves}
  </div>;
}
export function Empty({ title, hint, children, loading = false }: { title: string; hint?: string; children?: ReactNode; loading?: boolean }) {
  return <div className={`empty panel ${loading ? 'loading' : ''}`} aria-live={loading ? 'polite' : undefined}><div className="empty-icon"><Icon name="ticket"/></div><h3>{title}</h3>{hint && <p>{hint}</p>}{children}</div>;
}
export function Steps({ step }: { step: number }) {
  const { t } = useI18n();
  return <ol className="steps" aria-label={t('bookingSteps')}>{(['stepSeats', 'stepOrder', 'stepPayment', 'stepTickets'] as const).map((label, index) => <li key={label} className={index < step ? 'complete' : index === step ? 'current' : ''} aria-current={index === step ? 'step' : undefined}><span>{index < step ? <Icon name="check"/> : index + 1}</span>{t(label)}</li>)}</ol>;
}
export function CredentialPanel({ children, onClose, returnFocus }: { children: ReactNode; onClose: () => void; returnFocus: HTMLElement | null }) {
  // Keep this panel mounted when the locale changes: the credential and Blob URL remain in memory.
  const ref = useRef<HTMLElement>(null);
  const close = useRef(onClose); close.current = onClose;
  const opener = useRef(returnFocus); opener.current = returnFocus;
  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null;
    ref.current?.querySelector<HTMLButtonElement>('button')?.focus();
    const keyboard = (event: KeyboardEvent) => {
      if (event.key === 'Escape') { event.preventDefault(); close.current(); }
    };
    document.addEventListener('keydown', keyboard);
    return () => { document.removeEventListener('keydown', keyboard); (opener.current ?? previous)?.focus(); };
  }, []);
  return <section ref={ref} className="panel ticket-detail" aria-label={useI18n().t('ticketCredential')}>{children}</section>;
}
