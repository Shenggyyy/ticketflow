import type { Translator } from './i18n.ts';
import type { Event, Ticket } from './types.ts';

// Explicit authored copy for infra/demo-synthetic.ps1; no arbitrary business translation.
const fixtureName = 'Synthetic Demo Night';
const fixtureDescription = 'Local synthetic fixture. No real event or funds.';
export function demoEventCopy(t: Translator, event: Pick<Event, 'name' | 'description' | 'category'>) {
  return event.name === fixtureName && event.description === fixtureDescription && event.category === 'MUSIC'
    ? { name: t('demoEventName'), description: t('demoEventDescription') }
    : { name: event.name, description: event.description };
}
export function demoTicketEventName(t: Translator, ticket: Pick<Ticket, 'eventName' | 'venueName'>) {
  return ticket.eventName === fixtureName && ticket.venueName === 'Synthetic Demo Hall' ? t('demoEventName') : ticket.eventName;
}
