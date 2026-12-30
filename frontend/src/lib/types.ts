export type AccountRole = 'OWNER_ADMIN' | 'CO_ADMIN' | 'STAFF' | 'PLATFORM_ADMIN';

export interface AuthAccount {
  id: number;
  studioId: number | null;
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
  arrivalWindowMinutes?: number;
  callTimeoutMinutes?: number;
}

export type ShiftAction = 'IN' | 'OUT';

export interface ShiftEvent {
  id: number;
  accountId: number | null;
  accountName: string | null;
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

export type TaskReminderState =
  | 'OFF'
  | 'UPCOMING'
  | 'DUE'
  | 'SNOOZED'
  | 'OUTSIDE_HOURS'
  | 'DONE';

export type StudioTaskStatus = 'OPEN' | 'DONE';

export interface TaskTag {
  id: number;
  name: string;
  color: string;
  createdAt?: string | null;
}

export interface TaskChecklistItem {
  id: string;
  label: string;
  checked: boolean;
}

export interface AssignableStaffMember {
  id: number;
  displayName: string;
  loginId: string;
  role: AccountRole;
}

export interface StudioTaskItem {
  id: number;
  operatingDayId: number;
  title: string;
  tagId: number | null;
  tagName: string | null;
  tagColor: string | null;
  assignedAccountId: number | null;
  assignedDisplayName: string | null;
  dueTime: string | null;
  effectiveDueTime: string;
  isOverdue: boolean;
  reminderEnabled: boolean;
  reminderIntervalMinutes: number | null;
  reminderState: TaskReminderState;
  isDue: boolean;
  isDueForMe: boolean;
  nextRemindAt: string | null;
  nextRemindTime: string | null;
  snoozedUntil: string | null;
  snoozedUntilTime: string | null;
  checklist: TaskChecklistItem[];
  completedItemsCount: number;
  totalItemsCount: number;
  status: StudioTaskStatus;
  canAct: boolean;
  createdById: number | null;
  createdAt: string | null;
}

export interface TaskCompletionItem {
  id: number;
  taskId: number | null;
  taskTitle: string;
  tagName: string | null;
  tagColor: string | null;
  checklist: string[];
  completedById: number | null;
  completedByName: string | null;
  completedAt: string;
  completedTime: string;
}

export interface TaskBoardPayload {
  ok?: boolean;
  changed?: boolean;
  task?: StudioTaskItem;
  operatingDayId: number;
  dayDate: string;
  timezone: string;
  serverNow: string;
  revision: number;
  openTime: string;
  closeTime: string;
  withinOperatingHours: boolean;
  tags: TaskTag[];
  assignableStaff: AssignableStaffMember[];
  tasks: StudioTaskItem[];
  myDueTasks: StudioTaskItem[];
  hasMyDue: boolean;
  history: TaskCompletionItem[];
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
  /** Minutes reserved for a single shoot. */
  defaultDurationMinutes: number;
  /** false = flexible 7–10 minute session; true = the studio fixed the length. */
  fixedDuration?: boolean;
  /** Minutes one shoot needs, before the multi-shoot total is rounded up. */
  sessionMinMinutes?: number;
  /** Minutes between Sessions, kept separate from Session length. */
  changeoverMinutes?: number;
  /** Maximum Fixed-Time starts offered per clock hour. */
  maxFixedPerHour?: number;
  themes?: RoomTheme[];
  active: boolean;
  displayOrder: number;
  createdAt?: string | null;
}

export interface RoomTheme {
  id: number;
  roomId: number;
  name: string;
  previewUrl: string | null;
  displayOrder: number;
}

export type BookingSource = 'STAFF' | 'BOOKING_LINK';
export type BookingType = 'LIVE' | 'FIXED_TIME';
export type PaymentStatus = 'NOT_REQUIRED' | 'TO_VERIFY' | 'PAID';

export type NavSection = 'queue' | 'shifts' | 'guests' | 'admin';
export type AdminTab = 'rooms-hours' | 'online-booking' | 'listing' | 'team' | 'reports' | 'guest-preview';

export type ListingStatus = 'DRAFT' | 'SUBMITTED' | 'APPROVED' | 'REJECTED' | 'SUSPENDED';

export interface ListingImage {
  key: string;
  url: string;
}

export interface StudioListing {
  id: number;
  studioId: number;
  studioName: string;
  bookingCode: string | null;
  onlineBookingEnabled: boolean;
  activeRoomCount: number;
  startingPriceVnd: number | null;
  status: ListingStatus;
  visible: boolean;
  tagline: string;
  address: string;
  district: string;
  city: string;
  description: string;
  coverImageKey: string | null;
  coverImageUrl: string | null;
  gallery: ListingImage[];
  reviewNote: string | null;
  submittedAt: string | null;
  reviewedAt: string | null;
  updatedAt: string | null;
}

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
  source?: BookingSource;
  type?: BookingType;
  arrivedAt?: string | null;
  guestPhone?: string | null;
  packageName?: string | null;
  priceVnd?: number | null;
  paymentStatus?: PaymentStatus;
  paymentRef?: string | null;
  /** An online Booking no staff member has opened yet. */
  unseen?: boolean;
}

