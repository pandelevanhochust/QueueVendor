'use client';

import { Button } from 'antd';
import { useMemo, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useBoard } from '@/context/BoardContext';
import { useNotify } from '@/lib/notify';
import { MAX_SHOOTS, minutesForShoots } from '@/lib/duration';
import { addMinutesHHmm, minutesToHHmm, timeMinutes } from '@/lib/time';
import type { BoardBooking, BookingType, StudioRoom } from '@/lib/types';
import { Frame } from '../Frame';
import { InlineAlert } from '../InlineAlert';

const MIN_DURATION = 5;
const MAX_DURATION = 480;

interface SegmentDraft {
  key: string;
  roomId: number;
  themeId: number | null;
  scheduledStart: string;
  shootCount: number;
  durationMinutes: number;
}

const draftFor = (key: string, room: StudioRoom, scheduledStart: string): SegmentDraft => ({
  key,
  roomId: room.id,
  themeId: room.themes?.length === 1 ? room.themes[0].id : null,
  scheduledStart,
  shootCount: 1,
  durationMinutes: minutesForShoots(room, 1),
});

interface CreateBookingModalProps {
  rooms: StudioRoom[];
  openTime: string;
  closeTime: string;
  nextTicketNumber: number;
  initialRoomId: number;
  initialStartTime: string;
  onCreatedAndOpenQr?: (booking: BoardBooking) => void;
  onClose: () => void;
}

