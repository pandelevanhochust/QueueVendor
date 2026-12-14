'use client';

import { useEffect, useState } from 'react';

/** Re-renders every `ms` milliseconds and returns Date.now(). Pass null to pause. */
export function useNow(ms: number | null): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    if (ms === null) return;
    setNow(Date.now());
    const t = setInterval(() => setNow(Date.now()), ms);
    return () => clearInterval(t);
  }, [ms]);
  return now;
}
