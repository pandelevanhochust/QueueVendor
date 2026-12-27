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

/** Current GMT+7 wall-clock time as 24-hour HH:mm:ss using server clock offset. */
export function nowHHmmssFromServer(clockOffsetMs = 0): {
  hh: string;
  mm: string;
  ss: string;
} {
  const parts = new Intl.DateTimeFormat('en-GB', {
    timeZone: 'Asia/Ho_Chi_Minh',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(new Date(Date.now() + clockOffsetMs));
  const rawH = parts.find((p) => p.type === 'hour')?.value ?? '00';
  const hh = rawH === '24' ? '00' : rawH;
  const mm = parts.find((p) => p.type === 'minute')?.value ?? '00';
  const ss = parts.find((p) => p.type === 'second')?.value ?? '00';
  return { hh, mm, ss };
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

/**
 * Computes drift-free countdown from current GMT+7 server time until a scheduled HH:mm start on dayDate (YYYY-MM-DD).
 */
export function waitCountdownToStart(
  dayDateIso: string | null | undefined,
  scheduledStartHHmm: string | null | undefined,
  clockOffsetMs = 0,
  nowClientMs = Date.now(),
): { remainingMs: number; isDue: boolean; formatted: string } | null {
  if (!dayDateIso || !scheduledStartHHmm) return null;
  if (!/^\d{4}-\d{2}-\d{2}$/.test(dayDateIso)) return null;
  if (!/^\d{2}:\d{2}$/.test(scheduledStartHHmm)) return null;
  const targetMs = Date.parse(`${dayDateIso}T${scheduledStartHHmm}:00+07:00`);
  if (Number.isNaN(targetMs)) return null;
  const serverNowMs = nowClientMs + clockOffsetMs;
  const diff = targetMs - serverNowMs;
  if (diff <= 0) {
    return { remainingMs: 0, isDue: true, formatted: '00:00' };
  }
  const totalSec = Math.ceil(diff / 1000);
  const h = Math.floor(totalSec / 3600);
  const m = Math.floor((totalSec % 3600) / 60);
  const s = totalSec % 60;
  const formatted =
    h > 0
      ? `${String(h).padStart(2, '0')}:${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
      : `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`;
  return { remainingMs: diff, isDue: false, formatted };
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

/** Formats a YYYY-MM-DD Operating Day date into a friendly localized GMT+7 date label. */
export function formatFriendlyDateGmt7(dayDateIso: string, lang: 'vi' | 'en'): string {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(dayDateIso)) return dayDateIso;
  const dt = new Date(`${dayDateIso}T12:00:00+07:00`);
  if (Number.isNaN(dt.getTime())) return dayDateIso;
  if (lang === 'vi') {
    const raw = new Intl.DateTimeFormat('vi-VN', {
      timeZone: 'Asia/Ho_Chi_Minh',
      weekday: 'long',
      day: 'numeric',
      month: 'numeric',
    }).format(dt);
    // Capitalize first letter (e.g. "Thứ Bảy, 26/12")
    return raw.charAt(0).toUpperCase() + raw.slice(1);
  }
  return new Intl.DateTimeFormat('en-US', {
    timeZone: 'Asia/Ho_Chi_Minh',
    weekday: 'short',
    month: 'short',
    day: 'numeric',
  }).format(dt);
}
