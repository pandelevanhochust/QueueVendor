'use client';

import { Button, Input } from 'antd';
import Link from 'next/link';
import { usePathname, useRouter } from 'next/navigation';
import { useEffect, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useNotify } from '@/lib/notify';
import { InlineAlert } from '../InlineAlert';
import { LanguageSwitcher } from '../LanguageSwitcher';

/** Unified accessible login page for Owner Admin, Co-Admin, and Staff. */
export function LoginScreen() {
  const { t } = useTranslation(['auth', 'common']);
  const auth = useAuth();
  const notify = useNotify();
  const pathname = usePathname();
  const router = useRouter();
  const [loginId, setLoginId] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  useEffect(() => {
    if (pathname === '/login' && auth.ready && auth.isAuthed) {
      router.replace(auth.isPlatformAdmin ? '/platform' : '/queue');
    }
  }, [pathname, auth.ready, auth.isAuthed, auth.isPlatformAdmin, router]);

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (!loginId.trim() || !password) {
      const msg = t('auth:login.missingCredentials');
      setFormError(msg);
      return;
    }
    setFormError(null);
    setBusy(true);
    const res = await auth.login(loginId.trim(), password);
    setBusy(false);
    if (!res.ok) {
      const msg = res.error ?? t('errors:UNKNOWN_ERROR');
      setFormError(msg);
      notify.error(msg);
    } else {
      setPassword('');
      setFormError(null);
      notify.success(t('auth:login.welcome', { name: res.account?.displayName || loginId.trim() }));
    }
  };

  return (
    <main className="auth-page" aria-labelledby="login-heading">
      <div className="auth-card">
        <div className="auth-brand-row">
          <div className="auth-brand">
            <span className="brandmark" aria-hidden="true">❋</span>
            <div>
              <strong className="auth-brand-name">{t('common:brand.name')}</strong>
              <span className="auth-brand-sub">{t('common:brand.tagline')}</span>
            </div>
          </div>
          <LanguageSwitcher />
        </div>

        <h1 id="login-heading" className="auth-title">
          {t('auth:login.title')}
        </h1>
        <p className="auth-subtitle">{t('auth:login.subtitle')}</p>

        {auth.expired ? (
          <InlineAlert variant="warning">{t('auth:login.expiredNotice')}</InlineAlert>
        ) : null}
        {formError ? <InlineAlert variant="error">{formError}</InlineAlert> : null}

        <form onSubmit={(e) => void handleSubmit(e)} noValidate className="auth-form">
          <div className="auth-field">
            <label htmlFor="login-identifier" className="auth-label">
              {t('auth:login.identifierLabel')}
            </label>
            <Input
              id="login-identifier"
              size="large"
              value={loginId}
              placeholder={t('auth:login.identifierPlaceholder')}
              onChange={(e) => setLoginId(e.target.value)}
              autoComplete="username"
              autoFocus
            />
          </div>

          <div className="auth-field">
            <label htmlFor="login-password" className="auth-label">
              {t('auth:login.passwordLabel')}
            </label>
            <Input.Password
              id="login-password"
              size="large"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              autoComplete="current-password"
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
            {t('auth:login.submit')}
          </Button>
        </form>

        <p className="auth-hint">{t('auth:login.staffHint')}</p>

        <div className="auth-footer">
          <span>{t('auth:login.noStudioYet')}</span>{' '}
          <Link href="/signup" className="auth-link">
            {t('auth:login.goToSignUp')}
          </Link>
        </div>
      </div>
    </main>
  );
}
