'use client';

import { Button, QRCode } from 'antd';
import { useCallback, useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { api, translateApiError } from '@/lib/api';
import { bankName } from '@/lib/banks';
import { copyText } from '@/lib/clipboard';
import { formatVnd } from '@/lib/money';
import { mmss } from '@/lib/time';
import type { PublicBookingResult, PublicCheckout } from '@/lib/types';
import { useLanguage } from '../I18nProvider';
import { InlineAlert } from '../InlineAlert';

interface Props {
  token: string;
  onBooked: (guestToken: string) => void;
  /** Back to choosing a time, after the held slot was released. */
  onLeave: () => void;
}

/** Bank transfer for a held slot. The guest confirms the transfer; staff verify it on the Queue Board. */
export function CheckoutStep({ token, onBooked, onLeave }: Props) {
  const { t } = useTranslation(['booking', 'common']);
  const { language } = useLanguage();
  const base = `/api/public/checkouts/${encodeURIComponent(token)}`;

  const [checkout, setCheckout] = useState<PublicCheckout | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState<'confirm' | 'cancel' | null>(null);
  const [copied, setCopied] = useState<string | null>(null);
  const [clockOffset, setClockOffset] = useState(0);
  const [now, setNow] = useState(() => Date.now());
  const qrRef = useRef<HTMLDivElement>(null);

  const load = useCallback(async () => {
    setError(null);
    try {
      const r = await api<PublicCheckout>(base);
      if (!r.ok) {
        setError(translateApiError(r));
        return;
      }
      setClockOffset(Date.parse(r.data.serverNow) - Date.now());
      setCheckout(r.data);
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    }
  }, [base]);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    const id = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, []);

  const handleConfirm = async () => {
    setError(null);
    setBusy('confirm');
    try {
      const r = await api<PublicBookingResult>(`${base}/confirm`, { method: 'POST' });
      if (r.ok && r.data.guestToken) {
        onBooked(r.data.guestToken);
        return;
      }
      setError(translateApiError(r));
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    }
    setBusy(null);
  };

  const handleCancel = async () => {
    setBusy('cancel');
    try {
      await api(`${base}/cancel`, { method: 'POST' });
    } catch {
      /* the hold expires by itself */
    }
    onLeave();
  };

  const handleCopy = async (field: string, value: string) => {
    if (await copyText(value)) setCopied(field);
  };

  /** A guest cannot scan their own screen, but bank apps can read the code from a saved picture. */
  const handleSaveQr = () => {
    const canvas = qrRef.current?.querySelector('canvas');
    if (!canvas || !checkout) return;
    const link = document.createElement('a');
    link.download = `${checkout.paymentRef}.png`;
    link.href = canvas.toDataURL('image/png');
    link.click();
  };

  if (!checkout) {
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
      <div className="card guest-state-card" role="status">
        <p className="guest-loading-text">{t('common:status.loading')}</p>
      </div>
    );
  }

  const remainingMs = Date.parse(checkout.expiresAt) - (now + clockOffset);
  const expired = checkout.status !== 'OPEN' || remainingMs <= 0;
  const { transfer } = checkout;

  const rows: { key: string; label: string; value: string; copy?: string }[] = transfer
    ? [
        { key: 'bank', label: t('booking:pay.bank'), value: bankName(transfer.bankBin) },
        {
          key: 'number',
          label: t('booking:pay.accountNumber'),
          value: transfer.accountNumber,
          copy: transfer.accountNumber,
        },
        { key: 'name', label: t('booking:pay.accountName'), value: transfer.accountName },
        {
          key: 'amount',
          label: t('booking:pay.amount'),
          value: formatVnd(checkout.priceVnd, language),
          copy: String(checkout.priceVnd),
        },
        {
          key: 'ref',
          label: t('booking:pay.reference'),
          value: checkout.paymentRef,
          copy: checkout.paymentRef,
        },
      ]
    : [];

  return (
    <section className="card booking-card" aria-labelledby="checkout-heading">
      <h2 id="checkout-heading" className="booking-step-title">
        {t('booking:pay.title')}
      </h2>
      <p className="guest-section-sub">
        {checkout.roomName} · {checkout.packageName} · {checkout.scheduledStart}–
        {checkout.scheduledEnd}
      </p>

      {error ? <InlineAlert variant="error">{error}</InlineAlert> : null}

      {expired ? (
        <InlineAlert variant="warning" title={t('booking:pay.expiredTitle')}>
          {t('booking:pay.expired', { ref: checkout.paymentRef })}
        </InlineAlert>
      ) : (
        <>
          <p className="booking-hold-timer">
            {t('booking:pay.heldFor')} <strong>{mmss(remainingMs)}</strong>
          </p>
          {transfer ? (
            <>
              <div className="qrbox" ref={qrRef}>
                <QRCode value={transfer.qrPayload} size={232} errorLevel="M" bgColor="#ffffff" />
              </div>
              <Button className="touch-btn" onClick={handleSaveQr}>
                {t('booking:pay.saveQr')}
              </Button>
              <p className="field-hint">{t('booking:pay.howTo')}</p>
              <dl className="booking-summary">
                {rows.map((row) => (
                  <div key={row.key}>
                    <dt>{row.label}</dt>
                    <dd>
                      {row.value}
                      {row.copy ? (
                        <button
                          type="button"
                          className="booking-copy-btn"
                          aria-label={t('booking:pay.copyAria', { field: row.label })}
                          onClick={() => void handleCopy(row.key, row.copy ?? '')}
                        >
                          {copied === row.key ? t('common:actions.copied') : t('booking:pay.copy')}
                        </button>
                      ) : null}
                    </dd>
                  </div>
                ))}
              </dl>
            </>
          ) : null}
        </>
      )}

      <Button
        type={expired ? 'default' : 'primary'}
        className="touch-btn booking-main-btn"
        loading={busy === 'confirm'}
        disabled={busy !== null}
        onClick={() => void handleConfirm()}
      >
        {t('booking:pay.confirm')}
      </Button>
      <Button
        type={expired ? 'primary' : 'default'}
        className="touch-btn"
        loading={busy === 'cancel'}
        disabled={busy !== null}
        onClick={() => void handleCancel()}
      >
        {expired ? t('booking:pay.pickAgain') : t('booking:pay.cancel')}
      </Button>
    </section>
  );
}
