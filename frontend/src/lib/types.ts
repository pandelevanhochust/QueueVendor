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
