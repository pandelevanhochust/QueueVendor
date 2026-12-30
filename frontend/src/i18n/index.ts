import i18n from 'i18next';
import { initReactI18next } from 'react-i18next';

import viCommon from './locales/vi/common.json';
import viAuth from './locales/vi/auth.json';
import viQueue from './locales/vi/queue.json';
import viShifts from './locales/vi/shifts.json';
import viAdmin from './locales/vi/admin.json';
import viGuest from './locales/vi/guest.json';
import viBooking from './locales/vi/booking.json';
import viErrors from './locales/vi/errors.json';

import enCommon from './locales/en/common.json';
import enAuth from './locales/en/auth.json';
import enQueue from './locales/en/queue.json';
import enShifts from './locales/en/shifts.json';
import enAdmin from './locales/en/admin.json';
import enGuest from './locales/en/guest.json';
import enBooking from './locales/en/booking.json';
import enErrors from './locales/en/errors.json';

export const SUPPORTED_LANGUAGES = ['vi', 'en'] as const;
export type Language = (typeof SUPPORTED_LANGUAGES)[number];

export const DEFAULT_LANGUAGE: Language = 'vi';
export const LANG_STORAGE_KEY = 'favori_lang';

export const I18N_NAMESPACES = [
  'common',
  'auth',
  'queue',
  'shifts',
  'admin',
  'guest',
  'booking',
  'errors',
] as const;

export const resources = {
  vi: {
    common: viCommon,
    auth: viAuth,
    queue: viQueue,
    shifts: viShifts,
    admin: viAdmin,
    guest: viGuest,
    booking: viBooking,
    errors: viErrors,
  },
  en: {
    common: enCommon,
    auth: enAuth,
    queue: enQueue,
    shifts: enShifts,
    admin: enAdmin,
    guest: enGuest,
    booking: enBooking,
    errors: enErrors,
  },
} as const;

export function isSupportedLanguage(value: unknown): value is Language {
  return value === 'vi' || value === 'en';
}

if (!i18n.isInitialized) {
  void i18n.use(initReactI18next).init({
    resources,
    lng: DEFAULT_LANGUAGE,
    fallbackLng: DEFAULT_LANGUAGE,
    defaultNS: 'common',
    ns: [...I18N_NAMESPACES],
    interpolation: {
      escapeValue: false,
    },
    react: {
      useSuspense: false,
    },
  });
}

export default i18n;
