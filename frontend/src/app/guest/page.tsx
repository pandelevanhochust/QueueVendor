'use client';

import { Suspense } from 'react';
import { useTranslation } from 'react-i18next';
import { GuestPage } from '@/components/GuestPage';

function GuestLoadingFallback() {
  const { t } = useTranslation('common');
  return (
    <main className="guest-page">
      <div className="guest-wrap">
        <div className="card guest-state-card" role="status" aria-live="polite">
          <p className="guest-loading-text">{t('status.loading')}</p>
        </div>
      </div>
    </main>
  );
}

export default function Page() {
  return (
    <Suspense fallback={<GuestLoadingFallback />}>
      <GuestPage />
    </Suspense>
  );
}
