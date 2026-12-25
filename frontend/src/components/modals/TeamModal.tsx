'use client';

import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useQueue } from '@/context/QueueContext';
import { TeamPanel } from '../admin/TeamPanel';
import { Frame } from '../Frame';

export function TeamModal() {
  const { t } = useTranslation(['admin', 'common']);
  const auth = useAuth();
  const q = useQueue();
  const studioName = auth.studio?.name || t('common:brand.name');

  return (
    <Frame title={t('admin:team.title')} subtitle={studioName} width={780} onClose={q.closeModal}>
      <TeamPanel onSessionExpired={q.closeModal} />
    </Frame>
  );
}
