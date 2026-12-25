'use client';

import { useTranslation } from 'react-i18next';

export function ShiftsCleaningSection() {
  const { t } = useTranslation(['shifts']);
  return (
    <div className="section-stack">
      <div className="heading">
        <div>
          <h1>{t('shifts:title')}</h1>
          <p>{t('shifts:subtitle')}</p>
        </div>
        <span className="meta-pill">{t('shifts:activeStaffCount', { count: 0 })}</span>
      </div>

      <section className="card empty-state-card" aria-labelledby="shifts-placeholder-heading">
        <h2 id="shifts-placeholder-heading">{t('shifts:cleaning.title')}</h2>
        <p>{t('shifts:placeholderNotice')}</p>
      </section>
    </div>
  );
}
