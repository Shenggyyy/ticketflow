import assert from 'node:assert/strict';
import { test } from 'node:test';
import { loadPreviews, sortEvents, sortSessions, type EventPreview } from '../src/catalog.ts';
import type { Event, Seat, Session } from '../src/types.ts';

const events = Array.from({ length: 8 }, (_, i) => ({ id: String(i), name: 'Original', description: '', category: 'MUSIC', posterUrl: null, status: 'PUBLISHED' } satisfies Event));
const session = (eventId: string, startTime: string): Session => ({ id: eventId, eventId, venueId: '9', startTime, salesStartTime: '2026-01-01T00:00:00Z', salesEndTime: '2026-01-02T00:00:00Z', timezone: 'Asia/Shanghai', localStartTime: '', status: 'PUBLISHED' });
const seat = (amountMinor: string): Seat => ({ id: '1', sectionName: 'Original', rowLabel: 'A', seatNumber: '1', xCoordinate: 0, yCoordinate: 0, amountMinor, currency: 'CNY', status: 'AVAILABLE' });

const now = Date.parse('2026-10-01T12:00:00Z');
const expired = { ...session('expired', '2026-10-01T13:00:00Z'), salesEndTime: '2026-10-01T12:00:00Z' };
const upcoming = { ...session('upcoming', '2026-10-02T13:00:00Z'), salesStartTime: '2026-10-01T13:00:00Z', salesEndTime: '2026-10-02T12:00:00Z' };
const open = { ...session('open', '2026-10-03T13:00:00Z'), salesStartTime: '2026-10-01T12:00:00Z', salesEndTime: '2026-10-03T12:00:00Z' };

test('sale windows include their start and exclude their end, with earlier shows first in each group', () => {
  const later = (item: Session) => ({ ...item, id: item.id + '-later', startTime: item.startTime.replace('13:00', '15:00') });
  const sessions = [later(expired), later(upcoming), later(open), expired, upcoming, open];
  const original = sessions.slice();
  assert.deepEqual(sortSessions(sessions, now).map(item => item.id),
    ['open', 'open-later', 'upcoming', 'upcoming-later', 'expired', 'expired-later']);
  assert.deepEqual(sessions, original);
  assert.deepEqual(sortSessions([expired, upcoming], now), [upcoming, expired]);
  assert.deepEqual(sortSessions([open, upcoming, expired], Date.parse('2026-11-01T00:00:00Z')), [expired, upcoming, open]);
});

test('only events with confirmed closed sales move to the end, preserving order in both groups', () => {
  const preview = (...sessions: Session[]): EventPreview => ({ sessions, first: sessions[0] ?? null, price: null });
  const previews = {
    '0': preview(expired), '1': preview(expired, upcoming), '3': preview(expired, expired),
    '4': preview(), '5': preview(expired, open), '6': preview(upcoming), '7': preview(open),
  };
  const original = events.slice();
  assert.deepEqual(sortEvents(events, previews, now).map(event => event.id), ['1', '2', '4', '5', '6', '7', '0', '3']);
  assert.deepEqual(events, original);
});

test('preview date and price come from the same on-sale session', async () => {
  const paths: string[] = [], values: EventPreview[] = [];
  await loadPreviews(events.slice(0, 1), async <T>(path: string) => {
    paths.push(path);
    return (path.endsWith('/sessions') ? [expired, upcoming, open] : [seat('18000'), seat('12000')]) as T;
  }, (_id, value) => values.push(value), () => true, now);
  assert.deepEqual(paths, ['/events/0/sessions', '/sessions/open/seats']);
  assert.equal(values[0].first, open);
  assert.deepEqual(values[0].price, { amount: '12000', currency: 'CNY' });
});

test('catalog previews retain exact large prices and choose the earliest historical session', async () => {
  const values: unknown[] = [];
  await loadPreviews(events.slice(0, 1), async <T>(path: string) => (path.endsWith('/sessions') ? [session('later', '2026-10-04T00:00:00Z'), session('earlier', '2026-10-03T00:00:00Z')] : [seat('900719925474099399'), seat('900719925474099398')]) as T,
    (_id, value) => values.push(value), () => true, now);
  assert.equal((values[0] as { first: Session }).first.id, 'earlier');
  assert.deepEqual((values[0] as { price: unknown }).price, { amount: '900719925474099398', currency: 'CNY' });
  assert.equal(events[0].name, 'Original');
});
test('preview work is bounded and a failed image-independent price query does not hide its session', async () => {
  let running = 0, peak = 0;
  const published = new Map();
  await loadPreviews(events, async <T>(path: string) => {
    running++; peak = Math.max(peak, running);
    await new Promise(resolve => setTimeout(resolve, 2)); running--;
    if (path.endsWith('/seats')) throw new Error('Unavailable');
    return [session(path.split('/')[2], '2026-10-03T00:00:00Z')] as T;
  }, (id, value) => published.set(id, value), () => true);
  assert.ok(peak <= 3); assert.equal(published.size, 8);
  assert.equal(published.get('0').price, null); assert.equal(published.get('0').first.venueId, '9');
});
test('discarded catalog requests never publish stale previews', async () => {
  let alive = true, published = 0, requested = 0;
  await loadPreviews(events, async <T>() => { requested++; alive = false; return [] as T; }, () => published++, () => alive);
  assert.equal(published, 0); assert.ok(requested <= 3);
});
