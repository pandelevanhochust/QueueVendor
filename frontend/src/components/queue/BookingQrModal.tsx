'use client';

import { Button, QRCode } from 'antd';
import { useCallback, useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { api, translateApiError } from '@/lib/api';
import { useNotify } from '@/lib/notify';
import { formatGmt7HHmm } from '@/lib/time';
import type { BookingQrLink } from '@/lib/types';
import { Frame } from '../Frame';
import { InlineAlert } from '../InlineAlert';

export interface BookingQrModalProps {
  bookingId: number;
  ticketNumber: number;
  guestName: string;
  onClose: () => void;
}

export function BookingQrModal({
  bookingId,
  ticketNumber,
  guestName,
  onClose,
}: BookingQrModalProps) {
  const { t } = useTranslation(['queue', 'common']);
  const auth = useAuth();
  const notify = useNotify();

  const [qrLink, setQrLink] = useState<BookingQrLink | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);

  const fetchedBookingIdRef = useRef<number | null>(null);
  const copyTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const loadQr = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const r = await api<BookingQrLink>(`/api/board/bookings/${bookingId}/qr`, {
        method: 'POST',
      });
      if (r.status === 401) {
        auth.markExpired();
        onClose();
        return;
      }
      if (!r.ok || !r.data) {
        setError(translateApiError(r));
        return;
      }
      setQrLink(r.data);
    } catch {
      setError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setLoading(false);
    }
  }, [auth, bookingId, onClose]);

  useEffect(() => {
    if (fetchedBookingIdRef.current === bookingId) return;
    fetchedBookingIdRef.current = bookingId;
    void loadQr();
  }, [bookingId, loadQr]);

  useEffect(() => {
    return () => {
      if (copyTimerRef.current) clearTimeout(copyTimerRef.current);
    };
  }, []);

  // Build frontend-origin guest URL so scanning/previewing always opens the Next.js /guest route
  const guestUrl =
    qrLink && typeof window !== 'undefined'
      ? `${window.location.origin}/guest?token=${encodeURIComponent(qrLink.token)}`
      : qrLink?.url ?? '';

  const handleCopyLink = async () => {
    if (!guestUrl) return;
    let ok = false;
    if (navigator.clipboard && typeof navigator.clipboard.writeText === 'function') {
      try {
        await navigator.clipboard.writeText(guestUrl);
        ok = true;
      } catch {
        // Fall through to execCommand('copy') fallback for non-HTTPS LAN / restricted permissions
      }
    }
    if (!ok) {
      try {
        const input = document.createElement('textarea');
        input.value = guestUrl;
        input.setAttribute('readonly', '');
        input.style.position = 'fixed';
        input.style.opacity = '0';
        document.body.appendChild(input);
        input.focus();
        input.select();
        ok = document.execCommand('copy');
        document.body.removeChild(input);
      } catch {
        ok = false;
      }
    }
    if (ok) {
      setCopied(true);
      notify.success(t('queue:qrModal.copiedToast', { ticket: ticketNumber }));
      if (copyTimerRef.current) clearTimeout(copyTimerRef.current);
      copyTimerRef.current = setTimeout(() => setCopied(false), 2500);
    } else {
      notify.warning(t('queue:qrModal.copyFailedToast'));
    }
  };

  return (
    <Frame
      title={t('queue:qrModal.title', { ticket: ticketNumber })}
      subtitle={t('queue:qrModal.subtitle', { guest: guestName || 'Khách' })}
      onClose={onClose}
      width={460}
    >
      <div className="booking-qr-stack" data-testid="booking-qr-modal">
        {error ? (
          <InlineAlert
            variant="error"
            action={
              <Button
                className="touch-btn-sm"
                onClick={() => {
                  fetchedBookingIdRef.current = null;
                  void loadQr();
                }}
              >
                {t('common:actions.retry')}
              </Button>
            }
          >
            {error}
          </InlineAlert>
        ) : (
          <>
            <div className="qrbox" data-testid="booking-qr-code">
              <QRCode
                value={guestUrl || '-'}
                size={220}
                status={loading ? 'loading' : 'active'}
                errorLevel="M"
                aria-label={t('queue:qrModal.title', { ticket: ticketNumber })}
              />
            </div>

            {qrLink && !qrLink.created ? (
              <div className="booking-qr-reused-pill" data-testid="booking-qr-reused">
                ✓ {t('queue:qrModal.reusedBadge')}
              </div>
            ) : null}

            <p className="qrnote">{t('queue:qrModal.scanHint')}</p>

            {qrLink ? (
              <>
                <div className="booking-qr-link-box">
                  <span className="booking-qr-link-label">{t('queue:qrModal.linkLabel')}</span>
                  <code className="booking-qr-link-url" data-testid="booking-qr-url">
                    {guestUrl}
                  </code>
                </div>

                <p className="booking-qr-expiry" data-testid="booking-qr-expiry">
                  {t('queue:qrModal.expiresAt', { time: formatGmt7HHmm(qrLink.expiresAt) })}
                </p>

                <div className="booking-qr-actions">
                  <Button
                    className="touch-btn"
                    onClick={() => void handleCopyLink()}
                    data-testid="booking-qr-copy-btn"
                  >
                    {copied ? t('queue:qrModal.copied') : t('queue:qrModal.copyLink')}
                  </Button>
                  <a
                    href={guestUrl}
                    target="_blank"
                    rel="noopener noreferrer"
                    className="booking-qr-preview-link"
                    data-testid="booking-qr-preview-link"
                  >
                    {t('queue:qrModal.previewGuest')}
                  </a>
                </div>
              </>
            ) : (
              <p className="qrnote" role="status">
                {t('queue:qrModal.loading')}
              </p>
            )}
          </>
        )}

        <div className="booking-modal-footer">
          <Button className="touch-btn" onClick={onClose}>
            {t('common:actions.close')}
          </Button>
        </div>
      </div>
    </Frame>
  );
}
