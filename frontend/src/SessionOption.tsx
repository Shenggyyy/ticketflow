import { useMemo } from 'react';
import { sessionSchedule } from './format.ts';
import { locales } from './i18n.ts';
import { useI18n } from './i18n-react.tsx';
import type { Session } from './types.ts';
import { Icon } from './ui.tsx';

type Props = {
  item: Session;
  venue: string;
  selected: boolean;
  disabled: boolean;
  now: number;
  onPick: () => void;
};

export function SessionOption({ item, venue, selected, disabled, now, onPick }: Props) {
  const { language, t } = useI18n();
  const { startTime, salesStartTime, salesEndTime, timezone } = item;
  const schedule = useMemo(() => sessionSchedule(startTime, salesStartTime, salesEndTime, timezone, locales[language]),
    [startTime, salesStartTime, salesEndTime, timezone, language]);
  const sale = now < Date.parse(salesStartTime) ? 'saleSoon' : now < Date.parse(salesEndTime) ? 'saleOpen' : 'saleClosed';

  return <button type="button" className="session-option" aria-pressed={selected} disabled={disabled} onClick={onPick}>
    <time className="session-stamp" dateTime={startTime}>
      <span>{schedule.month}</span>
      <b>{schedule.day}</b>
    </time>
    <span className="session-info">
      <span className="session-line">
        <strong>{schedule.weekday} {schedule.time}</strong>
        <span className={`sale-state ${sale}`}>{t(sale)}</span>
      </span>
      <span className="session-venue"><Icon name="pin"/>{venue}</span>
      <span className="session-sales"><Icon name="clock"/>
        <span>{t('salesPeriod')} <time dateTime={salesStartTime}>{schedule.salesStart}</time> – <time dateTime={salesEndTime}>{schedule.salesEnd}</time></span>
      </span>
    </span>
    <span className="session-mark" aria-hidden="true">{selected && <Icon name="check"/>}</span>
  </button>;
}
