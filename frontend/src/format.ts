export function money(amount: string, currency = 'CNY', locale = 'en-GB'): string {
  if (!/^\d+$/.test(amount)) throw new Error('Invalid minor-unit amount');
  const value = BigInt(amount);
  // Assemble localized currency parts without converting the minor-unit integer to Number.
  const parts = new Intl.NumberFormat(locale, { style: 'currency', currency, currencyDisplay: 'code', minimumFractionDigits: 2, maximumFractionDigits: 2 }).formatToParts(0n);
  const integer = new Intl.NumberFormat(locale).format(value / 100n);
  let inserted = false;
  return parts.map(part => {
    if (part.type === 'integer' || part.type === 'group') { if (inserted) return ''; inserted = true; return integer; }
    if (part.type === 'fraction') return (value % 100n).toString().padStart(2, '0');
    return part.value;
  }).join('').replace(/\u00a0/g, ' ');
}
export function holdOperation(sessionId: string, seatIds: string[]) {
  return 'hold:' + sessionId + ':' + [...seatIds].sort((a, b) => BigInt(a) < BigInt(b) ? -1 : BigInt(a) > BigInt(b) ? 1 : 0).join(',');
}
export function remainingSeconds(deadline: string, serverTime: string, receivedAt: number, now = Date.now()) {
  return Math.max(0, Math.ceil((Date.parse(deadline) - Date.parse(serverTime) - (now - receivedAt)) / 1000));
}
export function sessionTime(start: string, timezone: string, locale = 'en-GB') {
  return new Intl.DateTimeFormat(locale, { timeZone: timezone, dateStyle: 'medium', timeStyle: 'short' }).format(new Date(start)) + ' · ' + timezone;
}
