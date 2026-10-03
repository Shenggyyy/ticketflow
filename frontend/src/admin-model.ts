export type Venue = { id: string; name: string; address: string; timezone: string };
export type PhysicalSeat = { id: string; sectionId: string; rowLabel: string; seatNumber: string; positionInRow: number; blockKey: string; xCoordinate: number; yCoordinate: number; enabled: boolean };
export type Section = { id: string; name: string; displayOrder: number; seats: PhysicalSeat[] };
export type Layout = { venue: Venue; sections: Section[] };
export type Price = { id: string; name: string; amountMinor: string; currency: string; sectionIds: string[] };
export type DraftSeat = Omit<PhysicalSeat, 'id' | 'sectionId'> & { draftId: string };
export function validDrafts(drafts: DraftSeat[], saved: PhysicalSeat[]): boolean {
  if (!drafts.length || drafts.length > 100) return false;
  const numbers = new Set(saved.map(s => JSON.stringify([s.rowLabel, s.seatNumber])));
  const positions = new Set(saved.map(s => JSON.stringify([s.rowLabel, s.positionInRow])));
  for (const s of drafts) {
    if (!s.rowLabel.trim() || s.rowLabel.length > 16 || !s.seatNumber.trim() || s.seatNumber.length > 16 || !s.blockKey.trim() || s.blockKey.length > 40 || !Number.isInteger(s.positionInRow) || s.positionInRow < 1 || s.positionInRow > 10000) return false;
    if ([s.xCoordinate, s.yCoordinate].some(value => !Number.isFinite(value) || value < 0 || value > 10000 || Math.abs(value * 1000 - Math.round(value * 1000)) > 0.000001)) return false;
    const number = JSON.stringify([s.rowLabel, s.seatNumber]), position = JSON.stringify([s.rowLabel, s.positionInRow]);
    if (numbers.has(number) || positions.has(position)) return false;
    numbers.add(number); positions.add(position);
  }
  return true;
}
export function priceBody(name: string, amount: string, sectionIds: string[]): string {
  if (!/^\d{1,19}$/.test(amount) || BigInt(amount) > 2305843009213693951n || !sectionIds.length) throw new Error('Invalid price');
  // Emit an exact JSON integer for the existing backend Long contract, without Number rounding.
  return JSON.stringify({ name, amountMinor: null, currency: 'CNY', sectionIds }).replace('"amountMinor":null', '"amountMinor":' + BigInt(amount).toString());
}
export function demoTimes(now = Date.now()) {
  return { startTime: new Date(now + 172800000).toISOString(), salesStartTime: new Date(now - 60000).toISOString(), salesEndTime: new Date(now + 86400000).toISOString() };
}
