'use client';

import { Button } from 'antd';
import { useMemo, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useBoard } from '@/context/BoardContext';
import { useNotify } from '@/lib/notify';
import { addMinutesHHmm, buildFiveMinSlots, timeMinutes } from '@/lib/time';
import type { BoardBooking, BookingSegmentInput, StudioRoom } from '@/lib/types';
import { Frame } from '../Frame';
import { InlineAlert } from '../InlineAlert';

const DURATION_OPTIONS = [5, 10, 15, 20, 25, 30, 40, 45, 60, 90, 120];

interface SegmentDraft extends BookingSegmentInput {
  key: string;
}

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
  const { t } = useTranslation(['queue', 'common']);
  const board = useBoard();
  const notify = useNotify();

  const timeSlots = useMemo(() => buildFiveMinSlots(openTime, closeTime), [openTime, closeTime]);
  const fallbackStart = timeSlots[0] ?? openTime;

  const findRoom = (id: number) => rooms.find((r) => r.id === id) ?? rooms[0];

  const [guestName, setGuestName] = useState('');
  const [staffNote, setStaffNote] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);

  const [segments, setSegments] = useState<SegmentDraft[]>(() => {
    const startRoom = findRoom(initialRoomId);
    const validStart = timeSlots.includes(initialStartTime) ? initialStartTime : fallbackStart;
    return startRoom
      ? [
          {
            key: 'seg-1',
            roomId: startRoom.id,
            scheduledStart: validStart,
            durationMinutes: startRoom.defaultDurationMinutes,
          },
        ]
      : [];
  });

  const clampStartToSlots = (candidate: string): string => {
    if (timeSlots.includes(candidate)) return candidate;
    return timeSlots[timeSlots.length - 1] ?? fallbackStart;
  };

  const updateSegment = (index: number, patch: Partial<BookingSegmentInput>) => {
    setError(null);
    setSegments((prev) =>
      prev.map((seg, i) => {
        if (i !== index) return seg;
        if (patch.roomId !== undefined && patch.roomId !== seg.roomId) {
          const nextRoom = findRoom(patch.roomId);
          return {
            ...seg,
            ...patch,
            durationMinutes: patch.durationMinutes ?? nextRoom?.defaultDurationMinutes ?? seg.durationMinutes,
          };
        }
        return { ...seg, ...patch };
      }),
    );
  };

  const addSameRoomSegment = () => {
    if (segments.length >= 12 || rooms.length === 0) return;
    setError(null);
    const last = segments[segments.length - 1];
    const room = findRoom(last.roomId);
    const nextStart = clampStartToSlots(addMinutesHHmm(last.scheduledStart, last.durationMinutes));
    setSegments((prev) => [
      ...prev,
      {
        key: `seg-${Date.now()}-${prev.length + 1}`,
        roomId: room.id,
        scheduledStart: nextStart,
        durationMinutes: room.defaultDurationMinutes,
      },
    ]);
  };

  const chainAnotherRoomSegment = () => {
    if (segments.length >= 12 || rooms.length < 2) return;
    setError(null);
    const last = segments[segments.length - 1];
    const currentIdx = rooms.findIndex((r) => r.id === last.roomId);
    const nextRoom = rooms[(currentIdx + 1) % rooms.length];
    const nextStart = clampStartToSlots(addMinutesHHmm(last.scheduledStart, last.durationMinutes));
    setSegments((prev) => [
      ...prev,
      {
        key: `seg-${Date.now()}-${prev.length + 1}`,
        roomId: nextRoom.id,
        scheduledStart: nextStart,
        durationMinutes: nextRoom.defaultDurationMinutes,
      },
    ]);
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
      const s = timeMinutes(seg.scheduledStart);
      const e = s + seg.durationMinutes;
      if (s < minStart) minStart = s;
      if (e > maxEnd) maxEnd = e;
    }
    const startStr = `${String(Math.floor(minStart / 60)).padStart(2, '0')}:${String(minStart % 60).padStart(2, '0')}`;
    const endStr = `${String(Math.floor(maxEnd / 60)).padStart(2, '0')}:${String(maxEnd % 60).padStart(2, '0')}`;
    return `${startStr}–${endStr}`;
  }, [segments]);

  const submitBooking = async (openQrAfter: boolean) => {
    if (submitting) return;
    if (segments.length === 0) {
      setError(t('queue:bookingModal.noRoomsError'));
      return;
    }

    setError(null);
    setSubmitting(true);
    try {
      const res = await board.createBooking({
        guestName: guestName.trim(),
        staffNote: staffNote.trim(),
        segments: segments.map((s) => ({
          roomId: s.roomId,
          scheduledStart: s.scheduledStart,
          durationMinutes: s.durationMinutes,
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
            const endTime = addMinutesHHmm(seg.scheduledStart, seg.durationMinutes);
            const durationChoices = DURATION_OPTIONS.includes(seg.durationMinutes)
              ? DURATION_OPTIONS
              : [...DURATION_OPTIONS, seg.durationMinutes].sort((a, b) => a - b);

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

                  <div className="field-group">
                    <label htmlFor={`booking-seg-start-${idx}`}>
                      {t('queue:bookingModal.startTimeLabel', { index: num })}
                    </label>
                    <select
                      id={`booking-seg-start-${idx}`}
                      className="native-select"
                      value={seg.scheduledStart}
                      onChange={(e) => updateSegment(idx, { scheduledStart: e.target.value })}
                    >
                      {timeSlots.map((slot) => (
                        <option key={slot} value={slot}>
                          {slot}
                        </option>
                      ))}
                    </select>
                  </div>

                  <div className="field-group">
                    <label htmlFor={`booking-seg-duration-${idx}`}>
                      {t('queue:bookingModal.durationLabel', { index: num })}
                    </label>
                    <select
                      id={`booking-seg-duration-${idx}`}
                      className="native-select"
                      value={String(seg.durationMinutes)}
                      onChange={(e) => updateSegment(idx, { durationMinutes: Number(e.target.value) })}
                    >
                      {durationChoices.map((mins) => (
                        <option key={mins} value={String(mins)}>
                          {t('queue:bookingModal.durationOption', { minutes: mins })}
                        </option>
                      ))}
                    </select>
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
