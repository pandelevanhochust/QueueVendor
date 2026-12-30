'use client';

import { Button } from 'antd';
import Link from 'next/link';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useBoard } from '@/context/BoardContext';
import { useStudio } from '@/context/StudioContext';
import { useNotify } from '@/lib/notify';
import type { NavSection } from '@/lib/types';
import { useLanguage } from './I18nProvider';
import { InlineAlert } from './InlineAlert';
import { LanguageSwitcher } from './LanguageSwitcher';
import { ChangePasswordModal } from './modals/ChangePasswordModal';
import { OnlineBookingBell } from './OnlineBookingBell';
import { TopbarClock } from './TopbarClock';

interface NavItem {
  id: NavSection;
  href: string;
  icon: string;
  label: string;
}

export function AppShell({ children }: { children: ReactNode }) {
  const { t } = useTranslation(['common', 'admin', 'auth', 'shifts']);
  const { language } = useLanguage();
  const auth = useAuth();
  const board = useBoard();
  const studio = useStudio();
  const notify = useNotify();

  const [collapsed, setCollapsed] = useState(false);
  const [accountMenuOpen, setAccountMenuOpen] = useState(false);
  const [changePasswordOpen, setChangePasswordOpen] = useState(false);
  const accountMenuRef = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!accountMenuOpen) return;
    const onPointerDown = (e: MouseEvent) => {
      if (accountMenuRef.current && !accountMenuRef.current.contains(e.target as Node)) {
        setAccountMenuOpen(false);
      }
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setAccountMenuOpen(false);
    };
    document.addEventListener('mousedown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('mousedown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [accountMenuOpen]);

  const displayName = auth.account?.displayName || '';
  const roleLabel = auth.account ? t(`admin:roles.${auth.account.role}`) : '';
  const studioName = studio.settings?.name || auth.studio?.name || t('common:brand.name');
  const dayDate = board.operatingDay?.dayDate || studio.operatingDay?.dayDate || '';
  const isOffline = studio.connectionStatus === 'offline' || board.offline;
  const initials = (displayName || 'FF')
    .split(/\s+/)
    .filter(Boolean)
    .map((x) => x[0])
    .join('')
    .slice(0, 2)
    .toUpperCase();

  const navItems: NavItem[] = [
    { id: 'queue', href: '/queue', icon: '▦', label: t('common:nav.queueBoard') },
    { id: 'shifts', href: '/shifts', icon: '◷', label: t('common:nav.shiftsCleaning') },
    { id: 'guests', href: '/guests', icon: '♧', label: t('common:nav.guestsFeedback') },
    {
      id: 'admin',
      href: auth.isAdmin ? '/admin/rooms-hours' : '/admin/guest-preview',
      icon: '▤',
      label: t('common:nav.studioAdmin'),
    },
  ];

  const myDueTasks = studio.taskBoard?.myDueTasks ?? [];
  const primaryDueTask = myDueTasks[0] ?? null;

  const handleSignOut = async () => {
    setAccountMenuOpen(false);
    await auth.logout();
    notify.info(t('auth:login.signedOut'));
  };

  const handleBannerMarkDone = async () => {
    if (!primaryDueTask) return;
    const res = await studio.completeTask(primaryDueTask.id);
    if (!res.ok) {
      notify.error(res.error || t('common:status.error'));
      return;
    }
    const latest = res.data?.history?.[0];
    notify.success(
      t('shifts:tasks.doneSuccess', {
        title: primaryDueTask.title,
        name: latest?.completedByName || displayName,
        time: latest?.completedTime || '',
      }),
    );
  };

  const handleBannerSnooze = async () => {
    if (!primaryDueTask) return;
    const res = await studio.snoozeTask(primaryDueTask.id);
    if (!res.ok) {
      notify.error(res.error || t('common:status.error'));
      return;
    }
    const updated = res.data?.task;
    notify.info(
      t('shifts:tasks.snoozeSuccess', {
        title: primaryDueTask.title,
        time: updated?.snoozedUntilTime || '',
      }),
    );
  };

  return (
    <div className={`shell-layout ${collapsed ? 'is-collapsed' : ''}`}>
      {/* Desktop & tablet collapsible sidebar (>= 768px) */}
      <aside className="shell-sidebar" aria-label={t('common:nav.workspace')}>
        <div className="shell-sidebar-head">
          <div className="shell-brand">
            <div className="brandmark" aria-hidden="true">
              ❋
            </div>
            {!collapsed ? (
              <div className="shell-brand-text">
                <strong>{studioName}</strong>
                <small>{t('common:brand.tagline')}</small>
              </div>
            ) : null}
          </div>
          <button
            type="button"
            className="shell-collapse-btn"
            aria-label={collapsed ? t('common:nav.expandSidebar') : t('common:nav.collapseSidebar')}
            aria-expanded={!collapsed}
            onClick={() => setCollapsed((c) => !c)}
          >
            <span aria-hidden="true">{collapsed ? '»' : '«'}</span>
          </button>
        </div>

        {!collapsed ? <div className="navlabel">{t('common:nav.workspace')}</div> : null}

        <nav className="shell-nav" aria-label={t('common:nav.primaryNav')}>
          {navItems.map((item) => {
            const active = studio.activeSection === item.id;
            return (
              <Link
                key={item.id}
                href={item.href}
                className={`shell-nav-btn ${active ? 'is-active' : ''}`}
                aria-current={active ? 'page' : undefined}
                aria-label={collapsed ? item.label : undefined}
                title={collapsed ? item.label : undefined}
              >
                <span className="nav-ico" aria-hidden="true">
                  {item.icon}
                </span>
                {!collapsed ? <span>{item.label}</span> : null}
              </Link>
            );
          })}
        </nav>

        <div className="sidebottom">
          <div className="avatar" aria-hidden="true">
            {initials}
          </div>
          {!collapsed ? (
            <div className="sidebottom-text">
              <b>{displayName}</b>
              <small>{roleLabel}</small>
            </div>
          ) : null}
        </div>
      </aside>

      {/* Main workspace column */}
      <div className="shell-body">
        <header className="shell-topbar">
          <div className="topbar-left">
            <span className="topbar-studio-name">{studioName}</span>
            <TopbarClock
              dayDate={dayDate}
              language={language}
              clockOffsetMs={board.clockOffsetMs}
            />
          </div>

          <div className="topbar-right">
            {myDueTasks.length > 0 ? (
              <button
                type="button"
                className="cleaning-topbar-badge"
                data-testid="task-header-badge"
                aria-label={t('shifts:tasks.dueBadge', { count: myDueTasks.length })}
                onClick={() => studio.setActiveSection('shifts')}
              >
                <span aria-hidden="true">✦</span>
                <span className="cleaning-topbar-badge-text">
                  {t('shifts:tasks.dueBadge', { count: myDueTasks.length })}
                </span>
                <span className="cleaning-topbar-badge-count" aria-hidden="true">
                  {myDueTasks.length}
                </span>
              </button>
            ) : null}

            <OnlineBookingBell />

            <span
              className={`sync-pill ${!isOffline ? 'is-online' : 'is-offline'}`}
              role="status"
            >
              <i aria-hidden="true" />
              {!isOffline ? t('common:status.online') : t('common:status.offline')}
            </span>

            <LanguageSwitcher />

            <div className="account-menu-wrap" ref={accountMenuRef}>
              <button
                type="button"
                className="account-menu-trigger"
                aria-haspopup="menu"
                aria-expanded={accountMenuOpen}
                onClick={() => setAccountMenuOpen((open) => !open)}
              >
                <span className="avatar avatar-sm" aria-hidden="true">
                  {initials}
                </span>
                <span className="account-menu-name">{displayName}</span>
                <span className="sr-only">{t('common:nav.accountMenu')}</span>
                <span aria-hidden="true">▾</span>
              </button>

              {accountMenuOpen ? (
                <div className="account-menu-popover" role="menu">
                  <div className="account-menu-header">
                    <strong>{displayName}</strong>
                    <small>{roleLabel}</small>
                  </div>
                  <button
                    type="button"
                    role="menuitem"
                    className="account-menu-item"
                    onClick={() => {
                      setAccountMenuOpen(false);
                      setChangePasswordOpen(true);
                    }}
                  >
                    {t('admin:actions.changePassword')}
                  </button>
                  <button
                    type="button"
                    role="menuitem"
                    className="account-menu-item is-danger"
                    onClick={() => void handleSignOut()}
                  >
                    {t('common:actions.signOut')}
                  </button>
                </div>
              ) : null}
            </div>
          </div>
        </header>

        <main className="shell-main">
          {isOffline ? (
            <InlineAlert
              variant="warning"
              title={t('common:status.offline')}
              action={
                <Button
                  className="touch-btn-sm"
                  onClick={() => void Promise.all([studio.refreshStudio(), board.syncNow()])}
                >
                  {t('common:actions.retry')}
                </Button>
              }
            >
              {t('common:status.reconnecting')}
            </InlineAlert>
          ) : null}

          {primaryDueTask ? (
            <section
              className="cleaning-due-banner"
              role="region"
              aria-label={t('shifts:tasks.title')}
              data-testid="task-due-banner"
            >
              <div className="cleaning-due-banner-copy">
                <div className="cleaning-due-banner-title-row">
                  <span className="status-pill status-pill--warning">
                    <span aria-hidden="true">✦</span> {t('shifts:tasks.statusDue')}
                  </span>
                  {primaryDueTask.tagName ? (
                    <span
                      className="task-tag-pill"
                      style={{ borderColor: primaryDueTask.tagColor || '#2f6b47' }}
                    >
                      <span
                        className="task-tag-dot"
                        aria-hidden="true"
                        style={{ backgroundColor: primaryDueTask.tagColor || '#2f6b47' }}
                      />
                      <span>{primaryDueTask.tagName}</span>
                    </span>
                  ) : null}
                  <strong>{primaryDueTask.title}</strong>
                  {myDueTasks.length > 1 ? (
                    <span className="cleaning-due-time">
                      {t('shifts:tasks.dueBannerMore', { count: myDueTasks.length - 1 })}
                    </span>
                  ) : null}
                </div>
                {primaryDueTask.checklist.length > 0 ? (
                  <ul className="cleaning-preview-chips">
                    {primaryDueTask.checklist.map((item) => (
                      <li key={item.id} className="cleaning-preview-chip">
                        {item.checked ? '✓ ' : ''}
                        {item.label}
                      </li>
                    ))}
                  </ul>
                ) : null}
              </div>

              <div className="cleaning-banner-actions">
                {studio.activeSection !== 'shifts' ? (
                  <Button
                    className="touch-btn-sm"
                    onClick={() => studio.setActiveSection('shifts')}
                  >
                    {t('shifts:tasks.viewTasks')}
                  </Button>
                ) : null}
                <Button
                  className="touch-btn-sm"
                  disabled={studio.taskBusy}
                  onClick={() => void handleBannerSnooze()}
                >
                  {t('shifts:tasks.snooze20')}
                </Button>
                <Button
                  type="primary"
                  className="touch-btn-sm"
                  disabled={studio.taskBusy}
                  aria-busy={studio.taskBusy}
                  loading={studio.taskBusy ? { delay: 150 } : false}
                  onClick={() => void handleBannerMarkDone()}
                >
                  {t('shifts:tasks.markDone')}
                </Button>
              </div>
            </section>
          ) : null}

          {children}
        </main>
      </div>

      {changePasswordOpen ? (
        <ChangePasswordModal onClose={() => setChangePasswordOpen(false)} />
      ) : null}

      {/* Accessible mobile bottom tab bar (< 768px, >= 44x44px touch targets) */}
      <nav className="mobile-bottom-nav" aria-label={t('common:nav.mobileNav')}>
        {navItems.map((item) => {
          const active = studio.activeSection === item.id;
          return (
            <Link
              key={item.id}
              href={item.href}
              className={`mobile-tab-btn ${active ? 'is-active' : ''}`}
              aria-current={active ? 'page' : undefined}
            >
              <span className="mobile-tab-ico" aria-hidden="true">
                {item.icon}
              </span>
              <span className="mobile-tab-label">{item.label}</span>
            </Link>
          );
        })}
      </nav>
    </div>
  );
}
