import { translator, type Language, type Translator } from './i18n.ts';
import shows from './catalog-shows.json' with { type: 'json' };
import type { Event, Ticket } from './types.ts';

type Listing = Pick<Event, 'name' | 'description' | 'category'>;

function featuredShow(event: Listing) {
  return shows.find(show => show.name === event.name && show.description === event.description && show.category === event.category);
}

// Match the original demo fixtures without overwriting custom descriptions or posters.
const fixtureName = 'Synthetic Demo Night';
const fixtureDescription = 'Local synthetic fixture. No real event or funds.';

// Fictional locations for the synthetic catalog. Never send these labels back to the API.
const demoVenues = [
  ['上海 · 云澜大剧院', 'Shanghai · Yunlan Grand Theatre'],
  ['北京 · 星河艺术中心', 'Beijing · Star River Arts Centre'],
  ['杭州 · 湖畔音乐厅', 'Hangzhou · Lakeside Concert Hall'],
  ['成都 · 锦城剧场', 'Chengdu · Jincheng Theatre'],
  ['广州 · 南岸演艺中心', 'Guangzhou · Southbank Arts Centre'],
  ['深圳 · 海湾音乐厅', 'Shenzhen · Bay Concert Hall'],
  ['南京 · 梧桐剧院', 'Nanjing · Wutong Theatre'],
  ['武汉 · 江畔艺术中心', 'Wuhan · Riverside Arts Centre'],
];

export function demoVenue(venueId: string, language: Language, event?: Listing) {
  const show = event && featuredShow(event);
  if (show) return language === 'en' ? show.venueEn : show.venue;
  const index = Number((BigInt(venueId) - 1n) % BigInt(demoVenues.length));
  return demoVenues[index][language === 'en' ? 1 : 0];
}

function concert(event: Listing) {
  if (event.category !== 'MUSIC') return;
  if (event.name === fixtureName && event.description === fixtureDescription) return 'demo';
  if (event.description !== '周末音乐会演示场。Synthetic weekend concert.') return;
  if (event.name === '星河 / Starlight') return 'starlight';
  if (event.name === '海风 / Sea Breeze') return 'seaBreeze';
}

export function demoPoster(event: Event) {
  const show = featuredShow(event);
  if (show) return `/shows/${show.photo}.jpg`;
  switch (concert(event)) {
    case 'starlight': return '/shows/7095737.jpg';
    case 'seaBreeze': return '/shows/1751731.jpg';
    case 'demo': return BigInt(event.id) % 2n ? '/shows/10550164.jpg' : '/shows/8448581.jpg';
    default: return null;
  }
}

export function demoEventCopy(language: Language, event: Listing) {
  const show = featuredShow(event);
  if (show && language === 'en') return { name: show.nameEn, description: show.descriptionEn };
  const t = translator(language);
  switch (concert(event)) {
    case 'starlight': return { name: t('starlightName'), description: t('starlightDescription') };
    case 'seaBreeze': return { name: t('seaBreezeName'), description: t('seaBreezeDescription') };
    case 'demo': return { name: t('demoEventName'), description: t('demoEventDescription') };
    default: return { name: event.name, description: event.description };
  }
}

export function demoTicketEventName(t: Translator, ticket: Pick<Ticket, 'eventName' | 'venueName'>) {
  return ticket.eventName === fixtureName && ticket.venueName === 'Synthetic Demo Hall' ? t('demoEventName') : ticket.eventName;
}
