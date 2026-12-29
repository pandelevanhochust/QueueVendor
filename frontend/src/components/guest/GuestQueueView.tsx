'use client';

import { Button } from 'antd';
import { useCallback, useEffect, useMemo, useRef, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { formatVnd } from '@/lib/money';
import { formatGmt7HHmm, sessionCountdown, waitCountdownToStart } from '@/lib/time';
import type { GuestQrSession, GuestQrViewData, Rating } from '@/lib/types';
import { useLanguage } from '../I18nProvider';
import { InlineAlert } from '../InlineAlert';
import { LanguageSwitcher } from '../LanguageSwitcher';
import { RollingCountdown } from '../RollingCountdown';

export interface GuestSurveyPayload {
  name: string;
  firstVisit: boolean | null;
  source: string;
  social: string;
}

export interface GuestQueueViewProps {
  data: GuestQrViewData;
  clockOffsetMs?: number;
  previewMode?: boolean;
  showLanguageSwitcher?: boolean;
  offline?: boolean;
  onRetry?: () => void;
  onSubmitSurvey?: (survey: GuestSurveyPayload) => Promise<{ ok: boolean; error?: string }>;
  onSubmitRating?: (rating: Rating) => Promise<{ ok: boolean; error?: string }>;
  onSubmitFeedback?: (feedback: string) => Promise<{ ok: boolean; error?: string }>;
}

const SOURCE_KEYS = ['social_media', 'friends', 'walk_in', 'other'] as const;
const SOCIAL_CHANNELS = ['Instagram', 'TikTok', 'Facebook', 'Threads'] as const;
const RATING_CHOICES: { value: Rating; emoji: string }[] = [
  { value: 'sad', emoji: '😞' },
  { value: 'neutral', emoji: '😐' },
  { value: 'happy', emoji: '😁' },
];

type StatusBadgeVisual = {
  icon: string;
  cls: string;
  labelKey: string;
};

function resolveBadge(
  status: GuestQrSession['status'],
  queuePosition: number,
): StatusBadgeVisual {
  if (status === 'WAITING') {
    if (queuePosition === 0) {
      return { icon: '★', cls: 'status-badge--available', labelKey: 'guest:statuses.upNext' };
    }
    return { icon: '◷', cls: 'status-badge--waiting', labelKey: 'guest:statuses.waiting' };
  }
  if (status === 'ON_AIR') {
    return { icon: '●', cls: 'status-badge--on-air', labelKey: 'guest:statuses.onAir' };
  }
  if (status === 'REMIND') {
    return { icon: '▲', cls: 'status-badge--remind', labelKey: 'guest:statuses.remind' };
  }
  if (status === 'DONE') {
    return { icon: '✓', cls: 'status-badge--done', labelKey: 'guest:statuses.done' };
  }
  if (status === 'NO_SHOW') {
    return { icon: '⊘', cls: 'status-badge--no-show', labelKey: 'guest:statuses.noShow' };
  }
  return { icon: '✕', cls: 'status-badge--canceled', labelKey: 'guest:statuses.canceled' };
}

function playGentleChime(ctxRef: React.MutableRefObject<AudioContext | null>) {
  try {
    const AudioCtx =
      typeof window !== 'undefined'
        ? window.AudioContext ||
          (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext
        : undefined;
    if (!AudioCtx) return;
    const ctx = ctxRef.current ?? new AudioCtx();
    ctxRef.current = ctx;
    if (ctx.state === 'suspended') {
      void ctx.resume();
    }
    const now = ctx.currentTime;
    const tones = [523.25, 659.25]; // C5 -> E5 calm studio chime
    tones.forEach((freq, idx) => {
      const osc = ctx.createOscillator();
      const gain = ctx.createGain();
      osc.type = 'sine';
      osc.frequency.setValueAtTime(freq, now + idx * 0.16);
      gain.gain.setValueAtTime(0.001, now + idx * 0.16);
      gain.gain.exponentialRampToValueAtTime(0.14, now + idx * 0.16 + 0.03);
      gain.gain.exponentialRampToValueAtTime(0.001, now + idx * 0.16 + 0.28);
      osc.connect(gain);
      gain.connect(ctx.destination);
      osc.start(now + idx * 0.16);
      osc.stop(now + idx * 0.16 + 0.3);
    });
  } catch {
    // Ignore audio errors on restricted devices
  }
}

function triggerHaptic() {
  try {
    if (typeof navigator !== 'undefined' && typeof navigator.vibrate === 'function') {
      navigator.vibrate([180, 80, 180]);
    }
  } catch {
    // Ignore vibration errors on unsupported devices
  }
}

/**
 * Reusable mobile-first, live-queue-first Guest view.
 * Used directly by /guest?token=... and reusable in Studio Admin -> Guest Screen Preview.
 */
export function GuestQueueView({
  data,
  clockOffsetMs = 0,
  previewMode = false,
  showLanguageSwitcher = true,
  offline = false,
  onRetry,
  onSubmitSurvey,
  onSubmitRating,
  onSubmitFeedback,
}: GuestQueueViewProps) {
  const { t } = useTranslation(['guest', 'common']);
  const { language } = useLanguage();
  const { booking } = data;

  const activeSession = useMemo<GuestQrSession | null>(() => {
    if (booking.sessions.length === 0) return null;
    if (booking.activeSessionId != null) {
      const match = booking.sessions.find((s) => s.id === booking.activeSessionId);
      if (match) return match;
    }
    return booking.sessions[0];
  }, [booking.sessions, booking.activeSessionId]);

  const activeStatus = activeSession?.status ?? booking.overallStatus;
  const activeQueuePosition = activeSession?.queuePosition ?? 0;
  const heroBadge = resolveBadge(activeStatus, activeQueuePosition);

  const isOnAir = activeStatus === 'ON_AIR';
  const isRemind = activeStatus === 'REMIND';
  const isWaiting = activeStatus === 'WAITING';
  const isCalled = Boolean(activeSession?.isCalled && isWaiting);
  const isLiveBooking = booking.type === 'LIVE';
  const hasActiveTurns = isWaiting || isOnAir || isRemind;

  // Live 1-second tick while WAITING or ON_AIR so ticket countdowns pop smoothly in real time
  const [tickNow, setTickNow] = useState<number>(() => Date.now());
  useEffect(() => {
    if (!isOnAir && !isWaiting) return;
    setTickNow(Date.now());
    const id = setInterval(() => setTickNow(Date.now()), 1000);
    return () => clearInterval(id);
  }, [isOnAir, isWaiting, activeSession?.id]);

  const shootCountdown = useMemo(
    () =>
      isOnAir && activeSession
        ? sessionCountdown(activeSession.startedAt, activeSession.durationMinutes, clockOffsetMs, tickNow)
        : null,
    [isOnAir, activeSession, clockOffsetMs, tickNow],
  );

  const waitCountdown = useMemo(
    () =>
      isWaiting && activeSession
        ? waitCountdownToStart(data.dayDate, activeSession.scheduledStart, clockOffsetMs, tickNow)
        : null,
    [isWaiting, activeSession, data.dayDate, clockOffsetMs, tickNow],
  );

  // Opt-in sound/vibration alert toggle + polite screen-reader turn announcements
  const [alertsEnabled, setAlertsEnabled] = useState(false);
  const [liveAnnouncement, setLiveAnnouncement] = useState('');
  const audioCtxRef = useRef<AudioContext | null>(null);
  const prevSignalRef = useRef<string | null>(null);

  const currentSignalKey = `${activeSession?.id ?? 'none'}:${activeStatus}:${isCalled ? 'called' : ''}:${activeStatus === 'WAITING' && activeQueuePosition === 0 ? 'next' : activeQueuePosition}`;

  useEffect(() => {
    const prev = prevSignalRef.current;
    prevSignalRef.current = currentSignalKey;
    if (prev === null || prev === currentSignalKey) return;

    const roomName = activeSession?.roomName ?? data.studioName;
    if (isCalled) {
      setLiveAnnouncement(t('guest:calledBannerDesc', { room: roomName }));
      if (alertsEnabled) {
        playGentleChime(audioCtxRef);
        triggerHaptic();
      }
    } else if (activeStatus === 'ON_AIR') {
      setLiveAnnouncement(t('guest:liveRegion.onAir', { room: roomName }));
      if (alertsEnabled) {
        playGentleChime(audioCtxRef);
        triggerHaptic();
      }
    } else if (activeStatus === 'WAITING' && activeQueuePosition === 0) {
      setLiveAnnouncement(t('guest:liveRegion.upNext', { room: roomName }));
      if (alertsEnabled) {
        playGentleChime(audioCtxRef);
        triggerHaptic();
      }
    } else if (activeStatus === 'REMIND') {
      setLiveAnnouncement(t('guest:liveRegion.remind', { room: roomName }));
    } else if (booking.allSessionsFinished) {
      setLiveAnnouncement(t('guest:liveRegion.done'));
    }
  }, [
    currentSignalKey,
    isCalled,
    activeSession?.roomName,
    activeStatus,
    activeQueuePosition,
    booking.allSessionsFinished,
    alertsEnabled,
    data.studioName,
    t,
  ]);

  const toggleAlerts = useCallback(() => {
    setAlertsEnabled((prev) => {
      const next = !prev;
      if (next) {
        playGentleChime(audioCtxRef);
        triggerHaptic();
      }
      return next;
    });
  }, []);

  // Optional non-blocking waiting survey state (smoothly animates out once saved)
  const [surveyName, setSurveyName] = useState<string>(data.survey.name ?? '');
  const [surveyFirstVisit, setSurveyFirstVisit] = useState<boolean | null>(data.survey.firstVisit);
  const [surveySource, setSurveySource] = useState<string>(data.survey.source ?? '');
  const [surveySocial, setSurveySocial] = useState<string>(data.survey.social ?? '');
  const [surveyDirty, setSurveyDirty] = useState(false);
  const [surveySaving, setSurveySaving] = useState(false);
  const [surveySaved, setSurveySaved] = useState(data.survey.submitted);
  const [surveyCardState, setSurveyCardState] = useState<'visible' | 'exiting' | 'hidden'>(
    data.survey.submitted ? 'hidden' : 'visible',
  );
  const [surveyError, setSurveyError] = useState<string | null>(null);
  const surveyExitTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const surveyDismissingRef = useRef(false);

  useEffect(() => {
    return () => {
      if (surveyExitTimerRef.current) clearTimeout(surveyExitTimerRef.current);
    };
  }, []);

  const dismissSurveyAnimated = useCallback(() => {
    surveyDismissingRef.current = true;
    const reduced =
      typeof window !== 'undefined' &&
      window.matchMedia?.('(prefers-reduced-motion: reduce)').matches;
    if (reduced) {
      setSurveyCardState('hidden');
      return;
    }
    setSurveyCardState('exiting');
    if (surveyExitTimerRef.current) clearTimeout(surveyExitTimerRef.current);
    surveyExitTimerRef.current = setTimeout(() => {
      setSurveyCardState('hidden');
    }, 450);
  }, []);

  useEffect(() => {
    if (surveyDirty || surveyDismissingRef.current) return;
    setSurveyName(data.survey.name ?? '');
    setSurveyFirstVisit(data.survey.firstVisit);
    setSurveySource(data.survey.source ?? '');
    setSurveySocial(data.survey.social ?? '');
    setSurveySaved(data.survey.submitted);
    if (data.survey.submitted && surveyCardState === 'visible') {
      setSurveyCardState('hidden');
    }
  }, [
    surveyDirty,
    surveyCardState,
    data.survey.name,
    data.survey.firstVisit,
    data.survey.source,
    data.survey.social,
    data.survey.submitted,
  ]);

  const handleSurveySubmit = async (e: FormEvent) => {
    e.preventDefault();
    if (surveySaving || surveyCardState !== 'visible') return;
    setSurveyError(null);
    if (previewMode || !onSubmitSurvey) {
      setSurveySaved(true);
      setSurveyDirty(false);
      dismissSurveyAnimated();
      return;
    }
    surveyDismissingRef.current = true;
    setSurveySaving(true);
    try {
      const res = await onSubmitSurvey({
        name: surveyName.trim(),
        firstVisit: surveyFirstVisit,
        source: surveySource,
        social: surveySource === 'social_media' ? surveySocial : '',
      });
      if (!res.ok) {
        surveyDismissingRef.current = false;
        setSurveyError(res.error ?? t('common:actions.retry'));
        return;
      }
      setSurveySaved(true);
      setSurveyDirty(false);
      dismissSurveyAnimated();
    } finally {
      setSurveySaving(false);
    }
  };

  // Post-final-session 3-emoji rating + properly clearable feedback state
  const [ratingBusy, setRatingBusy] = useState(false);
  const [ratingError, setRatingError] = useState<string | null>(null);
  const [localRating, setLocalRating] = useState<Rating | null>(data.rating);

  const [feedbackText, setFeedbackText] = useState<string>(data.feedback ?? '');
  const [feedbackDirty, setFeedbackDirty] = useState(false);
  const [feedbackBusy, setFeedbackBusy] = useState(false);
  const [feedbackError, setFeedbackError] = useState<string | null>(null);
  const [feedbackStatusMsg, setFeedbackStatusMsg] = useState<string | null>(null);

  useEffect(() => {
    setLocalRating(data.rating);
  }, [data.rating]);

  useEffect(() => {
    if (feedbackDirty) return;
    setFeedbackText(data.feedback ?? '');
  }, [data.feedback, feedbackDirty]);

  const handleSelectRating = async (value: Rating) => {
    if (ratingBusy) return;
    setRatingError(null);
    setLocalRating(value);
    if (previewMode || !onSubmitRating) return;
    setRatingBusy(true);
    try {
      const res = await onSubmitRating(value);
      if (!res.ok) {
        setLocalRating(data.rating);
        setRatingError(res.error ?? t('common:actions.retry'));
      }
    } finally {
      setRatingBusy(false);
    }
  };

  const handleSaveFeedback = async (e: FormEvent) => {
    e.preventDefault();
    if (feedbackBusy) return;
    setFeedbackError(null);
    setFeedbackStatusMsg(null);
    const cleaned = feedbackText.trim();
    if (previewMode || !onSubmitFeedback) {
      setFeedbackDirty(false);
      setFeedbackStatusMsg(cleaned ? t('guest:feedback.savedNote') : t('guest:feedback.clearedNote'));
      return;
    }
    setFeedbackBusy(true);
    try {
      const res = await onSubmitFeedback(cleaned);
      if (!res.ok) {
        setFeedbackError(res.error ?? t('common:actions.retry'));
        return;
      }
      setFeedbackText(cleaned);
      setFeedbackDirty(false);
      setFeedbackStatusMsg(cleaned ? t('guest:feedback.savedNote') : t('guest:feedback.clearedNote'));
    } finally {
      setFeedbackBusy(false);
    }
  };

  const handleClearFeedback = async () => {
    if (feedbackBusy) return;
    setFeedbackError(null);
    setFeedbackStatusMsg(null);
    setFeedbackText('');
    setFeedbackDirty(false);
    if (previewMode || !onSubmitFeedback) {
      setFeedbackStatusMsg(t('guest:feedback.clearedNote'));
      return;
    }
    setFeedbackBusy(true);
    try {
      const res = await onSubmitFeedback('');
      if (!res.ok) {
        setFeedbackError(res.error ?? t('common:actions.retry'));
        return;
      }
      setFeedbackStatusMsg(t('guest:feedback.clearedNote'));
    } finally {
      setFeedbackBusy(false);
    }
  };

  const displayName = (surveyName.trim() || booking.guestName || '').trim();
  const HeadingTag = previewMode ? 'h2' : 'h1';

  return (
    <div className="guest-view-root">
      {/* Header with Studio name and VI | EN language toggle */}
      <header className="guest-header">
        <div className="guest-header-brand">
          <div className="guest-brand-eyebrow">
            <span aria-hidden="true">❋</span> {t('common:brand.name')}
          </div>
          <HeadingTag className="guest-studio-name">{data.studioName}</HeadingTag>
          <p className="guest-studio-subtitle">
            {t('guest:studioSubtitle', { studio: data.studioName })}
          </p>
        </div>
        {showLanguageSwitcher ? (
          <div className="guest-header-lang">
            <LanguageSwitcher />
          </div>
        ) : null}
      </header>

      {previewMode ? (
        <InlineAlert variant="info">{t('guest:previewNotice')}</InlineAlert>
      ) : null}

      {offline ? (
        <div data-testid="guest-offline-banner">
          <InlineAlert
            variant="warning"
            action={
              onRetry ? (
                <Button className="touch-btn-sm" onClick={onRetry}>
                  {t('common:actions.retry')}
                </Button>
              ) : undefined
            }
          >
            {t('guest:connectionLost')}
          </InlineAlert>
        </div>
      ) : null}

      {/* Polite aria-live screen-reader announcer for turn transitions */}
      <div
        className="sr-only"
        role="status"
        aria-live="polite"
        aria-atomic="true"
        data-testid="guest-live-announcer"
      >
        {liveAnnouncement}
      </div>

      {/* Live Queue Status Hero Card */}
      <section
        className={`card guest-hero-card guest-hero-card--${activeStatus.toLowerCase().replace('_', '-')}`}
        aria-labelledby="guest-status-heading"
        data-testid="guest-hero-card"
      >
        <div className="guest-hero-top">
          <div className="guest-ticket-block">
            <span className="guest-ticket-label">{t('guest:ticketLabel')}</span>
            <strong className="guest-ticket-number" data-testid="guest-ticket-number">
              #{booking.ticketNumber}
            </strong>
            <span className="guest-greeting-line">
              {displayName
                ? t('guest:guestGreeting', { name: displayName })
                : t('guest:guestGreetingAnon')}
            </span>
          </div>
          <span
            className={`status-badge guest-hero-badge ${heroBadge.cls}`}
            data-testid="guest-status-badge"
          >
            <span aria-hidden="true">{heroBadge.icon}</span> {t(heroBadge.labelKey)}
          </span>
        </div>

        <div className="guest-hero-body">
          {isCalled && activeSession ? (
            <div className="guest-called-banner" role="alert" data-testid="guest-called-banner">
              <strong>{t('guest:calledBannerTitle')}</strong>
              <p>{t('guest:calledBannerDesc', { room: activeSession.roomName })}</p>
            </div>
          ) : null}

          {hasActiveTurns && booking.arrived !== undefined ? (
            <div className="guest-arrival-row">
              <span className="meta-pill">
                {isLiveBooking ? t('guest:liveQueueBadge') : t('guest:fixedTimeBadge')}
              </span>
              <span
                className={`status-badge ${booking.arrived ? 'status-badge--available' : 'status-badge--waiting'}`}
                data-testid="guest-arrival-pill"
              >
                {booking.arrived ? t('guest:arrivedPill') : t('guest:notArrivedPill')}
              </span>
            </div>
          ) : null}

          <h2 id="guest-status-heading" className="guest-hero-headline">
            {isOnAir && t('guest:yourTurn')}
            {isRemind && t('guest:wrappingUp')}
            {isWaiting &&
              (activeQueuePosition === 0
                ? t('guest:upNextLine')
                : t('guest:turnsAhead', { count: activeQueuePosition }))}
            {booking.allSessionsFinished &&
              t('guest:finished', { studio: data.studioName })}
            {!hasActiveTurns && !booking.allSessionsFinished && activeStatus === 'CANCELED' &&
              t('guest:statuses.canceled')}
            {!hasActiveTurns && !booking.allSessionsFinished && activeStatus === 'NO_SHOW' &&
              t('guest:statuses.noShow')}
          </h2>

          {isOnAir && shootCountdown ? (
            <div className="guest-live-timer" data-testid="guest-shoot-countdown">
              <span className="guest-live-timer-label">
                {t('guest:remainingShootTimeLabel')}
              </span>
              <span className="sr-only">
                {t('guest:remainingShootTime', { time: shootCountdown.formatted })}
              </span>
              <RollingCountdown value={shootCountdown.formatted} variant="on-air" />
            </div>
          ) : null}

          {isRemind ? (
            <p className="guest-hero-subcopy" data-testid="guest-remind-copy">
              {t('guest:wrappingUpHint')}
            </p>
          ) : null}

          {isWaiting && activeSession ? (
            <>
              {!isLiveBooking && waitCountdown && !waitCountdown.isDue ? (
                <div className="guest-wait-countdown" data-testid="guest-wait-countdown">
                  <span className="guest-wait-countdown-label">
                    {t('guest:countdownToTurn')}
                  </span>
                  <span className="sr-only">
                    {`${t('guest:countdownToTurn')} ${waitCountdown.formatted}`}
                  </span>
                  <RollingCountdown value={waitCountdown.formatted} variant="waiting" />
                </div>
              ) : null}
              <div className="guest-wait-metrics" data-testid="guest-wait-metrics">
                {isLiveBooking &&
                activeSession.waitRangeMin != null &&
                activeSession.waitRangeMax != null ? (
                  <div className="guest-wait-pill">
                    {t('guest:estimatedWaitRange', {
                      min: activeSession.waitRangeMin,
                      max: activeSession.waitRangeMax,
                    })}
                  </div>
                ) : (
                  <div className="guest-wait-pill">
                    {activeSession.estimatedWaitMinutes > 0
                      ? t('guest:estimatedWait', { minutes: activeSession.estimatedWaitMinutes })
                      : t('guest:estimatedWaitNow')}
                  </div>
                )}
                {!isLiveBooking ? (
                  <div className="guest-wait-pill">
                    {t('guest:scheduledAt', {
                      start: activeSession.scheduledStart,
                      end: activeSession.scheduledEnd,
                      minutes: activeSession.durationMinutes,
                    })}
                  </div>
                ) : null}
              </div>
              {!isLiveBooking && booking.arrivalWindowMinutes ? (
                <p className="guest-hero-subcopy">
                  {t('guest:arrivalWindowHint', { minutes: booking.arrivalWindowMinutes })}
                </p>
              ) : null}
            </>
          ) : null}

          {booking.allSessionsFinished ? (
            <p className="guest-hero-subcopy">{t('guest:finishedSubtitle')}</p>
          ) : null}

          {!hasActiveTurns && !booking.allSessionsFinished && activeStatus === 'CANCELED' ? (
            <p className="guest-hero-subcopy">{t('guest:canceledNotice')}</p>
          ) : null}

          {!hasActiveTurns && !booking.allSessionsFinished && activeStatus === 'NO_SHOW' ? (
            <p className="guest-hero-subcopy">{t('guest:noShowNotice')}</p>
          ) : null}

          {activeSession && (isWaiting || isOnAir || isRemind) ? (
            <div className="guest-active-room-box">
              <strong>{activeSession.roomName}</strong>
              {activeSession.themeName || activeSession.roomBackdropTheme ? (
                <span className="meta-pill">
                  {activeSession.themeName || activeSession.roomBackdropTheme}
                </span>
              ) : null}
              {booking.packageName ? <span className="meta-pill">{booking.packageName}</span> : null}
              {activeSession.themePreviewUrl ? (
                // eslint-disable-next-line @next/next/no-img-element -- the bucket host is only known at runtime
                <img
                  src={activeSession.themePreviewUrl}
                  alt={activeSession.themeName ?? ''}
                  className="guest-theme-preview"
                />
              ) : null}
              {activeSession.roomDescription ? (
                <p className="guest-room-desc">{activeSession.roomDescription}</p>
              ) : null}
            </div>
          ) : null}
        </div>

        {booking.paymentStatus === 'TO_VERIFY' || booking.paymentStatus === 'PAID' ? (
          <p className="guest-payment-line">
            {t(booking.paymentStatus === 'PAID' ? 'guest:payment.paid' : 'guest:payment.toVerify', {
              amount: formatVnd(booking.priceVnd ?? 0, language),
            })}
          </p>
        ) : null}

        {/* Opt-in Sound & Vibration Alert Toggle */}
        {hasActiveTurns ? (
          <div className="guest-alert-bar">
            <button
              type="button"
              className={`guest-alert-toggle ${alertsEnabled ? 'is-enabled' : ''}`}
              aria-pressed={alertsEnabled}
              onClick={toggleAlerts}
              data-testid="guest-alert-toggle"
            >
              <span className="guest-alert-icon" aria-hidden="true">
                {alertsEnabled ? '🔔' : '🔕'}
              </span>
              <span className="guest-alert-copy">
                <strong>{t('guest:alertToggle')}</strong>
                <small>
                  {alertsEnabled ? t('guest:alertEnabledHint') : t('guest:alertDisabledHint')}
                </small>
              </span>
            </button>
          </div>
        ) : null}
      </section>

      {/* Post-Final-Session Automatic 3-Emoji Rating & Clearable Feedback */}
      {booking.allSessionsFinished ? (
        <section
          className="card guest-section-card"
          aria-labelledby="guest-rating-heading"
          data-testid="guest-rating-card"
        >
          <div className="guest-section-body">
            <h2 id="guest-rating-heading" className="guest-section-title">
              {t('guest:rating.title')}
            </h2>
            <p className="guest-section-sub">{t('guest:rating.prompt')}</p>

            {ratingError ? <InlineAlert variant="error">{ratingError}</InlineAlert> : null}

            <div className="guest-rating-grid" role="group" aria-label={t('guest:rating.title')}>
              {RATING_CHOICES.map((choice) => {
                const selected = localRating === choice.value;
                return (
                  <button
                    key={choice.value}
                    type="button"
                    className={`guest-rating-btn ${selected ? 'is-selected' : ''}`}
                    aria-pressed={selected}
                    disabled={ratingBusy}
                    onClick={() => void handleSelectRating(choice.value)}
                    data-testid={`guest-rating-${choice.value}`}
                  >
                    <span className="guest-rating-emoji" aria-hidden="true">
                      {choice.emoji}
                    </span>
                    <span className="guest-rating-label">
                      {t(`guest:rating.${choice.value}`)}
                    </span>
                  </button>
                );
              })}
            </div>

            {localRating ? (
              <p className="guest-inline-saved" role="status" data-testid="guest-rating-saved">
                ✓ {t('guest:rating.savedNote')}
              </p>
            ) : null}

            <form
              className="guest-feedback-form"
              onSubmit={(e) => void handleSaveFeedback(e)}
              noValidate
            >
              <label htmlFor="guest-feedback-input" className="guest-field-label">
                {localRating === 'sad'
                  ? t('guest:feedback.promptSad')
                  : t('guest:feedback.label')}
              </label>
              <textarea
                id="guest-feedback-input"
                className="guest-textarea"
                rows={4}
                maxLength={1000}
                value={feedbackText}
                onChange={(e) => {
                  setFeedbackText(e.target.value);
                  setFeedbackDirty(true);
                  setFeedbackStatusMsg(null);
                }}
                placeholder={t('guest:feedback.placeholder')}
                disabled={feedbackBusy}
              />
              <div className="guest-feedback-meta">
                <span className="sub">
                  {t('guest:feedback.charCount', { count: feedbackText.length })}
                </span>
              </div>

              {feedbackError ? <InlineAlert variant="error">{feedbackError}</InlineAlert> : null}
              {feedbackStatusMsg ? (
                <p className="guest-inline-saved" role="status" data-testid="guest-feedback-status">
                  ✓ {feedbackStatusMsg}
                </p>
              ) : null}

              <div className="guest-form-actions">
                <Button
                  htmlType="button"
                  className="touch-btn"
                  disabled={feedbackBusy || (feedbackText === '' && !data.feedback)}
                  onClick={() => void handleClearFeedback()}
                  data-testid="guest-feedback-clear"
                >
                  {t('guest:feedback.clearBtn')}
                </Button>
                <Button
                  type="primary"
                  htmlType="submit"
                  className="touch-btn"
                  loading={feedbackBusy}
                  disabled={feedbackBusy}
                  data-testid="guest-feedback-submit"
                >
                  {t('guest:feedback.saveBtn')}
                </Button>
              </div>
            </form>
          </div>
        </section>
      ) : null}

      {/* Multi-Room Itinerary Card */}
      <section
        className="card guest-section-card"
        aria-labelledby="guest-itinerary-heading"
        data-testid="guest-itinerary-card"
      >
        <div className="guest-section-body">
          <h2 id="guest-itinerary-heading" className="guest-section-title">
            {booking.sessions.length > 1
              ? t('guest:itinerary.title', { count: booking.sessions.length })
              : t('guest:itinerary.singleTitle')}
          </h2>

          <ol className="guest-itinerary-list">
            {booking.sessions.map((item) => {
              const isCurrent = item.id === activeSession?.id;
              const badge = resolveBadge(item.status, item.queuePosition);
              return (
                <li
                  key={item.id}
                  className={`guest-itinerary-item ${isCurrent ? 'is-current' : ''}`}
                  aria-current={isCurrent ? 'step' : undefined}
                  data-testid={`guest-itinerary-session-${item.id}`}
                >
                  <div className="guest-itinerary-top">
                    <div className="guest-itinerary-title-group">
                      {booking.sessions.length > 1 ? (
                        <span className="guest-step-pill">
                          {t('guest:itinerary.stepLabel', {
                            seq: item.sequenceOrder,
                            total: booking.sessions.length,
                          })}
                        </span>
                      ) : null}
                      <strong>{item.roomName}</strong>
                      {isCurrent && hasActiveTurns ? (
                        <span className="guest-current-pill">{t('guest:itinerary.activeTag')}</span>
                      ) : null}
                    </div>
                    <span className={`status-badge ${badge.cls}`}>
                      <span aria-hidden="true">{badge.icon}</span> {t(badge.labelKey)}
                    </span>
                  </div>

                  <div className="guest-itinerary-meta">
                    {isLiveBooking && item.status === 'WAITING' ? (
                      <span>
                        {item.waitRangeMin != null && item.waitRangeMax != null
                          ? t('guest:estimatedWaitRange', {
                              min: item.waitRangeMin,
                              max: item.waitRangeMax,
                            })
                          : t('guest:itinerary.duration', { minutes: item.durationMinutes })}
                      </span>
                    ) : (
                      <span>
                        {item.scheduledStart}–{item.scheduledEnd} GMT+7 (
                        {t('guest:itinerary.duration', { minutes: item.durationMinutes })})
                      </span>
                    )}
                    {item.themeName || item.roomBackdropTheme ? (
                      <span>· {item.themeName || item.roomBackdropTheme}</span>
                    ) : null}
                    {(item.shootCount ?? 1) > 1 ? (
                      <span>· {t('guest:shoots', { count: item.shootCount })}</span>
                    ) : null}
                    {item.status === 'WAITING' ? (
                      <span>
                        ·{' '}
                        {item.queuePosition === 0
                          ? t('guest:itinerary.upNextShort')
                          : t('guest:itinerary.turnsAheadShort', { count: item.queuePosition })}
                      </span>
                    ) : null}
                  </div>

                  {item.roomDescription ? (
                    <p className="guest-itinerary-desc">{item.roomDescription}</p>
                  ) : null}
                </li>
              );
            })}
          </ol>
        </div>
      </section>

      {/* Waiting Survey Card (smoothly animates out once saved) */}
      {isWaiting && surveyCardState !== 'hidden' ? (
        <div
          className={`guest-survey-collapse ${surveyCardState === 'exiting' ? 'is-exiting' : ''}`}
        >
          <div className="guest-survey-collapse-inner">
            <section
              className={`card guest-section-card guest-survey-card ${
                surveyCardState === 'exiting' ? 'is-exiting' : ''
              }`}
              aria-labelledby="guest-survey-heading"
              data-testid="guest-survey-card"
            >
          <div className="guest-section-body">
            <h2 id="guest-survey-heading" className="guest-section-title">
              {t('guest:survey.title')}
            </h2>
            <p className="guest-section-sub">{t('guest:survey.subtitle')}</p>

            {surveyError ? <InlineAlert variant="error">{surveyError}</InlineAlert> : null}

            <form
              className="guest-survey-form"
              onSubmit={(e) => void handleSurveySubmit(e)}
              noValidate
            >
              <div className="field-group">
                <label htmlFor="guest-survey-name">{t('guest:survey.nameLabel')}</label>
                <input
                  id="guest-survey-name"
                  type="text"
                  className="native-input"
                  maxLength={120}
                  value={surveyName}
                  onChange={(e) => {
                    setSurveyName(e.target.value);
                    setSurveyDirty(true);
                    setSurveySaved(false);
                  }}
                  placeholder={t('guest:survey.namePlaceholder')}
                  disabled={surveySaving}
                />
              </div>

              <fieldset className="guest-fieldset">
                <legend className="guest-field-label">{t('guest:survey.firstVisitLabel')}</legend>
                <div className="guest-choice-row">
                  <button
                    type="button"
                    className={`guest-choice-btn ${surveyFirstVisit === true ? 'is-selected' : ''}`}
                    aria-pressed={surveyFirstVisit === true}
                    disabled={surveySaving}
                    onClick={() => {
                      setSurveyFirstVisit(true);
                      setSurveyDirty(true);
                      setSurveySaved(false);
                    }}
                  >
                    {t('guest:survey.firstVisitYes')}
                  </button>
                  <button
                    type="button"
                    className={`guest-choice-btn ${surveyFirstVisit === false ? 'is-selected' : ''}`}
                    aria-pressed={surveyFirstVisit === false}
                    disabled={surveySaving}
                    onClick={() => {
                      setSurveyFirstVisit(false);
                      setSurveyDirty(true);
                      setSurveySaved(false);
                    }}
                  >
                    {t('guest:survey.firstVisitNo')}
                  </button>
                </div>
              </fieldset>

              <div className="field-group">
                <label htmlFor="guest-survey-source">{t('guest:survey.sourceLabel')}</label>
                <select
                  id="guest-survey-source"
                  className="native-select"
                  value={surveySource}
                  onChange={(e) => {
                    const next = e.target.value;
                    setSurveySource(next);
                    if (next !== 'social_media') setSurveySocial('');
                    setSurveyDirty(true);
                    setSurveySaved(false);
                  }}
                  disabled={surveySaving}
                >
                  <option value="">{t('guest:survey.sourcePlaceholder')}</option>
                  {SOURCE_KEYS.map((key) => (
                    <option key={key} value={key}>
                      {t(`guest:survey.sources.${key}`)}
                    </option>
                  ))}
                </select>
              </div>

              {surveySource === 'social_media' ? (
                <div className="field-group">
                  <label htmlFor="guest-survey-social">{t('guest:survey.socialLabel')}</label>
                  <select
                    id="guest-survey-social"
                    className="native-select"
                    value={surveySocial}
                    onChange={(e) => {
                      setSurveySocial(e.target.value);
                      setSurveyDirty(true);
                      setSurveySaved(false);
                    }}
                    disabled={surveySaving}
                  >
                    <option value="">{t('guest:survey.socialPlaceholder')}</option>
                    {SOCIAL_CHANNELS.map((ch) => (
                      <option key={ch} value={ch}>
                        {ch}
                      </option>
                    ))}
                  </select>
                </div>
              ) : null}

              {surveySaved ? (
                <p className="guest-inline-saved" role="status" data-testid="guest-survey-saved">
                  ✓ {t('guest:survey.savedBadge')}
                </p>
              ) : null}

              <div className="guest-form-actions">
                <Button
                  type="primary"
                  htmlType="submit"
                  className="touch-btn"
                  loading={surveySaving}
                  disabled={surveySaving}
                  data-testid="guest-survey-submit"
                >
                  {surveySaved ? t('guest:survey.updateBtn') : t('guest:survey.saveBtn')}
                </Button>
              </div>
            </form>
          </div>
            </section>
          </div>
        </div>
      ) : null}

      {/* Subtle footer with GMT+7 expiry notice */}
      <footer className="guest-footer">
        <p>
          {t('guest:expiresAtNote', { time: formatGmt7HHmm(data.expiresAt) })}
        </p>
      </footer>
    </div>
  );
}
