/** Start-time grid: 10:00 .. 12:00 every 5 minutes (a round lasts 10 minutes = 2 cells). */
export const TIMES: string[] = Array.from({ length: 25 }, (_, i) => {
  const n = 600 + i * 5;
  return String(Math.floor(n / 60)).padStart(2, '0') + ':' + String(n % 60).padStart(2, '0');
});

export const ROUND_MS = 600_000;

export function timeMinutes(value: string): number {
  const [h, m] = value.split(':').map(Number);
  return h * 60 + m;
}

export function minutesToHHmm(totalMinutes: number): string {
  const clamped = Math.max(0, Math.min(24 * 60, Math.floor(totalMinutes)));
  const h = Math.floor(clamped / 60);
  const m = clamped % 60;
  return `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}`;
}

export function addMinutesHHmm(time: string, deltaMinutes: number): string {
  return minutesToHHmm(timeMinutes(time) + deltaMinutes);
}

/** Generates 5-minute start slots covering [openTime, closeTime). */
export function buildFiveMinSlots(openTime: string, closeTime: string): string[] {
  const openMin = timeMinutes(openTime);
  const closeMin = timeMinutes(closeTime);
  if (!Number.isFinite(openMin) || !Number.isFinite(closeMin) || closeMin <= openMin) {
    return [];
  }
  const out: string[] = [];
  for (let m = openMin; m < closeMin; m += 5) {
    out.push(minutesToHHmm(m));
  }
  return out;
}

/** Current GMT+7 wall-clock time as 24-hour HH:mm using server clock offset. */
export function nowHHmmFromServer(clockOffsetMs = 0): string {
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Ho_Chi_Minh',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(new Date(Date.now() + clockOffsetMs));
  const h = parts.find((p) => p.type === 'hour')?.value ?? '00';
  const m = parts.find((p) => p.type === 'minute')?.value ?? '00';
  return `${h === '24' ? '00' : h}:${m}`;
}

/** Current GMT+7 minutes from midnight (including fractional seconds) using server clock offset. */
export function nowMinutesFromServer(clockOffsetMs = 0): number {
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Ho_Chi_Minh',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(new Date(Date.now() + clockOffsetMs));
  const rawH = Number(parts.find((p) => p.type === 'hour')?.value ?? '0');
  const h = rawH === 24 ? 0 : rawH;
  const m = Number(parts.find((p) => p.type === 'minute')?.value ?? '0');
  const s = Number(parts.find((p) => p.type === 'second')?.value ?? '0');
  return h * 60 + m + s / 60;
}

/** Current wall-clock time in Vietnam (GMT+7) as HH:mm, comparable with TIMES entries. */
export function nowHHmm(): string {
  return nowHHmmFromServer(0);
}

export function mmss(ms: number): string {
  const safe = Math.max(0, ms);
  const m = String(Math.floor(safe / 60000)).padStart(2, '0');
  const s = String(Math.floor((safe % 60000) / 1000)).padStart(2, '0');
  return `${m}:${s}`;
}

/**
 * Computes drift-free Session countdown from authoritative server startedAt + durationMinutes + clockOffsetMs.
 */
export function sessionCountdown(
  startedAtIso: string | null | undefined,
  durationMinutes: number,
  clockOffsetMs = 0,
  nowClientMs = Date.now(),
): { remainingMs: number; overdueMs: number; isOverdue: boolean; formatted: string } | null {
  if (!startedAtIso) return null;
  const startedMs = Date.parse(startedAtIso);
  if (Number.isNaN(startedMs)) return null;
  const serverNowMs = nowClientMs + clockOffsetMs;
  const endMs = startedMs + durationMinutes * 60_000;
  const diff = endMs - serverNowMs;
  if (diff > 0) {
    // Ceil to nearest second so countdown hits 00:00 right at expiration
    const displayMs = Math.ceil(diff / 1000) * 1000;
    return { remainingMs: diff, overdueMs: 0, isOverdue: false, formatted: mmss(displayMs) };
  }
  const overdueMs = Math.abs(diff);
  return { remainingMs: 0, overdueMs, isOverdue: true, formatted: `+${mmss(overdueMs)}` };
}

/** Formats an ISO timestamp as 24-hour GMT+7 HH:mm:ss. */
export function formatGmt7Time(iso: string | null | undefined): string {
  if (!iso) return '—';
  const parsed = Date.parse(iso);
  if (Number.isNaN(parsed)) return '—';
  return new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Ho_Chi_Minh',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hourCycle: 'h23',
  }).format(new Date(parsed));
}

/** Formats an ISO timestamp as 24-hour GMT+7 HH:mm. */
export function formatGmt7HHmm(iso: string | null | undefined): string {
  if (!iso) return '—';
  const parsed = Date.parse(iso);
  if (Number.isNaN(parsed)) return '—';
  return new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Ho_Chi_Minh',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(new Date(parsed));
}

/** Same label the original page showed next to a round's start time ("10:30–40"). */
export function roundEndLabel(time: string): string {
  return String((parseInt(time.slice(3)) + 10) % 60).padStart(2, '0');
}

export function todayLabel(): string {
  const parts = new Intl.DateTimeFormat('vi-VN', {
    timeZone: 'Asia/Ho_Chi_Minh',
    weekday: 'long',
    day: 'numeric',
    month: 'numeric',
  }).formatToParts(new Date());
  const get = (t: string) => parts.find((p) => p.type === t)?.value ?? '';
  const weekday = get('weekday');
  return `${weekday.charAt(0).toUpperCase()}${weekday.slice(1)}, ngày ${get('day')} tháng ${get('month')}`;
}
