'use client';

import { useTranslation } from 'react-i18next';
import { FLEXIBLE_MAX_MINUTES, FLEXIBLE_MIN_MINUTES, minutesForShoots } from '@/lib/duration';

export interface RoomDuration {
  fixed: boolean;
  minutes: number;
}

export const FLEXIBLE_DURATION: RoomDuration = { fixed: false, minutes: FLEXIBLE_MAX_MINUTES };

const MIN = 5;
const MAX = 120;

export const isValidDuration = (d: RoomDuration): boolean =>
  !d.fixed || (Number.isInteger(d.minutes) && d.minutes >= MIN && d.minutes <= MAX);

export const DURATION_LIMITS = { min: MIN, max: MAX };

/** What the API expects: minutes are only sent when the studio fixed them. */
export const durationPayload = (d: RoomDuration) =>
  d.fixed
    ? { fixedDuration: true, defaultDurationMinutes: d.minutes }
    : { fixedDuration: false };

interface Props {
  id: string;
  value: RoomDuration;
  onChange: (next: RoomDuration) => void;
}

/** Session length of a Room: 7–10 minutes unless the studio switches on a fixed time. */
export function RoomDurationField({ id, value, onChange }: Props) {
  const { t } = useTranslation('admin');
  const example = {
    defaultDurationMinutes: value.fixed ? value.minutes : FLEXIBLE_MAX_MINUTES,
    sessionMinMinutes: value.fixed ? value.minutes : FLEXIBLE_MIN_MINUTES,
  };

  return (
    <div className="auth-field">
      <span className="auth-label">{t('roomsHours.durationLabel')}</span>
      <label className="toggle-row" htmlFor={`${id}-fixed`}>
        <input
          id={`${id}-fixed`}
          type="checkbox"
          checked={value.fixed}
          onChange={(e) => onChange({ ...value, fixed: e.target.checked })}
        />
        <span>{t('roomsHours.fixedToggle')}</span>
      </label>
      {value.fixed ? (
        <div className="duration-input-row">
          <input
            id={id}
            type="number"
            inputMode="numeric"
            className="native-select"
            aria-label={t('roomsHours.fixedMinutesLabel')}
            min={MIN}
            max={MAX}
            value={value.minutes || ''}
            onChange={(e) => onChange({ ...value, minutes: Number(e.target.value) })}
          />
          <span aria-hidden="true">{t('roomsHours.minutesUnit')}</span>
        </div>
      ) : null}
      <p className="field-hint">
        {value.fixed
          ? t('roomsHours.fixedHint')
          : t('roomsHours.flexibleHint', { min: FLEXIBLE_MIN_MINUTES, max: FLEXIBLE_MAX_MINUTES })}{' '}
        {isValidDuration(value)
          ? t('roomsHours.multiHint', {
              two: minutesForShoots(example, 2),
              five: minutesForShoots(example, 5),
            })
          : null}
      </p>
    </div>
  );
}
