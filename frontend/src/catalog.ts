import type { Event, Seat, Session } from './types.ts';

export type EventPreview = { sessions: Session[]; first: Session | null; price: { amount: string; currency: string } | null };
type PublicGet = <T>(path: string) => Promise<T>;

/** Prefer open sales, then upcoming sales, then closed sessions. */
export function sortSessions(sessions: Session[], now: number): Session[] {
  const rank = (item: Session) => {
    if (now >= Date.parse(item.salesEndTime)) return 2;
    return now < Date.parse(item.salesStartTime) ? 1 : 0;
  };
  return [...sessions].sort((a, b) => rank(a) - rank(b) || Date.parse(a.startTime) - Date.parse(b.startTime));
}

/** A missing preview or empty session list does not establish that sales have ended. */
export function sortEvents(events: Event[], previews: Record<string, EventPreview>, now: number): Event[] {
  const current: Event[] = [], ended: Event[] = [];
  for (const event of events) {
    const sessions = previews[event.id]?.sessions;
    if (sessions?.length && sessions.every(item => now >= Date.parse(item.salesEndTime))) ended.push(event);
    else current.push(event);
  }
  return current.concat(ended);
}

/** Bounded concurrency for the current, bounded public event page. Never request admin venue data. */
export async function loadPreviews(events: Event[], get: PublicGet, publish: (id: string, value: EventPreview) => void, alive: () => boolean, now = Date.now()) {
  let next = 0;
  await Promise.all(Array.from({ length: Math.min(3, events.length) }, async () => {
    while (alive() && next < events.length) {
      const event = events[next++];
      try {
        const sessions = await get<Session[]>(`/events/${event.id}/sessions`);
        if (!alive()) return;
        const first = sortSessions(sessions, now)[0] ?? null;
        let price: EventPreview['price'] = null;
        if (first) {
          try {
            const seats = await get<Seat[]>(`/sessions/${first.id}/seats`);
            const cheapest = seats.reduce<Seat | null>((best, seat) => !best || BigInt(seat.amountMinor) < BigInt(best.amountMinor) ? seat : best, null);
            if (cheapest) price = { amount: cheapest.amountMinor, currency: cheapest.currency };
          } catch { /* Preview failure cannot hide a published event or block booking. */ }
        }
        if (alive()) publish(event.id, { sessions, first, price });
      } catch { /* A user can still choose the event to retry its sessions with normal error feedback. */ }
    }
  }));
}