/** Time a guest is currently paying for: not a Booking yet, but nobody else may take it. */
export interface BoardHold {
  roomId: number;
  scheduledStart: string;
  durationMinutes: number;
  expiresAt: string;
}

export interface BoardSession {
  id: number;
  studioId: number;
  operatingDayId: number;
  bookingId: number;
  ticketNumber: number | null;
  guestName: string;
  bookingType?: BookingType;
  arrivedAt?: string | null;
  roomId: number;
  roomName: string;
  sequenceOrder: number;
  scheduledStart: string;
  scheduledEnd: string;
  durationMinutes: number;
  status: SessionStatus;
  calledAt?: string | null;
  queuePosition?: number | null;
  missedCalls?: number;
  startedAt?: string | null;
  finishedAt?: string | null;
  overrideUsed: boolean;
  overrunWarning?: boolean;
  arrivalWindowExpired?: boolean;
  callTimedOut?: boolean;
  shootCount?: number;
  themeId?: number | null;
  themeName?: string | null;
  createdAt?: string | null;
}

export type CallDecisionKind =
  | 'ROOM_OCCUPIED'
  | 'CALL'
  | 'HOLD_FOR_FIXED'
  | 'FIXED_WINDOW_CLOSED'
  | 'IDLE';

export interface RoomQueueState {
  roomId: number;
  decisionKind: CallDecisionKind;
  recommendedSessionId: number | null;
  recommendedBookingId: number | null;
  recommendedTicketNumber: number | null;
  calledSessionId: number | null;
  callTimedOut: boolean;
  waitRangeMin: number;
  waitRangeMax: number;
  acceptsLiveBooking: boolean;
  liveQueueEndMinute: number;
}

