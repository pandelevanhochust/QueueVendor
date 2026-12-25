'use client';

import { Spin } from 'antd';
import { AuthProvider, useAuth } from '@/context/AuthContext';
import { QueueProvider, useQueue } from '@/context/QueueContext';
import { AppShell } from './AppShell';
import { CleaningReminder } from './CleaningReminder';
import { LoginGate } from './modals/LoginGate';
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
  return (
    <>
      {q.booted && <AppShell />}
      {!auth.isAuthed && !q.booted && <main aria-label="Favori Foto" style={{ minHeight: '100vh' }} />}
      <LoginGate />
      <ModalHost />
      <CleaningReminder />
    </>
  );
}

export function StaffApp() {
  return (
    <AuthProvider>
      <QueueProvider>
        <Inner />
      </QueueProvider>
    </AuthProvider>
  );
}
