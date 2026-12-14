import type { ActiveGuest, QueueOption, QueueState, Round } from './types';
import { ROUND_MS, TIMES, timeMinutes } from './time';

/** Demo data shown until the server has a saved board. */
export function seedState(): QueueState {
  const now = Date.now();
  return {
    options: [
      {
        room: 'Phòng yên tĩnh',
        label: 'A',
        slots: {
          '10:20': { number: 13, name: 'Sam', status: 'done' },
          '10:30': { number: 14, name: 'Rin', status: 'on air', startedAt: now - 4 * 60000 },
          '10:40': { number: 15, name: 'Khách', status: 'waiting' },
        },
      },
      {
        room: 'Phòng yên tĩnh',
        label: 'B',
        slots: {
          '10:20': { number: 16, name: 'Khách', status: 'waiting' },
          '10:30': { number: 17, name: 'Khách', status: 'waiting' },
        },
      },
      {
        room: 'Phòng vườn',
        label: 'A',
        slots: {
          '10:30': { number: 18, name: 'Khách', status: 'done' },
          '10:40': { number: 19, name: 'Khách', status: 'on air', startedAt: now - 2 * 60000 },
          '10:50': { number: 20, name: 'Khách', status: 'waiting' },
        },
      },
      { room: 'Phòng vườn', label: 'B', slots: {} },
    ],
    nextGuest: 21,
    checkedIn: ['Mia Lê'],
    activeGuest: { number: 20, name: 'Khách', room: 'Phòng vườn', label: 'A', time: '10:50', minutes: 8 },
  };
}

export const roomsOf = (options: QueueOption[]): string[] => [...new Set(options.map((o) => o.room))];

/** Milliseconds left on a running round (0 for any other status). */
export function elapsed(r: Round, now: number): number {
  return r.status === 'on air' ? Math.max(0, ROUND_MS - (now - (r.startedAt ?? now))) : 0;
}

/**
 * Can a round start at `time` in this room? Rounds in one room (across its options) must start at
 * least 10 minutes apart; finished rounds no longer block. `ignored` lets a round move over itself.
 */
export function roomStartAvailable(options: QueueOption[], room: string, time: string, ignored?: Round): boolean {
  const index = TIMES.indexOf(time);
  if (index < 0 || index + 1 >= TIMES.length) return false;
  const target = timeMinutes(time);
  return !options
    .filter((o) => o.room === room)
    .some((o) =>
      Object.entries(o.slots).some(([t, r]) => r !== ignored && r.status !== 'done' && Math.abs(timeMinutes(t) - target) < 10),
    );
}

/** A waiting round may start only when nothing is on air in its room and nothing earlier is unfinished. */
export function canStartRound(options: QueueOption[], idx: number, time: string): boolean {
  const target = options[idx]?.slots[time];
  if (!target) return false;
  const roomOptions = options.filter((o) => o.room === options[idx].room);
  const targetMinute = timeMinutes(time);
  if (roomOptions.some((o) => Object.values(o.slots).some((r) => r !== target && r.status === 'on air'))) return false;
  return !roomOptions.some((o) =>
    Object.entries(o.slots).some(([t, r]) => {
      if (r === target || r.status === 'done') return false;
      const m = timeMinutes(t);
      return m < targetMinute || (m === targetMinute && r.number < target.number);
    }),
  );
}

/** Time until everything ahead of this round (in the same room) has finished. */
export function roomWaitMs(options: QueueOption[], idx: number, time: string, now: number): number {
  const target = options[idx]?.slots[time];
  if (!target) return 0;
  const targetMinute = timeMinutes(time);
  let ms = 0;
  for (const o of options.filter((o) => o.room === options[idx].room)) {
    for (const [t, r] of Object.entries(o.slots)) {
      const m = timeMinutes(t);
      if (r.status === 'done' || m > targetMinute || (m === targetMinute && r.number >= target.number)) continue;
      if (r.status === 'on air') ms += elapsed(r, now);
      else if (r.status === 'waiting') ms += ROUND_MS;
    }
  }
  return ms;
}

export const roundsAhead = (options: QueueOption[], idx: number, time: string, now: number): number =>
  Math.ceil(roomWaitMs(options, idx, time, now) / 60000);

export function findRoundByNumber(options: QueueOption[], number: number): { idx: number; time: string; round: Round } | null {
  for (let idx = 0; idx < options.length; idx++) {
    for (const [time, round] of Object.entries(options[idx].slots)) {
      if (round.number === number) return { idx, time, round };
    }
  }
  return null;
}

// ---- guest-side derivations -------------------------------------------------------------------------

export function guestLocation(options: QueueOption[], g: ActiveGuest): { idx: number; round: Round | null } {
  const idx = options.findIndex((o) => o.room === g.room && o.label === g.label);
  return { idx, round: idx < 0 ? null : (options[idx].slots[g.time] ?? null) };
}

export function guestWaitMs(options: QueueOption[], g: ActiveGuest, now: number): number {
  const { idx, round } = guestLocation(options, g);
  if (round?.status === 'on air') return elapsed(round, now);
  if (idx < 0) return Math.max(0, (g.waitUntil ?? now) - now);
  return roomWaitMs(options, idx, g.time, now);
}

export function isGuestTurn(options: QueueOption[], g: ActiveGuest, now: number): boolean {
  const { idx, round } = guestLocation(options, g);
  if (round?.status === 'on air') return true;
  if (idx < 0) return (g.waitUntil ?? Infinity) <= now;
  return !!round && round.status !== 'done' && canStartRound(options, idx, g.time);
}

/** After a round finishes: the next waiting round in that room that is now allowed to start. */
export function nextReadyInRoom(options: QueueOption[], room: string): { idx: number; time: string; round: Round } | null {
  const candidates: { idx: number; time: string; round: Round }[] = [];
  options.forEach((o, idx) => {
    if (o.room !== room) return;
    for (const [time, round] of Object.entries(o.slots)) if (round.status === 'waiting') candidates.push({ idx, time, round });
  });
  candidates.sort((a, b) => timeMinutes(a.time) - timeMinutes(b.time) || a.round.number - b.round.number);
  return candidates.find((c) => canStartRound(options, c.idx, c.time)) ?? null;
}