export interface UndoableEvent {
  id: number;
  action: string;
  roomId: number | null;
  bookingId: number | null;
  sessionId: number | null;
  ticketNumber: number | null;
  guestName: string | null;
  createdAt: string;
  expiresAt: string;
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

export interface PendingCheckout {
  token: string;
  roomId: number;
  roomName: string;
  guestName: string;
  guestPhone: string;
  packageName: string;
  shootCount: number;
  priceVnd: number;
  bookingType: BookingType;
  scheduledStart: string;
  scheduledEnd: string;
  durationMinutes: number;
  paymentRef: string;
  transferSubmittedAt: string | null;
  expiresAt: string;
  createdAt: string;
}

export interface QueueBoardSnapshot {
  unchanged: boolean;
  operatingDay?: OperatingDay;
  rooms?: StudioRoom[];
  bookings?: BoardBooking[];
  sessions?: BoardSession[];
  roomQueueStates?: RoomQueueState[];
  latestUndoableEvent?: UndoableEvent | null;
  pendingCheckouts?: PendingCheckout[];
  holds?: BoardHold[];
  nextGuestReminders?: NextGuestReminder[];
  overrunBookingIds?: number[];
  overrunSessionIds?: number[];
  revision: number;
  serverNow: string;
  dayDate?: string;
}

export interface BookingSegmentInput {
  roomId: number;
  scheduledStart?: string;
  /** Leave out to let the server compute it from the Room and shootCount. */
  durationMinutes?: number;
  shootCount?: number;
  themeId?: number | null;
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
  themeName?: string | null;
  themePreviewUrl?: string | null;
  shootCount?: number;
  scheduledStart: string;
  scheduledEnd: string;
  durationMinutes: number;
  status: SessionStatus;
  calledAt?: string | null;
  isCalled?: boolean;
  startedAt: string | null;
  finishedAt: string | null;
  queuePosition: number;
  estimatedWaitMinutes: number;
  waitRangeMin?: number;
  waitRangeMax?: number;
}

export interface GuestQrBooking {
  id: number;
  ticketNumber: number;
  guestName: string;
  type?: BookingType;
  arrived?: boolean;
  arrivedAt?: string | null;
  arrivalWindowMinutes?: number;
  overallStatus: SessionStatus;
  activeSessionId: number | null;
  allSessionsFinished: boolean;
  packageName?: string | null;
  priceVnd?: number | null;
  paymentStatus?: PaymentStatus;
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

export type Rating = 'sad' | 'neutral' | 'happy';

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
  guestPhone?: string | null;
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
  accountId: number | null;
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

/* ---- Online booking: business settings ---- */

export interface BookingPackage {
  id: number;
  name: string;
  description: string;
  shootCount: number;
  priceVnd: number;
  active?: boolean;
  displayOrder?: number;
}

export interface OnlineBookingSettings {
  bookingCode: string | null;
  onlineBookingEnabled: boolean;
  paymentEnabled: boolean;
  bankBin: string | null;
  bankAccountNumber: string | null;
  bankAccountName: string | null;
  leadMinutes: number;
  holdMinutes: number;
  packages: BookingPackage[];
}

/* ---- Online booking: guest app ---- */

export interface PublicTheme {
  id: number;
  name: string;
  previewUrl: string | null;
  waitingCount: number;
}

export interface PublicRoom {
  id: number;
  name: string;
  description: string;
  waitingCount: number;
  nextStart: string | null;
  waitRangeMin?: number;
  waitRangeMax?: number;
  liveQueueOpen?: boolean;
  minutesByPackage: Record<string, number>;
  themes: PublicTheme[];
}

export interface PublicStudio {
  studioName: string;
  bookingOpen: boolean;
  dayDate?: string;
  openTime?: string;
  closeTime?: string;
  leadMinutes?: number;
  paymentEnabled?: boolean;
  rooms?: PublicRoom[];
  packages?: BookingPackage[];
}

export interface PublicSlot {
  start: string;
  end: string;
}

export interface PublicSlots {
  durationMinutes: number;
  slots: PublicSlot[];
  liveQueueOpen?: boolean;
  waitRangeMin?: number;
  waitRangeMax?: number;
}

export interface PublicBookingResult {
  status: 'BOOKED' | 'AWAITING_PAYMENT' | 'AWAITING_VERIFICATION';
  guestToken?: string;
  checkoutToken?: string;
  expiresAt?: string;
}

export interface PublicCheckout {
  status: 'OPEN' | 'AWAITING_VERIFICATION' | 'EXPIRED' | 'COMPLETED' | 'CANCELED';
  bookingType?: BookingType;
  studioName: string;
  bookingCode: string;
  roomName: string;
  packageName: string;
  scheduledStart: string;
  scheduledEnd: string;
  priceVnd: number;
  paymentRef: string;
  transferSubmittedAt?: string | null;
  rejectedReason?: string | null;
  guestToken?: string | null;
  expiresAt: string;
  serverNow: string;
  transfer?: {
    bankBin: string;
    accountNumber: string;
    accountName: string;
    qrPayload: string;
  };
}

export interface ExploreRoomSummary {
  id: number;
  name: string;
  description: string;
  defaultDurationMinutes: number;
  waitRangeMin: number;
  waitRangeMax: number;
  liveQueueOpen: boolean;
  themes: string[] | RoomTheme[];
  offeredFixedStarts?: string[];
  nextFixedStart?: string | null;
}

export interface ExploreStudioCard {
  id: number;
  studioName: string;
  bookingCode: string | null;
  onlineBookingEnabled: boolean;
  tagline: string;
  address: string;
  district: string;
  city: string;
  description: string;
  coverImageUrl: string | null;
  galleryUrls: string[];
  openTime: string;
  closeTime: string;
  startingPriceVnd: number | null;
  shortestWaitMin: number | null;
  shortestWaitMax: number | null;
  liveQueueOpen: boolean;
  rooms: ExploreRoomSummary[];
  packages?: BookingPackage[];
  serverNow?: string;
}

export interface ExploreDirectoryResponse {
  enabled: boolean;
  serverNow: string;
  districts: string[];
  studios: ExploreStudioCard[];
}
