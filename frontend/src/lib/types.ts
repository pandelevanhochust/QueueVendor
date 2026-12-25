export type AccountRole = 'OWNER_ADMIN' | 'CO_ADMIN' | 'STAFF';

export interface AuthAccount {
  id: number;
  studioId: number;
  loginId: string;
  displayName: string;
  role: AccountRole;
  active: boolean;
  createdById?: number | null;
  createdAt?: string | null;
}

export interface StudioSummary {
  id: number;
  name: string;
  defaultOpenTime: string;
  defaultCloseTime: string;
}

export interface StudioSettings {
  id: number;
  name: string;
  defaultOpenTime: string;
  defaultCloseTime: string;
  cleaningIntervalMinutes: number;
}

export interface OperatingDay {
  id: number;
  studioId: number;
  dayDate: string;
  openTime: string;
  closeTime: string;
  nextTicketNumber: number;
  revision: number;
  serverNow: string;
  timezone: string;
}

export interface StudioRoom {
  id: number;
  studioId: number;
  name: string;
  description: string;
  backdropTheme: string;
  defaultDurationMinutes: number;
  active: boolean;
  displayOrder: number;
  createdAt?: string | null;
}

export type NavSection = 'queue' | 'shifts' | 'guests' | 'admin';
export type AdminTab = 'rooms-hours' | 'team' | 'reports' | 'guest-preview';

export type SessionStatus = 'WAITING' | 'ON_AIR' | 'REMIND' | 'DONE' | 'CANCELED' | 'NO_SHOW';

export interface BoardBooking {
  id: number;
  studioId: number;
  operatingDayId: number;
  ticketNumber: number;
  guestName: string;
  staffNote: string;
  createdById?: number | null;
  createdAt?: string | null;
  sessionIds: number[];
}

export interface BoardSession {
  id: number;
  studioId: number;
  operatingDayId: number;
  bookingId: number;
  ticketNumber: number | null;
  guestName: string;
  roomId: number;
  roomName: string;
  sequenceOrder: number;
  scheduledStart: string;
  scheduledEnd: string;
  durationMinutes: number;
  status: SessionStatus;
  startedAt?: string | null;
  finishedAt?: string | null;
  overrideUsed: boolean;
  createdAt?: string | null;
}

export interface QueueBoardSnapshot {
  unchanged: boolean;
  operatingDay?: OperatingDay;
  rooms?: StudioRoom[];
  bookings?: BoardBooking[];
  sessions?: BoardSession[];
  revision: number;
  serverNow: string;
  dayDate?: string;
}

export interface BookingSegmentInput {
  roomId: number;
  scheduledStart: string;
  durationMinutes: number;
}

export type RoundStatus = 'waiting' | 'on air' | 'done' | 'remind';

export interface Round {
  number: number;
  name: string;
  status: RoundStatus;
  startedAt?: number;
  readyAt?: number;
  reminded?: boolean;
}

export interface QueueOption {
  room: string;
  label: string;
  slots: Record<string, Round>;
}

export interface GuestProfile {
  name?: string | null;
  firstVisit?: boolean | null;
  source?: string | null;
  social?: string | null;
}

export type Rating = 'sad' | 'neutral' | 'happy';

export interface ActiveGuest {
  number: number;
  name: string;
  room: string;
  label: string;
  time: string;
  minutes: number;
  waitUntil?: number;
  profile?: GuestProfile;
  rating?: Rating;
  feedback?: string;
  feedbackSubmitted?: boolean;
}

export interface QueueState {
  options: QueueOption[];
  nextGuest: number;
  checkedIn: string[];
  activeGuest: ActiveGuest;
}
