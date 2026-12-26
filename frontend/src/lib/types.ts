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
  cleaningChecklist?: string[];
}

export type ShiftAction = 'IN' | 'OUT';

export interface ShiftEvent {
  id: number;
  accountId: number;
  accountName: string;
  action: ShiftAction;
  recordedById: number | null;
  recordedByName: string | null;
  recordedAt: string;
  recordedTime: string;
}

export interface OnDutyStaff {
  accountId: number;
  displayName: string;
  role: AccountRole;
  checkedInAt: string;
  checkedInTime: string;
  recordedById: number | null;
  recordedByName: string | null;
}

export interface ShiftMember {
  accountId: number;
  displayName: string;
  role: AccountRole;
  active: boolean;
  onDuty: boolean;
  checkedInAt: string | null;
  checkedInTime: string | null;
  workedMinutesToday: number;
}

export interface MyShiftStatus {
  accountId: number;
  onDuty: boolean;
  checkedInAt: string | null;
  checkedInTime: string | null;
  workedMinutesToday: number;
}

export interface TodayShifts {
  ok?: boolean;
  changed?: boolean;
  operatingDayId: number;
  dayDate: string;
  timezone: string;
  serverNow: string;
  revision: number;
  onDutyCount: number;
  onDuty: OnDutyStaff[];
  members: ShiftMember[];
  events: ShiftEvent[];
  myStatus: MyShiftStatus;
}

export type CleaningStatusCode = 'DUE' | 'SNOOZED' | 'UPCOMING' | 'OUTSIDE_HOURS';

export interface ActiveCleaningTask {
  id: number;
  status: 'DUE' | 'SNOOZED';
  dueAt: string;
  dueTime: string;
  snoozedUntil: string | null;
  snoozedUntilTime: string | null;
  checklist: string[];
}

export interface CleaningHistoryItem {
  id: number;
  status: 'DONE';
  dueAt: string;
  dueTime: string;
  completedById: number | null;
  completedByName: string | null;
  completedAt: string | null;
  completedTime: string | null;
  checklist: string[];
}

export interface CleaningStatus {
  ok?: boolean;
  changed?: boolean;
  operatingDayId: number;
  dayDate: string;
  timezone: string;
  serverNow: string;
  revision: number;
  openTime: string;
  closeTime: string;
  withinOperatingHours: boolean;
  intervalMinutes: number;
  checklist: string[];
  status: CleaningStatusCode;
  isDue: boolean;
  nextDueAt: string | null;
  nextDueTime: string | null;
  snoozedUntil: string | null;
  snoozedUntilTime: string | null;
  activeTask: ActiveCleaningTask | null;
  history: CleaningHistoryItem[];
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
  overrunWarning?: boolean;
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
  overrunWarning?: boolean;
  createdAt?: string | null;
}

export interface NextGuestReminder {
  roomId: number;
  roomName: string;
  lastFinishedSessionId: number;
  lastFinishedAt: string;
  idleMinutes: number;
  nextSessionId: number;
  nextBookingId: number;
  nextTicketNumber: number | null;
  nextGuestName: string;
  nextScheduledStart: string;
}

export interface QueueBoardSnapshot {
  unchanged: boolean;
  operatingDay?: OperatingDay;
  rooms?: StudioRoom[];
  bookings?: BoardBooking[];
  sessions?: BoardSession[];
  nextGuestReminders?: NextGuestReminder[];
  overrunBookingIds?: number[];
  overrunSessionIds?: number[];
  revision: number;
  serverNow: string;
  dayDate?: string;
}

export interface BookingSegmentInput {
  roomId: number;
  scheduledStart: string;
  durationMinutes: number;
}

export interface BookingQrLink {
  token: string;
  url: string;
  bookingId: number;
  ticketNumber: number;
  guestName: string;
  expiresAt: string;
  created: boolean;
}

export interface GuestQrSession {
  id: number;
  sequenceOrder: number;
  roomId: number;
  roomName: string;
  roomDescription: string;
  roomBackdropTheme: string;
  scheduledStart: string;
  scheduledEnd: string;
  durationMinutes: number;
  status: SessionStatus;
  startedAt: string | null;
  finishedAt: string | null;
  queuePosition: number;
  estimatedWaitMinutes: number;
}

export interface GuestQrBooking {
  id: number;
  ticketNumber: number;
  guestName: string;
  overallStatus: SessionStatus;
  activeSessionId: number | null;
  allSessionsFinished: boolean;
  sessions: GuestQrSession[];
}

export interface GuestQrSurvey {
  name: string | null;
  firstVisit: boolean | null;
  source: string | null;
  social: string | null;
  submitted: boolean;
}

export interface GuestQrViewData {
  token: string;
  studioName: string;
  dayDate: string;
  serverNow: string;
  expiresAt: string;
  booking: GuestQrBooking;
  survey: GuestQrSurvey;
  rating: Rating | null;
  feedback: string;
  feedbackSubmitted: boolean;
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

export interface GuestDirectoryRoomVisit {
  roomId: number;
  name: string;
  archived: boolean;
}

export interface GuestDirectoryRecord {
  bookingId: number;
  dayDate: string;
  isToday: boolean;
  ticketNumber: number;
  guestName: string;
  profileName: string | null;
  staffNote: string;
  roomsVisited: GuestDirectoryRoomVisit[];
  sessionStatuses: SessionStatus[];
  sessionCount: number;
  hasQrLink: boolean;
  firstVisit: boolean | null;
  source: string | null;
  social: string | null;
  rating: Rating | null;
  feedback: string;
  createdAt: string;
}

export interface GuestsDirectoryResponse {
  from: string;
  to: string;
  today: string;
  timezone: string;
  serverNow: string;
  totalCount: number;
  guests: GuestDirectoryRecord[];
}

export interface ReportRoomUtilization {
  roomId: number;
  name: string;
  archived: boolean;
  backdropTheme: string;
  totalSessions: number;
  done: number;
  canceled: number;
  noShow: number;
  waiting: number;
  onAir: number;
  remind: number;
  completedMinutes: number;
  scheduledMinutes: number;
}

export interface ReportCountEntry {
  key: string;
  count: number;
}

export interface ReportStaffShiftSummary {
  accountId: number;
  displayName: string;
  role: AccountRole;
  active: boolean;
  daysWorked: number;
  shiftEventsCount: number;
  workedMinutes: number;
  workedHours: number;
  currentlyOnDuty: boolean;
}

export interface ReportDailyBreakdown {
  dayDate: string;
  bookings: number;
  sessionsTotal: number;
  done: number;
  canceled: number;
  noShow: number;
  workedMinutes: number;
}

export interface AdminReportResponse {
  from: string;
  to: string;
  today: string;
  timezone: string;
  serverNow: string;
  studioName: string;
  bookings: {
    total: number;
    withQrLink: number;
    multiSession: number;
  };
  sessions: {
    total: number;
    done: number;
    canceled: number;
    noShow: number;
    waiting: number;
    onAir: number;
    remind: number;
    completionRate: number;
  };
  rooms: ReportRoomUtilization[];
  ratings: {
    happy: number;
    neutral: number;
    sad: number;
    unrated: number;
    ratedTotal: number;
  };
  sources: ReportCountEntry[];
  socials: ReportCountEntry[];
  firstVisit: {
    yes: number;
    no: number;
    unknown: number;
  };
  staffShifts: ReportStaffShiftSummary[];
  dailyBreakdown: ReportDailyBreakdown[];
}
