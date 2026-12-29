'use client';

import { Spin } from 'antd';
import { useRouter } from 'next/navigation';
import { useEffect, type ReactNode } from 'react';
import { useAuth } from '@/context/AuthContext';
import { BoardProvider } from '@/context/BoardContext';
import { StudioProvider, useStudio } from '@/context/StudioContext';
import { AppShell } from './AppShell';
import { LoginScreen } from './auth/LoginScreen';

function Inner({ children }: { children: ReactNode }) {
  const auth = useAuth();
  const studio = useStudio();
  const router = useRouter();

  useEffect(() => {
    if (auth.ready && auth.isPlatformAdmin) {
      router.replace('/platform');
    }
  }, [auth.ready, auth.isPlatformAdmin, router]);

  if (!auth.ready || auth.isPlatformAdmin) {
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
    <AppShell>{children}</AppShell>
  ) : (
    <main aria-label="Favori Foto" style={{ minHeight: '100vh', display: 'grid', placeItems: 'center' }}>
      <Spin size="large" />
    </main>
  );
}

export function StaffApp({ children }: { children: ReactNode }) {
  return (
    <StudioProvider>
      <BoardProvider>
        <Inner>{children}</Inner>
      </BoardProvider>
    </StudioProvider>
  );
}
