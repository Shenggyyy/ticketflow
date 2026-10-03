import { test } from 'node:test';
import assert from 'node:assert/strict';
import { categoryText, en, zh, translator, readLanguage, saveLanguage, languageStorageKey, errorKeys, errorText, statusText, type TranslationKey } from '../src/i18n.ts';
import { money, sessionTime } from '../src/format.ts';
import { demoEventCopy, demoTicketEventName } from '../src/demo-copy.ts';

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
  assert.equal(demoEventCopy(translator('zh-CN'), event).name, '合成演示之夜');
  assert.equal(demoEventCopy(translator('en'), event).description, event.description);
  assert.deepEqual(event, original);
  assert.deepEqual(demoEventCopy(translator('zh-CN'), { ...event, description: 'Different business content' }), { name: event.name, description: 'Different business content' });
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
  assert.ok(chinese.endsWith(zone) && english.endsWith(zone)); assert.notEqual(chinese, english);
});
