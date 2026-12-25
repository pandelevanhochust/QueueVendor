'use client';

import { Button, Input } from 'antd';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useEffect, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useNotify } from '@/lib/notify';
import { InlineAlert } from '../InlineAlert';
import { LanguageSwitcher } from '../LanguageSwitcher';

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/** Dedicated bilingual Studio Sign-Up page creating a new isolated Studio + Owner Admin. */
export function SignUpScreen() {
  const { t } = useTranslation(['auth', 'common']);
  const auth = useAuth();
  const notify = useNotify();
  const router = useRouter();

  const [studioName, setStudioName] = useState('');
  const [ownerName, setOwnerName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [formError, setFormError] = useState<string | null>(null);

  useEffect(() => {
    if (auth.ready && auth.isAuthed) {
      router.replace('/');
    }
  }, [auth.ready, auth.isAuthed, router]);

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    const sName = studioName.trim();
    const oName = ownerName.trim();
    const em = email.trim();
    if (!sName || !oName || !em || !password) {
      setFormError(t('auth:signup.missingFields'));
      return;
    }
    if (!EMAIL_RE.test(em)) {
      setFormError(t('auth:signup.invalidEmail'));
      return;
    }
    if (password.length < 8) {
      setFormError(t('auth:signup.passwordTooShort'));
      return;
    }

    setFormError(null);
    setBusy(true);
    const res = await auth.signUp({
      studioName: sName,
      ownerName: oName,
      email: em,
      password,
    });
    setBusy(false);

    if (!res.ok) {
      const msg = res.error ?? t('errors:UNKNOWN_ERROR');
      setFormError(msg);
      notify.error(msg);
      return;
    }

    notify.success(t('auth:signup.created', { studio: res.studio?.name || sName }));
    router.replace('/');
  };

  return (
    <main className="auth-page" aria-labelledby="signup-heading">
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

        <h1 id="signup-heading" className="auth-title">
          {t('auth:signup.title')}
        </h1>
        <p className="auth-subtitle">{t('auth:signup.subtitle')}</p>

        {formError ? <InlineAlert variant="error">{formError}</InlineAlert> : null}

        <form onSubmit={(e) => void handleSubmit(e)} noValidate className="auth-form">
          <div className="auth-field">
            <label htmlFor="signup-studio-name" className="auth-label">
              {t('auth:signup.studioNameLabel')}
            </label>
            <Input
              id="signup-studio-name"
              size="large"
              value={studioName}
              placeholder={t('auth:signup.studioNamePlaceholder')}
              onChange={(e) => setStudioName(e.target.value)}
              autoComplete="organization"
              autoFocus
            />
          </div>

          <div className="auth-field">
            <label htmlFor="signup-owner-name" className="auth-label">
              {t('auth:signup.ownerNameLabel')}
            </label>
            <Input
              id="signup-owner-name"
              size="large"
              value={ownerName}
              placeholder={t('auth:signup.ownerNamePlaceholder')}
              onChange={(e) => setOwnerName(e.target.value)}
              autoComplete="name"
            />
          </div>

          <div className="auth-field">
            <label htmlFor="signup-email" className="auth-label">
              {t('auth:signup.emailLabel')}
            </label>
            <Input
              id="signup-email"
              type="email"
              size="large"
              value={email}
              placeholder={t('auth:signup.emailPlaceholder')}
              onChange={(e) => setEmail(e.target.value)}
              autoComplete="email"
            />
          </div>

          <div className="auth-field">
            <label htmlFor="signup-password" className="auth-label">
              {t('auth:signup.passwordLabel')}
            </label>
            <Input.Password
              id="signup-password"
              size="large"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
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
            {t('auth:signup.submit')}
          </Button>
        </form>

        <div className="auth-footer">
          <span>{t('auth:signup.alreadyHaveAccount')}</span>{' '}
          <Link href="/" className="auth-link">
            {t('auth:signup.goToLogin')}
          </Link>
        </div>
      </div>
    </main>
  );
}
