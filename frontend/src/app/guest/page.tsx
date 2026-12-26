import { Suspense } from 'react';
import { GuestPage } from '@/components/GuestPage';

function GuestLoadingFallback() {
  return (
    <main className="guest-page">
      <div className="guest-wrap">
        <div className="card guest-state-card" role="status" aria-live="polite">
          <p className="guest-loading-text">Loading…</p>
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
