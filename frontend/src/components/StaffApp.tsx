'use client';

import { Spin } from 'antd';
import { useAuth } from '@/context/AuthContext';
import { QueueProvider, useQueue } from '@/context/QueueContext';
import { AppShell } from './AppShell';
import { LoginScreen } from './auth/LoginScreen';
import { CleaningReminder } from './CleaningReminder';
import { ModalHost } from './ModalHost';

function Inner() {
  const auth = useAuth();
  const q = useQueue();

  if (!auth.ready) {
    return (
      <main aria-label="Favori Foto" style={{ minHeight: '100vh', display: 'grid', placeItems: 'center' }}>
        <Spin size="large" />
      </main>
    );
  }

  if (!auth.isAuthed) {
    return <LoginScreen />;
  }

  return (
    <>
      {q.booted ? (
        <AppShell />
      ) : (
        <main aria-label="Favori Foto" style={{ minHeight: '100vh', display: 'grid', placeItems: 'center' }}>
          <Spin size="large" />
        </main>
      )}
      <ModalHost />
      <CleaningReminder />
    </>
  );
}

export function StaffApp() {
  return (
    <QueueProvider>
      <Inner />
    </QueueProvider>
  );
}
