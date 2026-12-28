import type { StudioRoom } from './types';

/** Shortest and longest flexible Session. The server reserves the longest one for a single shoot. */
export const FLEXIBLE_MIN_MINUTES = 7;
export const FLEXIBLE_MAX_MINUTES = 10;
export const MAX_SHOOTS = 12;

/**
 * Mirrors SessionDurationPolicy on the server, for previews only: the server computes the stored value.
 * One shoot takes the Room's reserved minutes; several are summed and rounded up to a multiple of 5.
 */
export function minutesForShoots(
  room: Pick<StudioRoom, 'defaultDurationMinutes' | 'sessionMinMinutes'>,
  shoots: number,
): number {
  if (shoots <= 1) return room.defaultDurationMinutes;
  const perShoot = room.sessionMinMinutes ?? room.defaultDurationMinutes;
  return Math.ceil((shoots * perShoot) / 5) * 5;
}

export interface TimeBlock {
  start: number;
  end: number;
}

/** First minute at or after `from` where `duration` minutes fit between the blocks, or null if none is left. */
export function firstFreeStart(
  blocks: TimeBlock[],
  duration: number,
  from: number,
  closeMin: number,
): number | null {
  let start = from;
  for (const block of [...blocks].sort((a, b) => a.start - b.start)) {
    if (block.end <= start) continue;
    if (block.start >= start + duration) break;
    start = block.end;
  }
  return start + duration <= closeMin ? start : null;
}

/** Pulls a dropped start time onto the edge of a neighbouring block when it lands within `tolerance` minutes. */
export function snapStart(
  start: number,
  duration: number,
  blocks: TimeBlock[],
  tolerance = 2,
): number {
  let best = start;
  let bestDistance = tolerance + 1;
  for (const block of blocks) {
    for (const candidate of [block.end, block.start - duration]) {
      const distance = Math.abs(candidate - start);
      if (distance < bestDistance) {
        best = candidate;
        bestDistance = distance;
      }
    }
  }
  return best;
}