export function CreateBookingModal({
  rooms,
  openTime,
  closeTime,
  nextTicketNumber,
  initialRoomId,
  initialStartTime,
  onCreatedAndOpenQr,
  onClose,
}: CreateBookingModalProps) {
  const { t } = useTranslation(['queue', 'common', 'errors']);
  const board = useBoard();
  const notify = useNotify();

  const findRoom = (id: number) => rooms.find((r) => r.id === id) ?? rooms[0];

  const [bookingType, setBookingType] = useState<BookingType>('FIXED_TIME');
  const [guestName, setGuestName] = useState('');
  const [staffNote, setStaffNote] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const [segments, setSegments] = useState<SegmentDraft[]>(() => {
    const startRoom = findRoom(initialRoomId);
    return startRoom ? [draftFor('seg-1', startRoom, initialStartTime || openTime)] : [];
  });

  const updateSegment = (index: number, patch: Partial<Omit<SegmentDraft, 'key'>>) => {
    setError(null);
    setSegments((prev) =>
      prev.map((seg, i) => {
        if (i !== index) return seg;
        const next = { ...seg, ...patch };
        const room = findRoom(next.roomId);
        if (next.roomId !== seg.roomId) {
          next.themeId = room?.themes?.length === 1 ? room.themes[0].id : null;
        }
        // Room and shoot count decide the length; a typed length stays until one of them changes.
        if (next.roomId !== seg.roomId || next.shootCount !== seg.shootCount) {
          next.durationMinutes = minutesForShoots(room, next.shootCount);
        }
        return next;
      }),
    );
  };

  const appendSegment = (room: StudioRoom) => {
    setError(null);
    setSegments((prev) => {
      const last = prev[prev.length - 1];
      const start = last.scheduledStart
        ? addMinutesHHmm(last.scheduledStart, last.durationMinutes)
        : '';
      return [...prev, draftFor(`seg-${Date.now()}-${prev.length + 1}`, room, start)];
    });
  };

  const addSameRoomSegment = () => {
    if (segments.length >= 12 || rooms.length === 0) return;
    appendSegment(findRoom(segments[segments.length - 1].roomId));
  };

  const chainAnotherRoomSegment = () => {
    if (segments.length >= 12 || rooms.length < 2) return;
    const last = segments[segments.length - 1];
    const currentIdx = rooms.findIndex((r) => r.id === last.roomId);
    appendSegment(rooms[(currentIdx + 1) % rooms.length]);
  };

  const removeSegment = (index: number) => {
    if (segments.length <= 1) return;
    setError(null);
    setSegments((prev) => prev.filter((_, i) => i !== index));
  };

  const itineraryRange = useMemo(() => {
    if (segments.length === 0) return '';
    let minStart = Infinity;
    let maxEnd = -Infinity;
    for (const seg of segments) {
      if (!seg.scheduledStart) continue;
      const s = timeMinutes(seg.scheduledStart);
      const e = s + seg.durationMinutes;
      if (s < minStart) minStart = s;
      if (e > maxEnd) maxEnd = e;
    }
    return Number.isFinite(minStart) ? `${minutesToHHmm(minStart)}–${minutesToHHmm(maxEnd)}` : '';
  }, [segments]);

  const submitBooking = async (openQrAfter: boolean) => {
    if (submitting) return;
    if (segments.length === 0) {
      setError(t('queue:bookingModal.noRoomsError'));
      return;
    }
    if (bookingType === 'FIXED_TIME' && segments.some((s) => !s.scheduledStart)) {
      setError(t('errors:INVALID_TIME_FORMAT'));
      return;
    }
    if (
      segments.some(
        (s) =>
          !Number.isInteger(s.durationMinutes) ||
          s.durationMinutes < MIN_DURATION ||
          s.durationMinutes > MAX_DURATION,
      )
    ) {
      setError(t('errors:INVALID_DURATION', { min: MIN_DURATION, max: MAX_DURATION }));
      return;
    }

    setError(null);
    setSubmitting(true);
    try {
      const res = await board.createBooking({
        guestName: guestName.trim(),
        staffNote: staffNote.trim(),
        type: bookingType,
        segments: segments.map((s) => ({
          roomId: s.roomId,
          scheduledStart: bookingType === 'LIVE' ? undefined : s.scheduledStart,
          durationMinutes: s.durationMinutes,
          shootCount: s.shootCount,
          themeId: s.themeId,
        })),
      });
      if (!res.ok) {
        setError(res.error || t('common:actions.retry'));
        return;
      }
      const createdTicket = res.booking?.ticketNumber ?? nextTicketNumber;
      const createdGuest = res.booking?.guestName || guestName.trim() || 'Khách';
      const count = res.sessions?.length ?? segments.length;
      notify.success(
        t('queue:bookingModal.createdToast', {
          ticket: createdTicket,
          guest: createdGuest,
          count,
        }),
      );
      if (openQrAfter && res.booking && onCreatedAndOpenQr) {
        onCreatedAndOpenQr(res.booking);
      } else {
        onClose();
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    await submitBooking(false);
  };

  return (
    <Frame
      title={t('queue:bookingModal.title')}
      subtitle={t('queue:bookingModal.subtitle', { ticket: nextTicketNumber })}
      onClose={onClose}
      width={620}
    >
      <form onSubmit={(e) => void handleSubmit(e)} noValidate className="booking-modal-form">
        {error ? <InlineAlert variant="error">{error}</InlineAlert> : null}

        <div className="field-group">
          <label>{t('queue:bookingModal.bookingTypeLabel')}</label>
          <div className="booking-type-toggle" role="group" aria-label={t('queue:bookingModal.bookingTypeLabel')}>
            <button
              type="button"
              className={`booking-type-btn ${bookingType === 'FIXED_TIME' ? 'is-active' : ''}`}
              aria-pressed={bookingType === 'FIXED_TIME'}
              onClick={() => {
                setError(null);
                setBookingType('FIXED_TIME');
              }}
            >
              {t('queue:bookingTypes.fixedTime')}
            </button>
            <button
              type="button"
              className={`booking-type-btn ${bookingType === 'LIVE' ? 'is-active' : ''}`}
              aria-pressed={bookingType === 'LIVE'}
              onClick={() => {
                setError(null);
                setBookingType('LIVE');
              }}
            >
              {t('queue:bookingTypes.live')}
            </button>
          </div>
          <p className="field-hint">
            {bookingType === 'LIVE'
              ? t('queue:bookingModal.liveTypeHint')
              : t('queue:bookingModal.fixedTypeHint')}
          </p>
        </div>

        <div className="booking-guest-grid">
          <div className="field-group">
            <label htmlFor="booking-guest-name">{t('queue:bookingModal.guestNameLabel')}</label>
            <input
              id="booking-guest-name"
              type="text"
              className="native-input"
              maxLength={120}
              value={guestName}
              onChange={(e) => setGuestName(e.target.value)}
              placeholder={t('queue:bookingModal.guestNamePlaceholder')}
              autoFocus
            />
          </div>

          <div className="field-group">
            <label htmlFor="booking-staff-note">{t('queue:bookingModal.staffNoteLabel')}</label>
            <input
              id="booking-staff-note"
              type="text"
              className="native-input"
              maxLength={500}
              value={staffNote}
              onChange={(e) => setStaffNote(e.target.value)}
              placeholder={t('queue:bookingModal.staffNotePlaceholder')}
            />
          </div>
        </div>

        <div className="booking-segments-header">
          <strong>{t('queue:bookingModal.segmentsHeading', { count: segments.length })}</strong>
          <span className="meta-pill">
            {t('queue:bookingModal.summary', {
              count: segments.length,
              range: itineraryRange,
              ticket: nextTicketNumber,
            })}
          </span>
        </div>

        <div className="booking-segments-list">
          {segments.map((seg, idx) => {
            const num = idx + 1;
            const endTime = seg.scheduledStart
              ? addMinutesHHmm(seg.scheduledStart, seg.durationMinutes)
              : '--:--';
            const room = findRoom(seg.roomId);
            const themes = room?.themes ?? [];

            return (
              <fieldset key={seg.key} className="booking-segment-card">
                <legend className="sr-only">{t('queue:bookingModal.segmentTitle', { index: num })}</legend>
                <div className="booking-segment-top">
                  <span className="booking-segment-title">
                    {t('queue:bookingModal.segmentTitle', { index: num })}
                  </span>
                  <div className="booking-segment-top-right">
                    <span className="meta-pill">
                      {seg.scheduledStart}–{endTime}
                    </span>
                    {segments.length > 1 ? (
                      <button
                        type="button"
                        className="segment-remove-btn"
                        aria-label={t('queue:bookingModal.removeSegment', { index: num })}
                        onClick={() => removeSegment(idx)}
                      >
                        ✕
                      </button>
                    ) : null}
                  </div>
                </div>

                <div className="booking-segment-fields">
                  <div className="field-group">
                    <label htmlFor={`booking-seg-room-${idx}`}>
                      {t('queue:bookingModal.roomLabel', { index: num })}
                    </label>
                    <select
                      id={`booking-seg-room-${idx}`}
                      className="native-select"
                      value={String(seg.roomId)}
                      onChange={(e) => updateSegment(idx, { roomId: Number(e.target.value) })}
                    >
                      {rooms.map((r) => (
                        <option key={r.id} value={String(r.id)}>
                          {r.name} ({r.defaultDurationMinutes}m)
                        </option>
                      ))}
                    </select>
                  </div>

                  {themes.length > 0 ? (
                    <div className="field-group">
                      <label htmlFor={`booking-seg-theme-${idx}`}>
                        {t('queue:bookingModal.themeLabel', { index: num })}
                      </label>
                      <select
                        id={`booking-seg-theme-${idx}`}
                        className="native-select"
                        value={seg.themeId ?? ''}
                        onChange={(e) =>
                          updateSegment(idx, {
                            themeId: e.target.value ? Number(e.target.value) : null,
                          })
                        }
                      >
                        <option value="">{t('queue:bookingModal.themeUndecided')}</option>
                        {themes.map((theme) => (
                          <option key={theme.id} value={theme.id}>
                            {theme.name}
                          </option>
                        ))}
                      </select>
                    </div>
                  ) : null}

                  <div className="field-group">
                    <label htmlFor={`booking-seg-shoots-${idx}`}>
                      {t('queue:bookingModal.shootsLabel', { index: num })}
                    </label>
                    <select
                      id={`booking-seg-shoots-${idx}`}
                      className="native-select"
                      value={seg.shootCount}
                      onChange={(e) => updateSegment(idx, { shootCount: Number(e.target.value) })}
                    >
                      {Array.from({ length: MAX_SHOOTS }, (_, i) => i + 1).map((n) => (
                        <option key={n} value={n}>
                          {t('queue:bookingModal.shootsOption', {
                            shoots: n,
                            minutes: room ? minutesForShoots(room, n) : '',
                          })}
                        </option>
                      ))}
                    </select>
                  </div>

                  {bookingType === 'FIXED_TIME' ? (
                    <div className="field-group">
                      <label htmlFor={`booking-seg-start-${idx}`}>
                        {t('queue:bookingModal.startTimeLabel', { index: num })}
                      </label>
                      <input
                        id={`booking-seg-start-${idx}`}
                        type="time"
                        className="native-select"
                        min={openTime}
                        max={closeTime}
                        value={seg.scheduledStart}
                        onChange={(e) => updateSegment(idx, { scheduledStart: e.target.value })}
                      />
                    </div>
                  ) : null}

                  <div className="field-group">
                    <label htmlFor={`booking-seg-duration-${idx}`}>
                      {t('queue:bookingModal.durationLabel', { index: num })}
                    </label>
                    <input
                      id={`booking-seg-duration-${idx}`}
                      type="number"
                      inputMode="numeric"
                      className="native-select"
                      min={MIN_DURATION}
                      max={MAX_DURATION}
                      value={seg.durationMinutes || ''}
                      onChange={(e) =>
                        updateSegment(idx, { durationMinutes: Number(e.target.value) })
                      }
                    />
                  </div>
                </div>
              </fieldset>
            );
          })}
        </div>

        <div className="booking-segment-add-bar">
          <Button
            htmlType="button"
            className="touch-btn"
            disabled={segments.length >= 12 || rooms.length === 0}
            onClick={addSameRoomSegment}
          >
            + {t('queue:bookingModal.addSameRoom')}
          </Button>
          {rooms.length >= 2 ? (
            <Button
              htmlType="button"
              className="touch-btn"
              disabled={segments.length >= 12}
              onClick={chainAnotherRoomSegment}
            >
              + {t('queue:bookingModal.chainAnotherRoom')}
            </Button>
          ) : null}
        </div>

        <div className="booking-modal-footer">
          <Button htmlType="button" className="touch-btn" onClick={onClose}>
            {t('common:actions.cancel')}
          </Button>
          {onCreatedAndOpenQr ? (
            <Button
              htmlType="button"
              className="touch-btn"
              disabled={submitting || segments.length === 0}
              onClick={() => void submitBooking(true)}
              data-testid="create-and-open-qr-btn"
            >
              {t('queue:bookingModal.submitAndOpenQr')}
            </Button>
          ) : null}
          <Button
            type="primary"
            htmlType="submit"
            className="touch-btn"
            aria-busy={submitting}
            disabled={submitting || segments.length === 0}
          >
            {t('queue:bookingModal.submit')}
          </Button>
        </div>
      </form>
    </Frame>
  );
}
