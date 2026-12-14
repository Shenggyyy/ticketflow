import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync } from 'node:fs';
import shows from '../src/catalog-shows.json' with { type: 'json' };
import { categoryText, en, zh, translator, readLanguage, saveLanguage, languageStorageKey, errorKeys, errorText, statusText, type TranslationKey } from '../src/i18n.ts';
import { money, sessionSchedule, sessionTime } from '../src/format.ts';
import { demoEventCopy, demoPoster, demoTicketEventName, demoVenue } from '../src/demo-copy.ts';

test('both dictionaries cover every key and the same interpolation placeholders', () => {
  assert.deepEqual(Object.keys(zh).sort(), Object.keys(en).sort());
  for (const key of Object.keys(zh) as TranslationKey[]) {
    assert.ok(zh[key].trim()); assert.ok(en[key].trim());
    assert.deepEqual(zh[key].match(/\{\w+\}/g)?.sort() ?? [], en[key].match(/\{\w+\}/g)?.sort() ?? []);
  }
  assert.equal(translator('zh-CN')('welcome', { name: 'Original {name}' }), '欢迎，Original {name}');
});
test('recognized category labels localize without translating free-form business categories', () => {
  assert.equal(categoryText(translator('zh-CN'), 'MUSIC'), '音乐');
  assert.equal(categoryText(translator('en'), 'MUSIC'), 'Music');
  for (const language of ['zh-CN', 'en'] as const) assert.equal(categoryText(translator(language), 'Original category 原文'), 'Original category 原文');
});
test('authored demo copy is limited to the exact synthetic fixture and leaves source data intact', () => {
  const event = { name: 'Synthetic Demo Night', description: 'Local synthetic fixture. No real event or funds.', category: 'MUSIC' };
  const original = { ...event };
  assert.equal(demoEventCopy('zh-CN', event).name, '合成演示之夜');
  assert.equal(demoEventCopy('en', event).description, event.description);
  assert.deepEqual(event, original);
  assert.deepEqual(demoEventCopy('zh-CN', { ...event, description: 'Different business content' }), { name: event.name, description: 'Different business content' });
  assert.equal(demoTicketEventName(translator('zh-CN'), { eventName: event.name, venueName: 'Synthetic Demo Hall' }), '合成演示之夜');
  assert.equal(demoTicketEventName(translator('zh-CN'), { eventName: event.name, venueName: 'Other venue' }), event.name);
});
test('only the language preference is persisted, with safe defaults when storage is blocked', () => {
  const entries = new Map<string, string>([['access-token', 'untouched']]);
  const storage = { getItem: (key: string) => entries.get(key) ?? null, setItem: (key: string, value: string) => { entries.set(key, value); } };
  assert.equal(readLanguage(storage), 'zh-CN'); saveLanguage('en', storage); assert.equal(readLanguage(storage), 'en');
  assert.deepEqual([...entries], [['access-token', 'untouched'], [languageStorageKey, 'en']]);
  entries.set(languageStorageKey, 'unsupported'); assert.equal(readLanguage(storage), 'zh-CN');
  assert.equal(readLanguage({ getItem: () => { throw new Error('blocked'); } }), 'zh-CN');
  assert.doesNotThrow(() => saveLanguage('en', { setItem: () => { throw new Error('blocked'); } }));
});
test('known errors localize safely and unknown errors retain only a valid request ID', () => {
  for (const code of Object.keys(errorKeys)) for (const language of ['zh-CN', 'en'] as const) {
    const t = translator(language); assert.equal(errorText(t, { code }), t(errorKeys[code]));
  }
  const unknown = { code: 'private SQL', requestId: 'request_123', message: 'password=secret' };
  for (const language of ['zh-CN', 'en'] as const) {
    const t = translator(language), text = errorText(t, unknown);
    assert.ok(text.includes(t('errorGeneric')) && text.includes('request_123')); assert.ok(!text.includes('private') && !text.includes('secret'));
    assert.equal(errorText(t, { code: '__proto__', requestId: 'bad <secret>' }), t('errorGeneric'));
    assert.equal(statusText(t, '__proto__'), t('statusUnknown'));
  }
  assert.match(errorText(translator('zh-CN'), { code: 'RATE_LIMITED', retryAfter: 60 }), /60 秒/);
  assert.match(errorText(translator('en'), { code: 'RATE_LIMITED', retryAfter: 60 }), /60 seconds/);
});
test('localized CNY formatting preserves exact integer minor units beyond Number precision', () => {
  for (const locale of ['zh-CN', 'en-GB']) {
    assert.equal(money('900719925474099312', 'CNY', locale), 'CNY 9,007,199,254,740,993.12');
    assert.equal(money('2305843009213693951', 'CNY', locale), 'CNY 23,058,430,092,136,939.51');
    assert.equal(money('1', 'CNY', locale), 'CNY 0.01'); assert.equal(money('0', 'CNY', locale), 'CNY 0.00');
  }
});
test('localized dates retain the session timezone across a UTC date boundary', () => {
  const time = '2026-10-03T23:30:00Z', zone = 'Asia/Shanghai';
  const chinese = sessionTime(time, zone, 'zh-CN'), english = sessionTime(time, zone, 'en-GB');
  assert.ok(chinese.includes('2026年10月4日') && chinese.includes('07:30'));
  assert.ok(english.includes('4 Oct 2026') && english.includes('07:30'));
  assert.ok(!chinese.includes(zone) && !english.includes(zone)); assert.notEqual(chinese, english);
});
test('session dates and same-day sales render in the session timezone in both languages', () => {
  const args = ['2026-10-04T04:02:00Z', '2026-10-03T04:01:00Z', '2026-10-03T05:02:00Z', 'Asia/Shanghai'] as const;
  assert.deepEqual(sessionSchedule(...args, 'zh-CN'), {
    month: '2026年10月', day: '04', weekday: '周日', time: '12:02',
    salesStart: '10月3日 12:01', salesEnd: '13:02',
  });
  assert.deepEqual(sessionSchedule(...args, 'en-GB'), {
    month: 'Oct 2026', day: '04', weekday: 'Sun', time: '12:02',
    salesStart: '3 Oct 12:01', salesEnd: '13:02',
  });
});
test('a local midnight boundary repeats the closing date even on the same UTC day', () => {
  const sale = sessionSchedule('2026-10-04T04:02:00Z', '2026-10-03T15:59:00Z', '2026-10-03T16:00:00Z', 'Asia/Shanghai', 'zh-CN');
  assert.equal(sale.salesStart, '10月3日 23:59');
  assert.equal(sale.salesEnd, '10月4日 00:00');
});
test('year boundaries preserve both years and disambiguate a prior-year sale', () => {
  const show = '2027-01-01T11:30:00Z', from = '2026-12-31T15:59:00Z';
  const crossing = sessionSchedule(show, from, '2026-12-31T16:01:00Z', 'Asia/Shanghai', 'en-GB');
  assert.equal(crossing.salesStart, '31 Dec 2026 23:59');
  assert.equal(crossing.salesEnd, '1 Jan 2027 00:01');
  const earlier = sessionSchedule(show, from, '2026-12-31T16:00:00Z', 'UTC', 'zh-CN');
  assert.equal(earlier.salesStart, '2026年12月31日 15:59');
  assert.equal(earlier.salesEnd, '16:00');
});
test('demo venue labels are localized and stable for IDs beyond Number precision', () => {
  assert.equal(demoVenue('1', 'zh-CN'), '上海 · 云澜大剧院');
  assert.equal(demoVenue('1', 'en'), 'Shanghai · Yunlan Grand Theatre');
  assert.equal(demoVenue('2', 'zh-CN'), '北京 · 星河艺术中心');
  assert.equal(demoVenue('9007199254740993', 'zh-CN'), demoVenue('1', 'zh-CN'));
  assert.notEqual(demoVenue('9007199254740992', 'en'), demoVenue('9007199254740993', 'en'));
});
test('published showcase names, venues, categories and local pictures stay in sync', () => {
  assert.equal(new Set(shows.map(show => show.name)).size, shows.length);
  assert.equal(new Set(shows.map(show => show.photo)).size, shows.length);
  for (const show of shows) {
    const event = { ...show, id: '501', posterUrl: null, status: 'PUBLISHED' };
    const poster = demoPoster(event);
    assert.ok(poster && existsSync(new URL('../public' + poster, import.meta.url)));
    assert.equal(demoEventCopy('zh-CN', event).name, show.name);
    assert.equal(demoEventCopy('en', event).name, show.nameEn);
    assert.equal(demoVenue('905', 'zh-CN', event), show.venue);
    assert.equal(demoVenue('905', 'en', event), show.venueEn);
    assert.notEqual(categoryText(translator('zh-CN'), show.category), show.category);
    const other = { ...event, description: 'Different performance' };
    assert.equal(demoPoster(other), null);
    assert.equal(demoEventCopy('en', other).name, show.name);
  }
});
