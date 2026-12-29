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

const VERIFY_POLL_MS = 3000;

interface Props {
  token: string;
  onBooked: (guestToken: string) => void;
  /** Back to choosing a time, after the held slot was released. */
  onLeave: () => void;
}

/**
 * Bank transfer for a held Checkout (ADR-0005):
 * - OPEN: 10-minute strict hold; tapping "I have sent the transfer" moves to AWAITING_VERIFICATION (30m hold).
 * - AWAITING_VERIFICATION: polls every 3s until Staff confirm payment, then auto-redirects to /guest?token=...
 */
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
    try {
      const r = await api<PublicCheckout>(base);
      if (!r.ok) {
        setError(translateApiError(r));
        return;
      }
      setError(null);
      setClockOffset(Date.parse(r.data.serverNow) - Date.now());
      setCheckout(r.data);
      if (r.data.status === 'COMPLETED' && r.data.guestToken) {
        onBooked(r.data.guestToken);
      }
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    }
  }, [base, onBooked]);

  useEffect(() => {
    void load();
  }, [load]);

  useEffect(() => {
    const id = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, []);

  // Poll every 3 seconds while Staff verify the transfer
  useEffect(() => {
    if (checkout?.status !== 'AWAITING_VERIFICATION') return;
    const id = setInterval(() => {
      if (!document.hidden) void load();
    }, VERIFY_POLL_MS);
    return () => clearInterval(id);
  }, [checkout?.status, load]);

  const handleConfirm = async () => {
    setError(null);
    setBusy('confirm');
    try {
      const r = await api<PublicBookingResult>(`${base}/confirm`, { method: 'POST' });
      if (r.ok) {
        if (r.data.status === 'BOOKED' && r.data.guestToken) {
          onBooked(r.data.guestToken);
          return;
        }
        await load();
        setBusy(null);
        return;
      }
      setError(translateApiError(r));
      await load();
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
  const isAwaiting = checkout.status === 'AWAITING_VERIFICATION' && remainingMs > 0;
  const isRejected = checkout.status === 'CANCELED';
  const isExpired =
    checkout.status === 'EXPIRED' ||
    ((checkout.status === 'OPEN' || checkout.status === 'AWAITING_VERIFICATION') && remainingMs <= 0);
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
        {isAwaiting ? t('booking:pay.verifyingTitle') : t('booking:pay.title')}
      </h2>
      <p className="guest-section-sub">
        {checkout.roomName} · {checkout.packageName}
        {checkout.bookingType === 'LIVE'
          ? ` · ${t('booking:time.liveMode')}`
          : ` · ${checkout.scheduledStart}–${checkout.scheduledEnd}`}
      </p>

      {error ? <InlineAlert variant="error">{error}</InlineAlert> : null}

      {isAwaiting ? (
        <div role="status" aria-live="polite" data-testid="checkout-awaiting-verification">
          <InlineAlert variant="info" title={t('booking:pay.verifyingTitle')}>
            {t('booking:pay.verifyingDesc', {
              ref: checkout.paymentRef,
              amount: formatVnd(checkout.priceVnd, language),
            })}
          </InlineAlert>
          <p className="booking-hold-timer" style={{ marginTop: 12 }}>
            {t('booking:pay.heldFor')} <strong>{mmss(remainingMs)}</strong>
          </p>
          <Button
            className="touch-btn"
            style={{ marginTop: 12 }}
            onClick={() => void load()}
          >
            {t('booking:pay.checkNow')}
          </Button>
        </div>
      ) : isRejected ? (
        <>
          <InlineAlert variant="error" title={t('booking:pay.rejectedTitle')}>
            {checkout.rejectedReason
              ? t('booking:pay.rejectedWithReason', {
                  ref: checkout.paymentRef,
                  reason: checkout.rejectedReason,
                })
              : t('booking:pay.rejectedDesc', { ref: checkout.paymentRef })}
          </InlineAlert>
          <Button
            type="primary"
            className="touch-btn booking-main-btn"
            style={{ marginTop: 12 }}
            onClick={onLeave}
          >
            {t('booking:pay.pickAgain')}
          </Button>
        </>
      ) : isExpired ? (
        <>
          <InlineAlert variant="warning" title={t('booking:pay.expiredTitle')}>
            {t('booking:pay.expiredStrict', { ref: checkout.paymentRef })}
          </InlineAlert>
          <Button
            type="primary"
            className="touch-btn booking-main-btn"
            style={{ marginTop: 12 }}
            onClick={onLeave}
          >
            {t('booking:pay.pickAgain')}
          </Button>
        </>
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

          <Button
            type="primary"
            className="touch-btn booking-main-btn"
            loading={busy === 'confirm'}
            disabled={busy !== null}
            onClick={() => void handleConfirm()}
          >
            {t('booking:pay.confirm')}
          </Button>
          <Button
            className="touch-btn"
            loading={busy === 'cancel'}
            disabled={busy !== null}
            onClick={() => void handleCancel()}
          >
            {t('booking:pay.cancel')}
          </Button>
        </>
      )}
    </section>
  );
}
