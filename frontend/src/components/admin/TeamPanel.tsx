'use client';

import { Button, Input, Modal, Popconfirm, Table } from 'antd';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { api, translateApiError } from '@/lib/api';
import { useNotify } from '@/lib/notify';
import type { AccountRole, AuthAccount } from '@/lib/types';
import { InlineAlert } from '../InlineAlert';

/**
 * Reusable Studio Team management panel (embedded in Studio Admin -> Team).
 * - Owner Admin: creates, resets passwords for, deactivates/reactivates, and deletes Co-Admins & Staff.
 * - Co-Admin: creates, resets passwords for, deactivates/reactivates, and deletes Staff only.
 */
export function TeamPanel({ onSessionExpired }: { onSessionExpired?: () => void }) {
  const { t } = useTranslation(['admin', 'common', 'errors']);
  const auth = useAuth();
  const notify = useNotify();

  const [rows, setRows] = useState<AuthAccount[]>([]);
  const [loading, setLoading] = useState(true);
  const [listError, setListError] = useState<string | null>(null);

  const [displayName, setDisplayName] = useState('');
  const [loginId, setLoginId] = useState('');
  const [role, setRole] = useState<'STAFF' | 'CO_ADMIN'>('STAFF');
  const [password, setPassword] = useState('');
  const [creating, setCreating] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  const [resetTarget, setResetTarget] = useState<AuthAccount | null>(null);
  const [resetPasswordVal, setResetPasswordVal] = useState('');
  const [resetBusy, setResetBusy] = useState(false);
  const [resetError, setResetError] = useState<string | null>(null);

  const [busyRowId, setBusyRowId] = useState<number | null>(null);

  const handleExpired = useCallback(() => {
    auth.markExpired();
    onSessionExpired?.();
  }, [auth, onSessionExpired]);

  const canManageRow = (row: AuthAccount): boolean => {
    if (!auth.account || row.id === auth.account.id) return false;
    if (row.role === 'OWNER_ADMIN') return false;
    if (row.role === 'CO_ADMIN') return auth.isOwnerAdmin;
    return auth.isAdmin;
  };

  const load = useCallback(async () => {
    setListError(null);
    try {
      const r = await api('/api/team/accounts');
      if (r.status === 401) {
        handleExpired();
        return;
      }
      if (!r.ok) {
        setListError(translateApiError(r));
        return;
      }
      setRows((r.data?.accounts ?? []) as AuthAccount[]);
    } catch {
      setListError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setLoading(false);
    }
  }, [handleExpired]);

  useEffect(() => {
    void load();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const handleCreate = async (e: FormEvent) => {
    e.preventDefault();
    const dName = displayName.trim();
    const lId = loginId.trim();
    const targetRole: AccountRole = auth.isOwnerAdmin ? role : 'STAFF';
    const minLen = targetRole === 'CO_ADMIN' ? 8 : 6;

    if (!dName || !lId || !password) {
      setFormError(t('admin:team.missingFields'));
      return;
    }
    if (password.length < minLen) {
      setFormError(t('errors:PASSWORD_TOO_SHORT', { min: minLen }));
      return;
    }

    setFormError(null);
    setCreating(true);
    try {
      const r = await api('/api/team/accounts', {
        body: { displayName: dName, loginId: lId, role: targetRole, password },
      });
      if (r.status === 401) {
        handleExpired();
        return;
      }
      if (!r.ok) {
        const msg = translateApiError(r);
        setFormError(msg);
        notify.error(msg);
        return;
      }
      notify.success(
        t('admin:team.created', {
          role: t(`admin:roles.${targetRole}`),
          name: r.data.displayName || dName,
        }),
      );
      setDisplayName('');
      setLoginId('');
      setPassword('');
      setRole('STAFF');
      await load();
    } catch {
      const msg = translateApiError({ data: { code: 'NETWORK_ERROR' } });
      setFormError(msg);
      notify.error(msg);
    } finally {
      setCreating(false);
    }
  };

  const handleResetPassword = async () => {
    if (!resetTarget) return;
    const minLen = resetTarget.role === 'CO_ADMIN' ? 8 : 6;
    if (resetPasswordVal.length < minLen) {
      setResetError(t('errors:PASSWORD_TOO_SHORT', { min: minLen }));
      return;
    }
    setResetError(null);
    setResetBusy(true);
    try {
      const r = await api(`/api/team/accounts/${resetTarget.id}/password`, {
        body: { password: resetPasswordVal },
      });
      if (r.status === 401) {
        handleExpired();
        return;
      }
      if (!r.ok) {
        setResetError(translateApiError(r));
        return;
      }
      notify.success(t('admin:team.resetSuccess', { name: resetTarget.displayName }));
      setResetTarget(null);
      setResetPasswordVal('');
    } catch {
      setResetError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setResetBusy(false);
    }
  };

  const handleToggleActive = async (row: AuthAccount) => {
    setBusyRowId(row.id);
    try {
      const nextActive = !row.active;
      const r = await api(`/api/team/accounts/${row.id}`, {
        method: 'PATCH',
        body: { active: nextActive },
      });
      if (r.status === 401) {
        handleExpired();
        return;
      }
      if (!r.ok) {
        notify.error(translateApiError(r));
        return;
      }
      notify.success(
        nextActive
          ? t('admin:team.reactivated', { name: row.displayName })
          : t('admin:team.deactivated', { name: row.displayName }),
      );
      await load();
    } catch {
      notify.error(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setBusyRowId(null);
    }
  };

  const handleDelete = async (row: AuthAccount) => {
    setBusyRowId(row.id);
    try {
      const r = await api(`/api/team/accounts/${row.id}`, { method: 'DELETE' });
      if (r.status === 401) {
        handleExpired();
        return;
      }
      if (!r.ok) {
        notify.error(translateApiError(r));
        return;
      }
      notify.success(t('admin:team.deleted', { name: row.displayName }));
      await load();
    } catch {
      notify.error(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setBusyRowId(null);
    }
  };

  const studioName = auth.studio?.name || t('common:brand.name');
  const subtitle = auth.isOwnerAdmin
    ? t('admin:team.subtitleOwner', { studio: studioName })
    : t('admin:team.subtitleCoAdmin', { studio: studioName });

  const passwordHint =
    auth.isOwnerAdmin && role === 'CO_ADMIN'
      ? t('admin:team.passwordHintAdmin')
      : t('admin:team.passwordHintStaff');

  return (
    <div className="admin-panel-stack">
      <section className="card admin-card" aria-labelledby="team-list-heading">
        <div className="cardhead">
          <div>
            <h2 id="team-list-heading">{t('admin:team.title')}</h2>
            <div className="sub">{subtitle}</div>
          </div>
        </div>
        <div className="admin-card-body">
          {listError ? <InlineAlert variant="error">{listError}</InlineAlert> : null}

          <Table<AuthAccount>
            size="small"
            rowKey="id"
            loading={loading}
            pagination={false}
            scroll={{ x: true }}
            locale={{ emptyText: t('admin:team.empty') }}
            dataSource={rows}
            columns={[
              {
                title: t('admin:team.colName'),
                dataIndex: 'displayName',
                render: (val: string, row: AuthAccount) => (
                  <span>
                    <strong>{val}</strong>
                    {auth.account?.id === row.id ? (
                      <span className="team-badge team-badge--you">{t('admin:team.youBadge')}</span>
                    ) : null}
                  </span>
                ),
              },
              { title: t('admin:team.colLoginId'), dataIndex: 'loginId' },
              {
                title: t('admin:team.colRole'),
                dataIndex: 'role',
                render: (r: AccountRole) => (
                  <span className={`team-badge team-badge--${r.toLowerCase()}`}>
                    {t(`admin:roles.${r}`)}
                  </span>
                ),
              },
              {
                title: t('admin:team.colStatus'),
                dataIndex: 'active',
                render: (active: boolean) => (
                  <span className={`team-status ${active ? 'is-active' : 'is-inactive'}`}>
                    {active ? t('admin:team.statusActive') : t('admin:team.statusInactive')}
                  </span>
                ),
              },
              {
                title: t('admin:team.colActions'),
                key: 'actions',
                align: 'right',
                render: (_, row) =>
                  canManageRow(row) ? (
                    <div className="team-row-actions">
                      <Button
                        size="small"
                        className="touch-btn-sm"
                        disabled={busyRowId === row.id}
                        onClick={() => {
                          setResetError(null);
                          setResetPasswordVal('');
                          setResetTarget(row);
                        }}
                      >
                        {t('admin:team.resetPassword')}
                      </Button>
                      <Button
                        size="small"
                        className="touch-btn-sm"
                        disabled={busyRowId === row.id}
                        onClick={() => void handleToggleActive(row)}
                      >
                        {row.active ? t('admin:team.deactivate') : t('admin:team.reactivate')}
                      </Button>
                      <Popconfirm
                        title={t('admin:team.deleteConfirm', { name: row.displayName })}
                        description={t('admin:team.deleteDesc')}
                        okText={t('admin:team.delete')}
                        cancelText={t('common:actions.cancel')}
                        okButtonProps={{ danger: true }}
                        onConfirm={() => void handleDelete(row)}
                      >
                        <Button size="small" className="touch-btn-sm" danger disabled={busyRowId === row.id}>
                          {t('admin:team.delete')}
                        </Button>
                      </Popconfirm>
                    </div>
                  ) : (
                    <span aria-hidden="true">—</span>
                  ),
              },
            ]}
          />

          <section className="team-create-section" aria-labelledby="team-create-heading">
            <h3 id="team-create-heading" className="team-create-title">
              {t('admin:team.addTitle')}
            </h3>
            {formError ? <InlineAlert variant="error">{formError}</InlineAlert> : null}
            <form onSubmit={(e) => void handleCreate(e)} noValidate className="auth-form">
              <div className="formrow">
                <div className="auth-field">
                  <label htmlFor="team-display-name" className="auth-label">
                    {t('admin:team.displayNameLabel')}
                  </label>
                  <Input
                    id="team-display-name"
                    value={displayName}
                    placeholder={t('admin:team.displayNamePlaceholder')}
                    onChange={(e) => setDisplayName(e.target.value)}
                  />
                </div>

                <div className="auth-field">
                  <label htmlFor="team-login-id" className="auth-label">
                    {t('admin:team.loginIdLabel')}
                  </label>
                  <Input
                    id="team-login-id"
                    value={loginId}
                    placeholder={t('admin:team.loginIdPlaceholder')}
                    onChange={(e) => setLoginId(e.target.value)}
                    autoComplete="off"
                  />
                </div>
              </div>

              <div className="formrow">
                {auth.isOwnerAdmin ? (
                  <div className="auth-field">
                    <label htmlFor="team-role" className="auth-label">
                      {t('admin:team.roleLabel')}
                    </label>
                    <select
                      id="team-role"
                      className="native-select"
                      value={role}
                      onChange={(e) => setRole(e.target.value as 'STAFF' | 'CO_ADMIN')}
                    >
                      <option value="STAFF">{t('admin:roles.STAFF')}</option>
                      <option value="CO_ADMIN">{t('admin:roles.CO_ADMIN')}</option>
                    </select>
                  </div>
                ) : null}

                <div className="auth-field">
                  <label htmlFor="team-password" className="auth-label">
                    {t('admin:team.passwordLabel')} ({passwordHint})
                  </label>
                  <Input.Password
                    id="team-password"
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    autoComplete="new-password"
                  />
                </div>
              </div>

              <Button
                type="primary"
                htmlType="submit"
                className="auth-submit-btn"
                disabled={creating}
                aria-busy={creating}
                loading={creating ? { delay: 150 } : false}
              >
                {t('admin:team.createSubmit')}
              </Button>
            </form>
          </section>
        </div>
      </section>

      <Modal
        open={!!resetTarget}
        centered
        title={t('admin:team.resetTitle', { name: resetTarget?.displayName ?? '' })}
        okText={t('common:actions.save')}
        cancelText={t('common:actions.cancel')}
        confirmLoading={resetBusy}
        onOk={() => void handleResetPassword()}
        onCancel={() => {
          setResetTarget(null);
          setResetPasswordVal('');
          setResetError(null);
        }}
      >
        {resetError ? <InlineAlert variant="error">{resetError}</InlineAlert> : null}
        <div className="auth-field">
          <label htmlFor="team-reset-password" className="auth-label">
            {t('admin:team.resetNewPasswordLabel')} (
            {resetTarget?.role === 'CO_ADMIN'
              ? t('admin:team.passwordHintAdmin')
              : t('admin:team.passwordHintStaff')}
            )
          </label>
          <Input.Password
            id="team-reset-password"
            value={resetPasswordVal}
            onChange={(e) => setResetPasswordVal(e.target.value)}
            autoComplete="new-password"
          />
        </div>
      </Modal>
    </div>
  );
}
