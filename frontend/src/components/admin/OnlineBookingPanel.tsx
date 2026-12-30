'use client';

import { Button, Input, Modal, Popconfirm, QRCode } from 'antd';
import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import { api, translateApiError, type ApiResult } from '@/lib/api';
import { VIETQR_BANKS } from '@/lib/banks';
import { copyText } from '@/lib/clipboard';
import { MAX_SHOOTS } from '@/lib/duration';
import { formatVnd } from '@/lib/money';
import { useNotify } from '@/lib/notify';
import type { BookingPackage, OnlineBookingSettings } from '@/lib/types';
import { useLanguage } from '../I18nProvider';
import { InlineAlert } from '../InlineAlert';

const URL_ROOT = '/api/online-booking';
const OTHER_BANK = 'other';

interface PackageDraft {
  id: number | null;
  name: string;
  description: string;
  shootCount: number;
  priceVnd: string;
  active: boolean;
}

const EMPTY_PACKAGE: PackageDraft = {
  id: null,
  name: '',
  description: '',
  shootCount: 1,
  priceVnd: '',
  active: true,
};

/** Business settings of the guest booking app: link, payment and Packages. */
export function OnlineBookingPanel() {
  const { t } = useTranslation(['admin', 'common', 'errors']);
  const { language } = useLanguage();
  const { markExpired } = useAuth();
  const studio = useStudio();
  const notify = useNotify();

  const [settings, setSettings] = useState<OnlineBookingSettings | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  const [paymentOn, setPaymentOn] = useState(false);
  const [bankChoice, setBankChoice] = useState('');
  const [bankBin, setBankBin] = useState('');
  const [accountNumber, setAccountNumber] = useState('');
  const [accountName, setAccountName] = useState('');

  const [draft, setDraft] = useState<PackageDraft | null>(null);
  const [draftError, setDraftError] = useState<string | null>(null);

  const adopt = useCallback((s: OnlineBookingSettings) => {
    setSettings(s);
    setPaymentOn(s.paymentEnabled);
    const bin = s.bankBin ?? '';
    setBankBin(bin);
    setBankChoice(bin && !VIETQR_BANKS.some((b) => b.bin === bin) ? OTHER_BANK : bin);
    setAccountNumber(s.bankAccountNumber ?? '');
    setAccountName(s.bankAccountName ?? '');
  }, []);

  /** Returns the response data, or null after reporting the failure. */
  const call = useCallback(
    async <T,>(
      url: string,
      opts: { method?: string; body?: unknown },
      report: (message: string) => void,
    ): Promise<ApiResult<T> | null> => {
      setBusy(true);
      try {
        const r = await api<T>(url, opts);
        if (r.status === 401) {
          markExpired();
          return null;
        }
        if (!r.ok) {
          report(translateApiError(r));
          return null;
        }
        return r;
      } catch {
        report(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
        return null;
      } finally {
        setBusy(false);
      }
    },
    [markExpired],
  );

  const load = useCallback(async () => {
    setError(null);
    const r = await call<OnlineBookingSettings>(URL_ROOT, {}, setError);
    if (r) adopt(r.data);
  }, [adopt, call]);

  useEffect(() => {
    void load();
  }, [load]);

  if (!settings) {
    return error ? (
      <InlineAlert
        variant="error"
        action={
          <Button className="touch-btn-sm" onClick={() => void load()}>
            {t('common:actions.retry')}
          </Button>
        }
      >
        {error}
      </InlineAlert>
    ) : (
      <p role="status">{t('common:status.loading')}</p>
    );
  }

  const bookingUrl =
    typeof window === 'undefined' ? '' : `${window.location.origin}/book/${settings.bookingCode}`;
  const missing = [
    studio.activeRooms.length === 0 ? t('admin:onlineBooking.needRoom') : null,
    settings.packages.every((p) => !p.active) ? t('admin:onlineBooking.needPackage') : null,
  ].filter(Boolean);

  const patchSettings = async (body: Partial<OnlineBookingSettings>, message: string) => {
    setError(null);
    const r = await call<OnlineBookingSettings>(URL_ROOT, { method: 'PATCH', body }, setError);
    if (!r) return;
    // The on/off switch above must not discard bank details that are still being typed.
    if ('onlineBookingEnabled' in body) setSettings(r.data);
    else adopt(r.data);
    notify.success(message);
  };

  const handleSavePayment = (e: FormEvent) => {
    e.preventDefault();
    void patchSettings(
      {
        paymentEnabled: paymentOn,
        bankBin: bankBin.trim(),
        bankAccountNumber: accountNumber.trim(),
        bankAccountName: accountName.trim(),
      },
      t('admin:onlineBooking.paymentSaved'),
    );
  };

  const handleCopy = async () => {
    if (await copyText(bookingUrl)) notify.success(t('common:actions.copied'));
    else notify.warning(t('admin:onlineBooking.copyFailed'));
  };

  const handleNewLink = async () => {
    setError(null);
    const r = await call<OnlineBookingSettings>(`${URL_ROOT}/link`, { method: 'POST' }, setError);
    if (!r) return;
    setSettings(r.data);
    notify.success(t('admin:onlineBooking.linkReplaced'));
  };

  const handleSavePackage = async () => {
    if (!draft) return;
    const price = Number(draft.priceVnd);
    if (!draft.name.trim()) {
      setDraftError(t('errors:PACKAGE_NAME_REQUIRED'));
      return;
    }
    if (draft.priceVnd === '' || !Number.isInteger(price) || price < 0) {
      setDraftError(t('errors:INVALID_PRICE'));
      return;
    }
    setDraftError(null);
    const r = await call<BookingPackage>(
      draft.id ? `${URL_ROOT}/packages/${draft.id}` : `${URL_ROOT}/packages`,
      {
        method: draft.id ? 'PATCH' : 'POST',
        body: {
          name: draft.name.trim(),
          description: draft.description.trim(),
          shootCount: draft.shootCount,
          priceVnd: price,
          active: draft.active,
        },
      },
      setDraftError,
    );
    if (!r) return;
    setSettings((prev) =>
      prev
        ? {
            ...prev,
            packages: draft.id
              ? prev.packages.map((p) => (p.id === draft.id ? r.data : p))
              : [...prev.packages, r.data],
          }
        : prev,
    );
    setDraft(null);
    notify.success(t('admin:onlineBooking.packageSaved', { name: r.data.name }));
  };

  const handleDeletePackage = async (p: BookingPackage) => {
    setError(null);
    const r = await call(`${URL_ROOT}/packages/${p.id}`, { method: 'DELETE' }, setError);
    if (!r) return;
    setSettings((prev) =>
      prev ? { ...prev, packages: prev.packages.filter((x) => x.id !== p.id) } : prev,
    );
  };

  return (
    <div className="admin-panel-stack">
      {error ? <InlineAlert variant="error">{error}</InlineAlert> : null}

      <section className="card admin-card" aria-labelledby="booking-link-heading">
        <div className="cardhead">
          <div>
            <h2 id="booking-link-heading">{t('admin:onlineBooking.linkTitle')}</h2>
            <div className="sub">
              {t('admin:onlineBooking.linkSubtitle', { minutes: settings.leadMinutes })}
            </div>
          </div>
        </div>
        <div className="admin-card-body">
          <label className="toggle-row" htmlFor="online-booking-enabled">
            <input
              id="online-booking-enabled"
              type="checkbox"
              checked={settings.onlineBookingEnabled}
              disabled={busy}
              onChange={(e) =>
                void patchSettings(
                  { onlineBookingEnabled: e.target.checked },
                  e.target.checked
                    ? t('admin:onlineBooking.turnedOn')
                    : t('admin:onlineBooking.turnedOff'),
                )
              }
            />
            <span>{t('admin:onlineBooking.enableToggle')}</span>
          </label>

          {settings.onlineBookingEnabled && missing.length > 0 ? (
            <InlineAlert variant="warning">
              {t('admin:onlineBooking.notReady', { items: missing.join(', ') })}
            </InlineAlert>
          ) : null}

          <div className="booking-link-row">
            <QRCode value={bookingUrl || '-'} size={148} errorLevel="M" />
            <div className="booking-link-copy">
              <code className="booking-link-url">{bookingUrl}</code>
              <div className="booking-link-actions">
                <Button type="primary" className="touch-btn" onClick={() => void handleCopy()}>
                  {t('common:actions.copy')}
                </Button>
                <Button
                  className="touch-btn"
                  href={bookingUrl}
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  {t('admin:onlineBooking.openLink')}
                </Button>
                <Popconfirm
                  title={t('admin:onlineBooking.replaceConfirm')}
                  description={t('admin:onlineBooking.replaceDesc')}
                  okText={t('common:actions.confirm')}
                  cancelText={t('common:actions.cancel')}
                  onConfirm={() => void handleNewLink()}
                >
                  <Button className="touch-btn" disabled={busy}>
                    {t('admin:onlineBooking.replaceLink')}
                  </Button>
                </Popconfirm>
              </div>
            </div>
          </div>
        </div>
      </section>

      <section className="card admin-card" aria-labelledby="packages-heading">
        <div className="cardhead">
          <div>
            <h2 id="packages-heading">{t('admin:onlineBooking.packagesTitle')}</h2>
            <div className="sub">{t('admin:onlineBooking.packagesSubtitle')}</div>
          </div>
          <Button
            type="primary"
            className="compact-header-btn"
            onClick={() => {
              setDraftError(null);
              setDraft(EMPTY_PACKAGE);
            }}
          >
            + {t('admin:onlineBooking.addPackage')}
          </Button>
        </div>
        <div className="admin-card-body">
          {settings.packages.length === 0 ? (
            <p className="empty-inline-note">{t('admin:onlineBooking.noPackages')}</p>
          ) : (
            <ul className="flat-room-admin-list">
              {settings.packages.map((p) => (
                <li key={p.id} className={`flat-room-admin-item ${p.active ? '' : 'is-archived'}`}>
                  <div className="flat-room-admin-info">
                    <div className="flat-room-admin-title-row">
                      <strong>{p.name}</strong>
                      <span className="meta-pill">
                        {t('admin:onlineBooking.shoots', { count: p.shootCount })}
                      </span>
                      <span className="meta-pill">{formatVnd(p.priceVnd, language)}</span>
                      {!p.active ? (
                        <span className="status-pill status-pill--archived">
                          {t('admin:onlineBooking.packageHidden')}
                        </span>
                      ) : null}
                    </div>
                    {p.description ? (
                      <p className="flat-room-admin-desc">{p.description}</p>
                    ) : null}
                  </div>
                  <div className="flat-room-admin-actions">
                    <Button
                      className="touch-btn-sm"
                      disabled={busy}
                      onClick={() => {
                        setDraftError(null);
                        setDraft({
                          id: p.id,
                          name: p.name,
                          description: p.description,
                          shootCount: p.shootCount,
                          priceVnd: String(p.priceVnd),
                          active: p.active ?? true,
                        });
                      }}
                    >
                      {t('common:actions.edit')}
                    </Button>
                    <Popconfirm
                      title={t('admin:onlineBooking.deletePackageConfirm', { name: p.name })}
                      okText={t('common:actions.confirm')}
                      cancelText={t('common:actions.cancel')}
                      okButtonProps={{ danger: true }}
                      onConfirm={() => void handleDeletePackage(p)}
                    >
                      <Button danger className="touch-btn-sm" disabled={busy}>
                        {t('common:actions.delete')}
                      </Button>
                    </Popconfirm>
                  </div>
                </li>
              ))}
            </ul>
          )}
        </div>
      </section>

      <section className="card admin-card" aria-labelledby="payment-heading">
        <div className="cardhead">
          <div>
            <h2 id="payment-heading">{t('admin:onlineBooking.paymentTitle')}</h2>
            <div className="sub">{t('admin:onlineBooking.paymentSubtitle')}</div>
          </div>
        </div>
        <form className="admin-card-body auth-form" onSubmit={handleSavePayment} noValidate>
          <label className="toggle-row" htmlFor="payment-enabled">
            <input
              id="payment-enabled"
              type="checkbox"
              checked={paymentOn}
              onChange={(e) => setPaymentOn(e.target.checked)}
            />
            <span>{t('admin:onlineBooking.paymentToggle')}</span>
          </label>
          {paymentOn ? (
            <>
              <div className="hours-grid">
                <div className="auth-field">
                  <label htmlFor="bank-select" className="auth-label">
                    {t('admin:onlineBooking.bankLabel')}
                  </label>
                  <select
                    id="bank-select"
                    className="native-select"
                    value={bankChoice}
                    onChange={(e) => {
                      setBankChoice(e.target.value);
                      setBankBin(e.target.value === OTHER_BANK ? '' : e.target.value);
                    }}
                  >
                    <option value="">{t('admin:onlineBooking.bankPlaceholder')}</option>
                    {VIETQR_BANKS.map((b) => (
                      <option key={b.bin} value={b.bin}>
                        {b.name}
                      </option>
                    ))}
                    <option value={OTHER_BANK}>{t('admin:onlineBooking.bankOther')}</option>
                  </select>
                </div>
                {bankChoice === OTHER_BANK ? (
                  <div className="auth-field">
                    <label htmlFor="bank-bin" className="auth-label">
                      {t('admin:onlineBooking.bankBinLabel')}
                    </label>
                    <Input
                      id="bank-bin"
                      inputMode="numeric"
                      maxLength={6}
                      value={bankBin}
                      onChange={(e) => setBankBin(e.target.value)}
                    />
                  </div>
                ) : null}
                <div className="auth-field">
                  <label htmlFor="bank-number" className="auth-label">
                    {t('admin:onlineBooking.accountNumberLabel')}
                  </label>
                  <Input
                    id="bank-number"
                    value={accountNumber}
                    onChange={(e) => setAccountNumber(e.target.value)}
                  />
                </div>
                <div className="auth-field">
                  <label htmlFor="bank-name" className="auth-label">
                    {t('admin:onlineBooking.accountNameLabel')}
                  </label>
                  <Input
                    id="bank-name"
                    maxLength={120}
                    value={accountName}
                    onChange={(e) => setAccountName(e.target.value)}
                  />
                </div>
              </div>
              <InlineAlert variant="info">
                {t('admin:onlineBooking.paymentHow', { minutes: settings.holdMinutes })}
              </InlineAlert>
            </>
          ) : (
            <p className="field-hint">{t('admin:onlineBooking.paymentOffHint')}</p>
          )}
          <div>
            <Button type="primary" htmlType="submit" className="touch-btn" disabled={busy}>
              {t('admin:onlineBooking.savePayment')}
            </Button>
          </div>
        </form>
      </section>

      <Modal
        open={draft !== null}
        centered
        title={
          draft?.id ? t('admin:onlineBooking.editPackage') : t('admin:onlineBooking.addPackage')
        }
        okText={t('common:actions.save')}
        cancelText={t('common:actions.cancel')}
        confirmLoading={busy}
        onOk={() => void handleSavePackage()}
        onCancel={() => setDraft(null)}
      >
        {draft ? (
          <form
            className="auth-form"
            noValidate
            onSubmit={(e) => {
              e.preventDefault();
              void handleSavePackage();
            }}
          >
            {draftError ? <InlineAlert variant="error">{draftError}</InlineAlert> : null}
            <div className="auth-field">
              <label htmlFor="package-name" className="auth-label">
                {t('admin:onlineBooking.packageNameLabel')}
              </label>
              <Input
                id="package-name"
                maxLength={120}
                value={draft.name}
                onChange={(e) => setDraft({ ...draft, name: e.target.value })}
              />
            </div>
            <div className="auth-field">
              <label htmlFor="package-desc" className="auth-label">
                {t('admin:roomsHours.descriptionLabel')}
              </label>
              <Input
                id="package-desc"
                maxLength={500}
                value={draft.description}
                onChange={(e) => setDraft({ ...draft, description: e.target.value })}
              />
            </div>
            <div className="auth-field">
              <label htmlFor="package-shoots" className="auth-label">
                {t('admin:onlineBooking.packageShootsLabel')}
              </label>
              <select
                id="package-shoots"
                className="native-select"
                value={draft.shootCount}
                onChange={(e) => setDraft({ ...draft, shootCount: Number(e.target.value) })}
              >
                {Array.from({ length: MAX_SHOOTS }, (_, i) => i + 1).map((n) => (
                  <option key={n} value={n}>
                    {n}
                  </option>
                ))}
              </select>
            </div>
            <div className="auth-field">
              <label htmlFor="package-price" className="auth-label">
                {t('admin:onlineBooking.packagePriceLabel')}
              </label>
              <Input
                id="package-price"
                inputMode="numeric"
                value={draft.priceVnd}
                onChange={(e) =>
                  setDraft({ ...draft, priceVnd: e.target.value.replace(/\D/g, '').slice(0, 12) })
                }
              />
              {draft.priceVnd ? (
                <p className="field-hint">{formatVnd(Number(draft.priceVnd), language)}</p>
              ) : null}
            </div>
            <label className="toggle-row" htmlFor="package-active">
              <input
                id="package-active"
                type="checkbox"
                checked={draft.active}
                onChange={(e) => setDraft({ ...draft, active: e.target.checked })}
              />
              <span>{t('admin:onlineBooking.packageActiveToggle')}</span>
            </label>
          </form>
        ) : null}
      </Modal>
    </div>
  );
}
