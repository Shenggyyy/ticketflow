export function money(amount: string, currency = 'CNY'): string {
  if (!/^\d+$/.test(amount)) throw new Error('Invalid minor-unit amount');
  const value = BigInt(amount);
  return currency + ' ' + new Intl.NumberFormat('en').format(value / 100n) + '.' + (value % 100n).toString().padStart(2, '0');
}
export function holdOperation(sessionId: string, seatIds: string[]) {
  return 'hold:' + sessionId + ':' + [...seatIds].sort((a, b) => BigInt(a) < BigInt(b) ? -1 : BigInt(a) > BigInt(b) ? 1 : 0).join(',');
}
export function remainingSeconds(deadline: string, serverTime: string, receivedAt: number, now = Date.now()) {
  return Math.max(0, Math.ceil((Date.parse(deadline) - Date.parse(serverTime) - (now - receivedAt)) / 1000));
}
export function sessionTime(start: string, timezone: string) {
  return new Intl.DateTimeFormat('en', { timeZone: timezone, dateStyle: 'medium', timeStyle: 'short' }).format(new Date(start)) + ' · ' + timezone;
}
