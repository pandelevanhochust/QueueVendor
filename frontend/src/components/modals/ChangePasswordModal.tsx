'use client';

import { Button, Input } from 'antd';
import { useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useNotify } from '@/lib/notify';
import { Frame } from '../Frame';
import { InlineAlert } from '../InlineAlert';

interface ChangePasswordModalProps {
  onClose: () => void;
}

/** In-app self password change available to Owner Admin, Co-Admin, and Staff. */
export function ChangePasswordModal({ onClose }: ChangePasswordModalProps) {
  const { t } = useTranslation('auth');
  const auth = useAuth();
  const notify = useNotify();

  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const minLen = auth.isAdmin ? 8 : 6;

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (!currentPassword || !newPassword || !confirmPassword) {
      setError(t('password.missingFields'));
      return;
    }
    if (newPassword.length < minLen) {
      setError(t('password.tooShort', { min: minLen }));
      return;
    }
    if (newPassword !== confirmPassword) {
      setError(t('password.mismatch'));
      return;
    }

    setError(null);
    setBusy(true);
    const err = await auth.changePassword(currentPassword, newPassword);
    setBusy(false);

    if (err) {
      setError(err);
      notify.error(err);
      return;
    }
    notify.success(t('password.updated'));
    onClose();
  };

  return (
    <Frame title={t('password.title')} subtitle={t('password.subtitle')} onClose={onClose}>
      {error ? <InlineAlert variant="error">{error}</InlineAlert> : null}
      <form onSubmit={(e) => void handleSubmit(e)} noValidate className="auth-form">
        <div className="auth-field">
          <label htmlFor="pw-current" className="auth-label">
            {t('password.currentLabel')}
          </label>
          <Input.Password
            id="pw-current"
            size="large"
            value={currentPassword}
            onChange={(e) => setCurrentPassword(e.target.value)}
            autoComplete="current-password"
            autoFocus
          />
        </div>

        <div className="auth-field">
          <label htmlFor="pw-new" className="auth-label">
            {t('password.newLabel')}
          </label>
          <Input.Password
            id="pw-new"
            size="large"
            value={newPassword}
            onChange={(e) => setNewPassword(e.target.value)}
            autoComplete="new-password"
          />
        </div>

        <div className="auth-field">
          <label htmlFor="pw-confirm" className="auth-label">
            {t('password.confirmLabel')}
          </label>
          <Input.Password
            id="pw-confirm"
            size="large"
            value={confirmPassword}
            onChange={(e) => setConfirmPassword(e.target.value)}
            autoComplete="new-password"
          />
        </div>

        <Button
          type="primary"
          htmlType="submit"
          size="large"
          block
          className="auth-submit-btn"
          disabled={busy}
          aria-busy={busy}
          loading={busy ? { delay: 150 } : false}
        >
          {t('password.submit')}
        </Button>
      </form>
    </Frame>
  );
}
