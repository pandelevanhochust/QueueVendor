'use client';

import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { I18nextProvider } from 'react-i18next';
import i18n, { DEFAULT_LANGUAGE, isSupportedLanguage, LANG_STORAGE_KEY, type Language } from '@/i18n';

interface LanguageContextValue {
  language: Language;
  setLanguage: (lang: Language) => void;
}

const LanguageContext = createContext<LanguageContextValue>({
  language: DEFAULT_LANGUAGE,
  setLanguage: () => {},
});

export function I18nProvider({ children }: { children: ReactNode }) {
  const [language, setLanguageState] = useState<Language>(DEFAULT_LANGUAGE);

  useEffect(() => {
    try {
      const saved = window.localStorage.getItem(LANG_STORAGE_KEY);
      if (isSupportedLanguage(saved)) {
        setLanguageState(saved);
        if (i18n.language !== saved) {
          void i18n.changeLanguage(saved);
        }
        document.documentElement.lang = saved;
      } else {
        document.documentElement.lang = DEFAULT_LANGUAGE;
      }
    } catch {
      document.documentElement.lang = DEFAULT_LANGUAGE;
    }
  }, []);

  useEffect(() => {
    const onChange = (lng: string) => {
      const normalized: Language = isSupportedLanguage(lng) ? lng : DEFAULT_LANGUAGE;
      setLanguageState(normalized);
      document.documentElement.lang = normalized;
      try {
        window.localStorage.setItem(LANG_STORAGE_KEY, normalized);
      } catch {
        /* ignore storage failures in private mode */
      }
    };
    i18n.on('languageChanged', onChange);
    return () => {
      i18n.off('languageChanged', onChange);
    };
  }, []);

  const setLanguage = useCallback((lang: Language) => {
    if (!isSupportedLanguage(lang)) return;
    setLanguageState(lang);
    document.documentElement.lang = lang;
    try {
      window.localStorage.setItem(LANG_STORAGE_KEY, lang);
    } catch {
      /* ignore */
    }
    void i18n.changeLanguage(lang);
  }, []);

  const value = useMemo(() => ({ language, setLanguage }), [language, setLanguage]);

  return (
    <LanguageContext.Provider value={value}>
      <I18nextProvider i18n={i18n}>{children}</I18nextProvider>
    </LanguageContext.Provider>
  );
}

export function useLanguage(): LanguageContextValue {
  return useContext(LanguageContext);
}
