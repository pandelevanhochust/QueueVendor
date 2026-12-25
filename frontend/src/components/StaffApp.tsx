'use client';

import { Spin } from 'antd';
import { useAuth } from '@/context/AuthContext';
import { BoardProvider } from '@/context/BoardContext';
import { QueueProvider, useQueue } from '@/context/QueueContext';
import { StudioProvider, useStudio } from '@/context/StudioContext';
import { AppShell } from './AppShell';
import { LoginScreen } from './auth/LoginScreen';
import { ModalHost } from './ModalHost';

function Inner() {
  const auth = useAuth();
  const studio = useStudio();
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
      {studio.ready && q.booted ? (
        <AppShell />
      ) : (
        <main aria-label="Favori Foto" style={{ minHeight: '100vh', display: 'grid', placeItems: 'center' }}>
          <Spin size="large" />
        </main>
      )}
      <ModalHost />
    </>
  );
}

export function StaffApp() {
  return (
    <StudioProvider>
      <BoardProvider>
        <QueueProvider>
          <Inner />
        </QueueProvider>
      </BoardProvider>
    </StudioProvider>
  );
}
