import { createContext, useContext, useEffect, useState, type ReactNode } from 'react';
import { categoryText, locales, readLanguage, saveLanguage, statusText, translator, type Language } from './i18n.ts';
import { money, sessionTime } from './format.ts';
import { demoEventCopy, demoTicketEventName } from './demo-copy.ts';
import type { Event, Ticket } from './types.ts';

function useLanguageState() {
  const [language, updateLanguage] = useState<Language>(readLanguage);
  const t = translator(language);
  useEffect(() => { document.documentElement.lang = language; document.title = translator(language)('pageTitle'); }, [language]);
  return {
    language, t,
    setLanguage: (next: Language) => { updateLanguage(next); saveLanguage(next); },
    money: (amount: string, currency = 'CNY') => money(amount, currency, locales[language]),
    sessionTime: (start: string, timezone: string) => sessionTime(start, timezone, locales[language]),
    status: (value: string) => statusText(t, value),
    category: (value: string) => categoryText(t, value),
    eventCopy: (event: Event) => demoEventCopy(language, event),
    ticketEventName: (ticket: Ticket) => demoTicketEventName(t, ticket),
  };
}
const I18nContext = createContext<ReturnType<typeof useLanguageState> | null>(null);
export function I18nProvider({ children }: { children: ReactNode }) {
  const value = useLanguageState();
  return <I18nContext.Provider value={value}>{children}</I18nContext.Provider>;
}
export function useI18n() {
  const value = useContext(I18nContext);
  if (!value) throw new Error('I18nProvider is required');
  return value;
}
