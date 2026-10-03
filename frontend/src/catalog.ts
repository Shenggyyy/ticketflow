import type { Event, Seat, Session } from './types.ts';

export type EventPreview = { sessions: Session[]; first: Session | null; price: { amount: string; currency: string } | null };
type PublicGet = <T>(path: string) => Promise<T>;
/** Bounded concurrency for the current, bounded public event page. Never request admin venue data. */
export async function loadPreviews(events: Event[], get: PublicGet, publish: (id: string, value: EventPreview) => void, alive: () => boolean) {
  let next = 0;
  await Promise.all(Array.from({ length: Math.min(3, events.length) }, async () => {
    while (alive() && next < events.length) {
      const event = events[next++];
      try {
        const sessions = await get<Session[]>(`/events/${event.id}/sessions`);
        if (!alive()) return;
        const first = [...sessions].sort((a, b) => Date.parse(a.startTime) - Date.parse(b.startTime))[0] ?? null;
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
