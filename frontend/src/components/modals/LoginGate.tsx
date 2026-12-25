'use client';

import { Button, Form, Input, Modal } from 'antd';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useNotify } from '@/lib/notify';
import { InlineAlert } from '../InlineAlert';
import { LanguageSwitcher } from '../LanguageSwitcher';
import { ManagerPasswordForm } from './ManagerPasswordForm';

/** Blocking sign-in. Shown whenever nobody (staff or manager) is signed in, including after a session expires. */
export function LoginGate() {
  const { t } = useTranslation('auth');
  const auth = useAuth();
  const notify = useNotify();
  const [mode, setMode] = useState<'staff' | 'manager'>('staff');
  const [name, setName] = useState(auth.staff.name);
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);
  const setup = !auth.manager.configured;

  const submit = async () => {
    if (!name.trim() || !password) {
      const msg = t('login.missingCredentials');
      setFormError(msg);
      notify.warning(msg);
      return;
    }
    setFormError(null);
    setBusy(true);
    const err = await auth.staffLogin(name.trim(), password);
    setBusy(false);
    if (err) {
      setFormError(err);
      notify.error(err);
    } else {
      setPassword('');
      setFormError(null);
      notify.success(t('login.welcome', { name: name.trim() }));
    }
  };

  const titleText =
    mode === 'staff'
      ? t('login.staffTitle')
      : setup
        ? t('login.managerSetupTitle')
        : t('login.managerTitle');

  return (
    <Modal
      open={auth.ready && !auth.isAuthed}
      centered
      width={510}
      footer={null}
      closable={false}
      maskClosable={false}
      keyboard={false}
      title={
        <div className="login-modal-head">
          <h1 className="login-modal-title">{titleText}</h1>
          <LanguageSwitcher />
        </div>
      }
    >
      {mode === 'staff' ? (
        <>
          {auth.expired ? (
            <InlineAlert variant="warning">{t('login.expiredNotice')}</InlineAlert>
          ) : (
            <p className="modal-sub">{t('login.subtitle')}</p>
          )}
          {formError ? <InlineAlert variant="error">{formError}</InlineAlert> : null}
          <Form layout="vertical" onFinish={() => void submit()}>
            <Form.Item label={t('login.staffNameLabel')} htmlFor="login-staff-name">
              <Input
                id="login-staff-name"
                value={name}
                onChange={(e) => setName(e.target.value)}
                autoComplete="username"
                autoFocus={!name}
              />
            </Form.Item>
            <Form.Item label={t('login.passwordLabel')} htmlFor="login-staff-password">
              <Input.Password
                id="login-staff-password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete="current-password"
                autoFocus={!!name}
              />
            </Form.Item>
            <Button
              type="primary"
              htmlType="submit"
              block
              disabled={busy}
              aria-busy={busy}
              loading={busy ? { delay: 150 } : false}
            >
              {t('login.submit')}
            </Button>
          </Form>
          <p style={{ textAlign: 'center', margin: '14px 0 0' }}>
            <Button
              type="link"
              onClick={() => {
                setFormError(null);
                setMode('manager');
              }}
            >
              {setup ? t('login.switchToManagerSetup') : t('login.switchToManager')}
            </Button>
          </p>
        </>
      ) : (
        <>
          <p className="modal-sub">
            {setup ? t('login.managerSetupSubtitle') : t('login.managerSubtitle')}
          </p>
          <ManagerPasswordForm onDone={() => setMode('staff')} notify={(msg) => notify.info(msg)} />
          <p style={{ textAlign: 'center', margin: '14px 0 0' }}>
            <Button type="link" onClick={() => setMode('staff')}>
              {t('login.backToStaff')}
            </Button>
          </p>
        </>
      )}
    </Modal>
  );
}
