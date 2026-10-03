import assert from 'node:assert/strict';
import { test } from 'node:test';
import { loadPreviews } from '../src/catalog.ts';
import type { Event, Seat, Session } from '../src/types.ts';

const events = Array.from({ length: 8 }, (_, i) => ({ id: String(i), name: 'Original', description: '', category: 'MUSIC', posterUrl: null, status: 'PUBLISHED' } satisfies Event));
const session = (eventId: string, startTime: string): Session => ({ id: eventId, eventId, venueId: '9', startTime, salesStartTime: '2026-01-01T00:00:00Z', salesEndTime: '2026-01-02T00:00:00Z', timezone: 'Asia/Shanghai', localStartTime: '', status: 'PUBLISHED' });
const seat = (amountMinor: string): Seat => ({ id: '1', sectionName: 'Original', rowLabel: 'A', seatNumber: '1', xCoordinate: 0, yCoordinate: 0, amountMinor, currency: 'CNY', status: 'AVAILABLE' });

test('catalog previews retain exact large prices and choose the earliest actual session', async () => {
  const values: unknown[] = [];
  await loadPreviews(events.slice(0, 1), async <T>(path: string) => (path.endsWith('/sessions') ? [session('later', '2026-10-04T00:00:00Z'), session('earlier', '2026-10-03T00:00:00Z')] : [seat('900719925474099399'), seat('900719925474099398')]) as T,
    (_id, value) => values.push(value), () => true);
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
