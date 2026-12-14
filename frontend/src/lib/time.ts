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

/** Current wall-clock time in Vietnam (GMT+7) as HH:mm, comparable with TIMES entries. */
export function nowHHmm(): string {
  return new Date().toLocaleTimeString('en-GB', { timeZone: 'Asia/Ho_Chi_Minh', hour: '2-digit', minute: '2-digit' });
}

export function mmss(ms: number): string {
  const m = String(Math.floor(ms / 60000)).padStart(2, '0');
  const s = String(Math.floor((ms % 60000) / 1000)).padStart(2, '0');
  return `${m}:${s}`;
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
