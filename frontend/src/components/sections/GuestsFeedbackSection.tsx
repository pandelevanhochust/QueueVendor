'use client';

import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';

export function GuestsFeedbackSection() {
  const { t } = useTranslation(['queue']);
  const auth = useAuth();

  return (
    <div className="section-stack">
      <div className="heading">
        <div>
          <h1>{t('queue:guestsSection.title')}</h1>
          <p>
            {auth.isAdmin
              ? t('queue:guestsSection.subtitleAdmin')
              : t('queue:guestsSection.subtitleStaff')}
          </p>
        </div>
      </div>

      <section className="card empty-state-card" aria-labelledby="guests-placeholder-heading">
        <h2 id="guests-placeholder-heading">{t('queue:guestsSection.cardTitle')}</h2>
        <p>{t('queue:guestsSection.placeholderNotice')}</p>
      </section>
    </div>
  );
}
