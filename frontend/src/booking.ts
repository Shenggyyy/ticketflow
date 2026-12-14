import { ApiClient, ApiError } from './api.ts';
import { sessionTime } from './format.ts';
import type { Attempt, Hold, Order } from './types.ts';

export type Option = {
  optionId: string; sessionId: string; eventName: string; startTime: string; timezone: string;
  seatIds: string[]; labels: string[]; totalAmountMinor: string; currency: 'CNY'; hold: Hold | null;
};
type Reply = { reply: string; steps: string[]; cards: Option[] };

const isId = (value: unknown) => typeof value === 'string' && /^[1-9]\d{0,18}$/.test(value);
const isMoney = (value: unknown) => typeof value === 'string' && /^\d{1,19}$/.test(value);
const isTextList = (value: unknown): value is string[] => Array.isArray(value) && value.every(item => typeof item === 'string');

function matches(card: Option, snapshot: Hold | Order) {
  return isId(snapshot.id) && snapshot.sessionId === card.sessionId &&
    snapshot.items.length === card.seatIds.length &&
    card.seatIds.every(id => snapshot.items.some(item => item.sessionSeatId === id)) &&
    snapshot.items.every(item => isMoney(item.unitAmountMinor) && item.currency === card.currency) &&
    snapshot.items.reduce((sum, item) => sum + BigInt(item.unitAmountMinor), 0n).toString() === card.totalAmountMinor;
}

export function readReply(value: unknown): Reply {
  const result = value as Reply;
  if (typeof result?.reply !== 'string' || !isTextList(result.steps) || !Array.isArray(result.cards) || result.cards.length > 3)
    throw new Error('Invalid reply');
  for (const card of result.cards) {
    if (typeof card.optionId !== 'string' || !isId(card.sessionId) || typeof card.eventName !== 'string' ||
        typeof card.startTime !== 'string' || typeof card.timezone !== 'string' ||
        !isTextList(card.seatIds) || card.seatIds.length < 1 || card.seatIds.length > 4 || !card.seatIds.every(isId) ||
        new Set(card.seatIds).size !== card.seatIds.length || !isTextList(card.labels) || card.labels.length !== card.seatIds.length ||
        !isMoney(card.totalAmountMinor) || card.currency !== 'CNY') throw new Error('Invalid seat option');
    sessionTime(card.startTime, card.timezone);
    if (card.hold !== null) {
      if (!matches(card, card.hold) || typeof card.hold.status !== 'string' || !Number.isFinite(Date.parse(card.hold.serverTime)))
        throw new Error('Invalid hold');
      sessionTime(card.hold.expiresAt, card.timezone);
    }
  }
  return result;
}

/** Called exclusively from the purchase button. Check the displayed group against Java before both writes. */
export async function confirmPurchase(api: ApiClient, actor: string, card: Option) {
  api.requireUser(actor);
  if (card.hold?.status !== 'ACTIVE' || !isId(card.hold.id)) throw new ApiError(409, 'HOLD_INACTIVE', 'No active hold');
  const hold = await api.get<Hold>(`/holds/${card.hold.id}`);
  api.requireUser(actor);
  if (hold.id !== card.hold.id || !matches(card, hold)) throw new ApiError(409, 'HOLD_INVENTORY_CHANGED', 'Hold changed');
  if (hold.status === 'CONVERTED') return;
  if (hold.status !== 'ACTIVE') throw new ApiError(409, 'HOLD_INACTIVE', 'No active hold');

  // Repeating the same hold ID returns the single existing order after a lost response.
  const order = await api.write<Order>('/orders', { holdId: hold.id });
  api.requireUser(actor);
  if (order.holdId !== hold.id || order.totalAmountMinor !== card.totalAmountMinor || order.currency !== card.currency || !matches(card, order))
    throw new ApiError(409, 'HOLD_INVENTORY_CHANGED', 'Order changed');
  if (order.status === 'PAID') return;
  if (order.status !== 'PENDING_PAYMENT') throw new ApiError(409, 'ORDER_INACTIVE', 'Order inactive');

  const operation = `payment:${order.id}:confirm`;
  const attempt = await api.write<Attempt>(`/payments/${order.id}/confirm`, undefined, api.key(operation));
  api.requireUser(actor);
  if (attempt?.orderId !== order.id || attempt.status !== 'SUCCEEDED' || attempt.amountMinor !== card.totalAmountMinor || attempt.currency !== card.currency)
    throw new ApiError(0, 'NETWORK_UNCONFIRMED', 'Payment unconfirmed');
  api.forgetKey(operation);
}
