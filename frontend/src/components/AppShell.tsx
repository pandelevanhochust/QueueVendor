'use client';

import { Button, Layout, Menu, Segmented } from 'antd';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useQueue } from '@/context/QueueContext';
import { useNotify } from '@/lib/notify';
import { GuestPreview } from './GuestPreview';
import { LanguageSwitcher } from './LanguageSwitcher';
import { StaffPanel } from './StaffPanel';

const { Sider, Content } = Layout;

export function AppShell() {
  const { t } = useTranslation(['common', 'admin', 'auth']);
  const auth = useAuth();
  const q = useQueue();
  const notify = useNotify();

  const displayName = auth.account?.displayName || '';
  const roleLabel = auth.account ? t(`admin:roles.${auth.account.role}`) : '';
  const studioName = auth.studio?.name || t('common:brand.name');
  const initials = (displayName || 'FF')
    .split(/\s+/)
    .filter(Boolean)
    .map((x) => x[0])
    .join('')
    .slice(0, 2)
    .toUpperCase();

  const nav = [
    { key: 'rooms', icon: <span className="nav-ico" aria-hidden="true">▦</span>, label: t('common:nav.queueBoard') },
    { key: 'staff', icon: <span className="nav-ico" aria-hidden="true">◷</span>, label: t('common:nav.shiftsCleaning') },
    { key: 'customers', icon: <span className="nav-ico" aria-hidden="true">♧</span>, label: t('common:nav.guestsFeedback') },
    ...(auth.isAdmin
      ? [{ key: 'admin', icon: <span className="nav-ico" aria-hidden="true">▤</span>, label: t('common:nav.studioAdmin') }]
      : []),
  ];

  const handleNavClick = (key: string) => {
    if (key === 'admin' && auth.isAdmin) {
      q.openModal({ type: 'team' });
    } else if (key !== 'rooms') {
      q.toast(`${t(`common:nav.${key === 'staff' ? 'shiftsCleaning' : 'guestsFeedback'}`)}`);
    }
  };

  return (
    <Layout className="app-shell" hasSider>
      <Sider className="side" width={240} collapsedWidth={58} breakpoint="lg" trigger={null} theme="light">
        <div className="brand">
          <div className="brandmark" aria-hidden="true">❋</div>
          <div>
            <b>{studioName}</b>
            <small>{t('common:brand.tagline')}</small>
          </div>
        </div>
        <div className="navlabel">{t('common:nav.workspace')}</div>
        <Menu
          mode="inline"
          selectedKeys={['rooms']}
          items={nav}
          onClick={({ key }) => handleNavClick(key)}
        />
        <div className="sidebottom">
          <div className="avatar" aria-hidden="true">{initials}</div>
          <div>
            <b>{displayName}</b>
            <small>{roleLabel}</small>
          </div>
        </div>
      </Sider>
      <Layout style={{ background: 'transparent', minWidth: 0 }}>
        <Content className="main">
          <header className="top">
            <div className="crumb">
              {studioName}　/　<b>{q.view === 'staff' ? t('common:nav.queueBoard') : t('admin:tabs.guestPreview')}</b>
            </div>
            <div className="topright">
              <div className="live"><i />{q.checkedIn.length} {t('admin:roles.STAFF')}</div>
              <LanguageSwitcher />
              <Segmented
                value={q.view}
                onChange={(v) => q.setView(v as 'staff' | 'guest')}
                options={[
                  { label: t('common:nav.queueBoard'), value: 'staff' },
                  { label: t('admin:tabs.guestPreview'), value: 'guest' },
                ]}
              />
              <div className="manager-tools">
                {auth.isAdmin && (
                  <>
                    <Button size="small" onClick={() => q.openModal({ type: 'team' })}>
                      {t('admin:actions.manageTeam')}
                    </Button>
                    <Button size="small" onClick={() => q.openModal({ type: 'managerRooms' })}>
                      {t('admin:tabs.rooms')}
                    </Button>
                    <Button size="small" onClick={() => q.openModal({ type: 'managerStorage' })}>
                      {t('admin:tabs.reports')}
                    </Button>
                  </>
                )}
                <Button size="small" onClick={() => q.openModal({ type: 'changePassword' })}>
                  {t('admin:actions.changePassword')}
                </Button>
                <Button
                  size="small"
                  onClick={async () => {
                    await auth.logout();
                    notify.info(t('auth:login.signedOut'));
                  }}
                >
                  {t('common:actions.signOut')}
                </Button>
              </div>
            </div>
          </header>
          {q.view === 'staff' ? <StaffPanel /> : <GuestPreview />}
        </Content>
      </Layout>
    </Layout>
  );
}
