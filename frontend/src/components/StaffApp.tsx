'use client';

import { Spin } from 'antd';
import { useAuth } from '@/context/AuthContext';
import { BoardProvider } from '@/context/BoardContext';
import { StudioProvider, useStudio } from '@/context/StudioContext';
import { AppShell } from './AppShell';
import { LoginScreen } from './auth/LoginScreen';

function Inner() {
  const auth = useAuth();
  const studio = useStudio();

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

  return studio.ready ? (
    <AppShell />
  ) : (
    <main aria-label="Favori Foto" style={{ minHeight: '100vh', display: 'grid', placeItems: 'center' }}>
      <Spin size="large" />
    </main>
  );
}

export function StaffApp() {
  return (
    <StudioProvider>
      <BoardProvider>
        <Inner />
      </BoardProvider>
    </StudioProvider>
  );
}
