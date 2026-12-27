'use client';

import { useEffect, useState } from 'react';
import { formatFriendlyDateGmt7, nowHHmmssFromServer } from '@/lib/time';

interface TopbarClockProps {
  dayDate: string;
  language: 'vi' | 'en';
  clockOffsetMs: number;
}

function RollingDigit({ value, dim = false }: { value: string; dim?: boolean }) {
  return (
    <span className={`topbar-clock-digit-slot ${dim ? 'is-dim' : ''}`}>
      <span key={value} className="topbar-clock-digit">
        {value}
      </span>
    </span>
  );
}

/** Frameless live GMT+7 topbar date & clock with per-digit pop animation. */
export function TopbarClock({ dayDate, language, clockOffsetMs }: TopbarClockProps) {
  const [time, setTime] = useState<{ hh: string; mm: string; ss: string } | null>(null);

  useEffect(() => {
    const sync = () => setTime(nowHHmmssFromServer(clockOffsetMs));
    sync();
    const id = window.setInterval(sync, 1000);
    return () => window.clearInterval(id);
  }, [clockOffsetMs]);

  const friendlyDate = dayDate ? formatFriendlyDateGmt7(dayDate, language) : '';
  if (!friendlyDate && !time) return null;

  const ariaTime = time ? `${time.hh}:${time.mm}` : '';

  return (
    <div
      className="topbar-clock"
      aria-label={`${friendlyDate}${ariaTime ? ` ${ariaTime}` : ''} GMT+7`}
    >
      <span className="topbar-clock-divider" aria-hidden="true" />
      {time ? (
        <span className="topbar-clock-time" aria-hidden="true">
          <span className="topbar-clock-dot" />
          <span className="topbar-clock-digits">
            <RollingDigit value={time.hh[0]} />
            <RollingDigit value={time.hh[1]} />
            <span className="topbar-clock-colon">:</span>
            <RollingDigit value={time.mm[0]} />
            <RollingDigit value={time.mm[1]} />
          </span>
        </span>
      ) : null}
      {friendlyDate ? <span className="topbar-clock-date">{friendlyDate}</span> : null}
      <span className="topbar-clock-tz">GMT+7</span>
    </div>
  );
}
