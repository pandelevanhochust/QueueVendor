'use client';

import { useTranslation } from 'react-i18next';
import { useLanguage } from './I18nProvider';

export interface LanguageSwitcherProps {
  className?: string;
}

/**
 * Reusable accessible VI | EN switcher meeting WCAG 2.1 AA contrast, WCAG 2.5.3 Label in Name,
 * and >= 44x44px touch targets.
 */
export function LanguageSwitcher({ className }: LanguageSwitcherProps) {
  const { t } = useTranslation('common');
  const { language, setLanguage } = useLanguage();

  return (
    <div
      role="group"
      aria-label={t('language.label')}
      className={`lang-switcher${className ? ` ${className}` : ''}`}
    >
      <button
        type="button"
        className={`lang-switcher__btn${language === 'vi' ? ' is-active' : ''}`}
        aria-pressed={language === 'vi'}
        aria-label={`${t('language.shortVi')} — ${t('language.vi')}`}
        onClick={() => setLanguage('vi')}
      >
        {t('language.shortVi')}
      </button>
      <button
        type="button"
        className={`lang-switcher__btn${language === 'en' ? ' is-active' : ''}`}
        aria-pressed={language === 'en'}
        aria-label={`${t('language.shortEn')} — ${t('language.en')}`}
        onClick={() => setLanguage('en')}
      >
        {t('language.shortEn')}
      </button>
    </div>
  );
}
