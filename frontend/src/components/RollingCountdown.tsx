'use client';

interface RollingCountdownProps {
  /** Formatted countdown text, e.g. "09:45", "01:12:08", or "+00:15". */
  value: string;
  /** Visual accent matching the ticket state. */
  variant?: 'waiting' | 'on-air';
}

/**
 * Per-digit animated countdown matching the topbar clock pop animation.
 * Each digit re-mounts on value change to trigger a crisp vertical pop.
 */
export function RollingCountdown({ value, variant = 'on-air' }: RollingCountdownProps) {
  return (
    <span className={`rolling-countdown rolling-countdown--${variant}`} aria-hidden="true">
      <span className="rolling-countdown-dot" />
      <span className="rolling-countdown-digits">
        {value.split('').map((ch, idx) => {
          if (ch === ':') {
            return (
              <span key={`sep-${idx}`} className="rolling-countdown-colon">
                :
              </span>
            );
          }
          if (ch === '+') {
            return (
              <span key={`plus-${idx}`} className="rolling-countdown-plus">
                +
              </span>
            );
          }
          return (
            <span key={`slot-${idx}`} className="rolling-countdown-slot">
              <span key={`${idx}-${ch}`} className="rolling-countdown-digit">
                {ch}
              </span>
            </span>
          );
        })}
      </span>
    </span>
  );
}
