import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { apiZh, apiEn } from '../src/api-i18n.ts';
import { validDrafts, priceBody, demoTimes, type DraftSeat } from '../src/admin-model.ts';
const seat: DraftSeat = { draftId: '1', rowLabel: 'A', seatNumber: '1', positionInRow: 1, blockKey: 'main', xCoordinate: 40, yCoordinate: 50, enabled: true };
test('every real OpenAPI operation has authored bilingual display copy', () => {
  const contract = JSON.parse(readFileSync(new URL('../../docs/openapi.json', import.meta.url), 'utf8'));
  const keys = Object.values(contract.paths).flatMap(path => Object.values(path as Record<string, { operationId: string; summary: string }>).map(op => {
    const key = `api_${op.operationId}` as keyof typeof apiZh;
    assert.ok(apiZh[key]); assert.equal(apiEn[key], op.summary); return key;
  }));
  assert.deepEqual(keys.sort(), Object.keys(apiZh).sort());
});
test('draft validation rejects partial, duplicate and invalid topology before saving', () => {
  assert.equal(validDrafts([seat], []), true);
  assert.equal(validDrafts([seat, { ...seat, draftId: '2' }], []), false);
  assert.equal(validDrafts([seat], [{ ...seat, id: 'existing', sectionId: 's' }]), false);
  for (const change of [{ positionInRow: 1.5 }, { xCoordinate: -1 }, { yCoordinate: 1.2345 }, { rowLabel: '' }]) assert.equal(validDrafts([{ ...seat, ...change }], []), false);
});
test('admin price JSON preserves backend integer precision and rejects out-of-contract values', () => {
  assert.match(priceBody('Standard', '2305843009213693951', ['s']), /"amountMinor":2305843009213693951,/);
  for (const value of ['2305843009213693952', '1.5', '1e3', '-1', '1,"x":0']) assert.throws(() => priceBody('Standard', value, ['s']));
});
test('fresh synthetic times have an open sale window before the event', () => {
  const now = Date.parse('2026-10-03T00:00:00Z'), times = demoTimes(now);
  assert.ok(Date.parse(times.salesStartTime) < now && now < Date.parse(times.salesEndTime));
  assert.ok(Date.parse(times.salesEndTime) < Date.parse(times.startTime));
});
