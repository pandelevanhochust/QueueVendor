'use client';

import { Button, Input } from 'antd';
import { useEffect, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import { api, translateApiError } from '@/lib/api';
import { useNotify } from '@/lib/notify';
import type { AccountRole } from '@/lib/types';
import { InlineAlert } from '../InlineAlert';

const DURATION_OPTIONS = [5, 10, 15, 20, 25, 30, 45, 60, 90, 120];

interface Props {
  onComplete: () => void;
  onSkip: () => void;
}

/**
 * Skippable 3-step Studio Quick Setup for newly signed-up Studios with 0 Rooms:
 * Step 1: Operating Hours -> Step 2: First Room(s) -> Step 3: Optional Team member.
 */
export function StudioQuickSetup({ onComplete, onSkip }: Props) {
  const { t } = useTranslation(['admin', 'common', 'errors']);
  const auth = useAuth();
  const studio = useStudio();
  const notify = useNotify();

  const [step, setStep] = useState<1 | 2 | 3>(1);

  // Step 1: Operating Hours
  const [openTime, setOpenTime] = useState(
    studio.settings?.defaultOpenTime ?? auth.studio?.defaultOpenTime ?? '09:00',
  );
  const [closeTime, setCloseTime] = useState(
    studio.settings?.defaultCloseTime ?? auth.studio?.defaultCloseTime ?? '21:00',
  );
  const [savingHours, setSavingHours] = useState(false);
  const [hoursError, setHoursError] = useState<string | null>(null);

  useEffect(() => {
    if (studio.settings) {
      setOpenTime(studio.settings.defaultOpenTime);
      setCloseTime(studio.settings.defaultCloseTime);
    }
  }, [studio.settings]);

  // Step 2: First Room(s)
  const [roomName, setRoomName] = useState('');
  const [roomDesc, setRoomDesc] = useState('');
  const [roomBackdrop, setRoomBackdrop] = useState('');
  const [roomDuration, setRoomDuration] = useState(10);
  const [addingRoom, setAddingRoom] = useState(false);
  const [roomError, setRoomError] = useState<string | null>(null);

  // Step 3: Optional Team member
  const [memberName, setMemberName] = useState('');
  const [memberLoginId, setMemberLoginId] = useState('');
  const [memberRole, setMemberRole] = useState<'STAFF' | 'CO_ADMIN'>('STAFF');
  const [memberPassword, setMemberPassword] = useState('');
  const [creatingMember, setCreatingMember] = useState(false);
  const [memberError, setMemberError] = useState<string | null>(null);
  const [addedMembers, setAddedMembers] = useState<string[]>([]);

  const handleStep1Submit = async (e: FormEvent) => {
    e.preventDefault();
    if (!openTime || !closeTime || openTime >= closeTime) {
      setHoursError(t('errors:INVALID_OPERATING_HOURS'));
      return;
    }
    setHoursError(null);
    setSavingHours(true);
    try {
      const res = await studio.updateStudioSettings({
        defaultOpenTime: openTime,
        defaultCloseTime: closeTime,
      });
      if (!res.ok) {
        setHoursError(res.error || t('errors:INVALID_OPERATING_HOURS'));
        return;
      }
      notify.success(t('admin:roomsHours.hoursSaved', { open: openTime, close: closeTime }));
      setStep(2);
    } finally {
      setSavingHours(false);
    }
  };

  const handleAddRoom = async (e: FormEvent) => {
    e.preventDefault();
    const trimmed = roomName.trim();
    if (!trimmed) {
      setRoomError(t('errors:ROOM_NAME_REQUIRED'));
      return;
    }
    setRoomError(null);
    setAddingRoom(true);
    try {
      const res = await studio.createRoom({
        name: trimmed,
        description: roomDesc.trim(),
        backdropTheme: roomBackdrop.trim(),
        defaultDurationMinutes: roomDuration,
      });
      if (!res.ok) {
        setRoomError(res.error || t('errors:BAD_REQUEST'));
        return;
      }
      notify.success(t('admin:roomsHours.created', { name: trimmed }));
      setRoomName('');
      setRoomDesc('');
      setRoomBackdrop('');
      setRoomDuration(10);
    } finally {
      setAddingRoom(false);
    }
  };

  const handleAddMember = async (e: FormEvent) => {
    e.preventDefault();
    const dName = memberName.trim();
    const lId = memberLoginId.trim();
    const targetRole: AccountRole = auth.isOwnerAdmin ? memberRole : 'STAFF';
    const minLen = targetRole === 'CO_ADMIN' ? 8 : 6;

    if (!dName || !lId || !memberPassword) {
      setMemberError(t('admin:team.missingFields'));
      return;
    }
    if (memberPassword.length < minLen) {
      setMemberError(t('errors:PASSWORD_TOO_SHORT', { min: minLen }));
      return;
    }

    setMemberError(null);
    setCreatingMember(true);
    try {
      const r = await api('/api/team/accounts', {
        body: { displayName: dName, loginId: lId, role: targetRole, password: memberPassword },
      });
      if (r.status === 401) {
        auth.markExpired();
        return;
      }
      if (!r.ok) {
        setMemberError(translateApiError(r));
        return;
      }
      setAddedMembers((prev) => [...prev, dName]);
      notify.success(
        t('admin:team.created', {
          role: t(`admin:roles.${targetRole}`),
          name: dName,
        }),
      );
      setMemberName('');
      setMemberLoginId('');
      setMemberPassword('');
      setMemberRole('STAFF');
    } catch {
      setMemberError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setCreatingMember(false);
    }
  };

  const steps = [
    { num: 1 as const, label: t('admin:quickSetup.step1Title') },
    { num: 2 as const, label: t('admin:quickSetup.step2Title') },
    { num: 3 as const, label: t('admin:quickSetup.step3Title') },
  ];

  const passwordHint =
    auth.isOwnerAdmin && memberRole === 'CO_ADMIN'
      ? t('admin:team.passwordHintAdmin')
      : t('admin:team.passwordHintStaff');

  return (
    <section className="card quick-setup-card" aria-labelledby="quick-setup-heading">
      <div className="quick-setup-header">
        <div>
          <span className="quick-setup-eyebrow">
            {t('admin:quickSetup.stepOf', { current: step, total: 3 })}
          </span>
          <h2 id="quick-setup-heading" className="quick-setup-title">
            {t('admin:quickSetup.title')}
          </h2>
          <p className="quick-setup-subtitle">{t('admin:quickSetup.subtitle')}</p>
        </div>
        <Button className="touch-btn" onClick={onSkip}>
          {t('admin:quickSetup.skip')}
        </Button>
      </div>

      <ol className="quick-setup-steps" aria-label={t('admin:quickSetup.title')}>
        {steps.map((s) => (
          <li
            key={s.num}
            className={`quick-setup-step ${
              step === s.num ? 'is-current' : step > s.num ? 'is-done' : ''
            }`}
          >
            <span className="quick-setup-step-num" aria-hidden="true">
              {step > s.num ? '✓' : s.num}
            </span>
            <span>{s.label}</span>
          </li>
        ))}
      </ol>

      {step === 1 && (
        <form onSubmit={(e) => void handleStep1Submit(e)} noValidate className="auth-form">
          {hoursError ? <InlineAlert variant="error">{hoursError}</InlineAlert> : null}
          <div className="formrow">
            <div className="auth-field">
              <label htmlFor="qs-open-time" className="auth-label">
                {t('admin:roomsHours.openTimeLabel')}
              </label>
              <input
                id="qs-open-time"
                type="time"
                step={300}
                className="native-select"
                value={openTime}
                onChange={(e) => setOpenTime(e.target.value)}
              />
            </div>

            <div className="auth-field">
              <label htmlFor="qs-close-time" className="auth-label">
                {t('admin:roomsHours.closeTimeLabel')}
              </label>
              <input
                id="qs-close-time"
                type="time"
                step={300}
                className="native-select"
                value={closeTime}
                onChange={(e) => setCloseTime(e.target.value)}
              />
            </div>
          </div>

          <div className="quick-setup-actions">
            <Button
              type="primary"
              htmlType="submit"
              className="touch-btn"
              disabled={savingHours}
              aria-busy={savingHours}
              loading={savingHours ? { delay: 150 } : false}
            >
              {t('admin:quickSetup.saveAndContinue')}
            </Button>
          </div>
        </form>
      )}

      {step === 2 && (
        <div className="quick-setup-step-body">
          {roomError ? <InlineAlert variant="error">{roomError}</InlineAlert> : null}
          <form onSubmit={(e) => void handleAddRoom(e)} noValidate className="auth-form">
            <div className="formrow">
              <div className="auth-field">
                <label htmlFor="qs-room-name" className="auth-label">
                  {t('admin:roomsHours.nameLabel')}
                </label>
                <Input
                  id="qs-room-name"
                  value={roomName}
                  placeholder={t('admin:roomsHours.namePlaceholder')}
                  onChange={(e) => setRoomName(e.target.value)}
                />
              </div>

              <div className="auth-field">
                <label htmlFor="qs-room-backdrop" className="auth-label">
                  {t('admin:roomsHours.backdropLabel')}
                </label>
                <Input
                  id="qs-room-backdrop"
                  value={roomBackdrop}
                  placeholder={t('admin:roomsHours.backdropPlaceholder')}
                  onChange={(e) => setRoomBackdrop(e.target.value)}
                />
              </div>
            </div>

            <div className="formrow">
              <div className="auth-field">
                <label htmlFor="qs-room-desc" className="auth-label">
                  {t('admin:roomsHours.descriptionLabel')}
                </label>
                <Input
                  id="qs-room-desc"
                  value={roomDesc}
                  placeholder={t('admin:roomsHours.descriptionPlaceholder')}
                  onChange={(e) => setRoomDesc(e.target.value)}
                />
              </div>

              <div className="auth-field">
                <label htmlFor="qs-room-duration" className="auth-label">
                  {t('admin:roomsHours.durationLabel')}
                </label>
                <select
                  id="qs-room-duration"
                  className="native-select"
                  value={roomDuration}
                  onChange={(e) => setRoomDuration(Number(e.target.value))}
                >
                  {DURATION_OPTIONS.map((m) => (
                    <option key={m} value={m}>
                      {t('admin:roomsHours.durationValue', { minutes: m })}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div className="quick-setup-actions">
              <Button
                type="primary"
                htmlType="submit"
                className="touch-btn"
                disabled={addingRoom}
                aria-busy={addingRoom}
                loading={addingRoom ? { delay: 150 } : false}
              >
                {t('admin:actions.addRoom')}
              </Button>
            </div>
          </form>

          {studio.rooms.length > 0 ? (
            <div className="quick-setup-added">
              <strong>
                {t('admin:quickSetup.addedRoomsCount', { count: studio.rooms.length })}
              </strong>
              <ul className="quick-setup-room-chips">
                {studio.rooms.map((r) => (
                  <li key={r.id} className="quick-setup-room-chip">
                    <span>{r.name}</span>
                    <small>
                      {t('admin:roomsHours.durationValue', { minutes: r.defaultDurationMinutes })}
                    </small>
                  </li>
                ))}
              </ul>
            </div>
          ) : null}

          <div className="quick-setup-footer">
            <Button className="touch-btn" onClick={() => setStep(1)}>
              {t('common:actions.back')}
            </Button>
            <div className="quick-setup-footer-right">
              {studio.rooms.length > 0 ? (
                <Button type="primary" className="touch-btn" onClick={() => setStep(3)}>
                  {t('admin:quickSetup.continueToTeam')}
                </Button>
              ) : (
                <Button className="touch-btn" onClick={onSkip}>
                  {t('admin:quickSetup.skipToBoard')}
                </Button>
              )}
            </div>
          </div>
        </div>
      )}

      {step === 3 && (
        <div className="quick-setup-step-body">
          <p className="quick-setup-intro">{t('admin:quickSetup.teamIntro')}</p>
          {memberError ? <InlineAlert variant="error">{memberError}</InlineAlert> : null}
          {addedMembers.length > 0 ? (
            <InlineAlert variant="success">
              {t('admin:quickSetup.teamAdded', { name: addedMembers[addedMembers.length - 1] })}
            </InlineAlert>
          ) : null}

          <form onSubmit={(e) => void handleAddMember(e)} noValidate className="auth-form">
            <div className="formrow">
              <div className="auth-field">
                <label htmlFor="qs-member-name" className="auth-label">
                  {t('admin:team.displayNameLabel')}
                </label>
                <Input
                  id="qs-member-name"
                  value={memberName}
                  placeholder={t('admin:team.displayNamePlaceholder')}
                  onChange={(e) => setMemberName(e.target.value)}
                />
              </div>

              <div className="auth-field">
                <label htmlFor="qs-member-login" className="auth-label">
                  {t('admin:team.loginIdLabel')}
                </label>
                <Input
                  id="qs-member-login"
                  value={memberLoginId}
                  placeholder={t('admin:team.loginIdPlaceholder')}
                  onChange={(e) => setMemberLoginId(e.target.value)}
                  autoComplete="off"
                />
              </div>
            </div>

            <div className="formrow">
              {auth.isOwnerAdmin ? (
                <div className="auth-field">
                  <label htmlFor="qs-member-role" className="auth-label">
                    {t('admin:team.roleLabel')}
                  </label>
                  <select
                    id="qs-member-role"
                    className="native-select"
                    value={memberRole}
                    onChange={(e) => setMemberRole(e.target.value as 'STAFF' | 'CO_ADMIN')}
                  >
                    <option value="STAFF">{t('admin:roles.STAFF')}</option>
                    <option value="CO_ADMIN">{t('admin:roles.CO_ADMIN')}</option>
                  </select>
                </div>
              ) : null}

              <div className="auth-field">
                <label htmlFor="qs-member-password" className="auth-label">
                  {t('admin:team.passwordLabel')} ({passwordHint})
                </label>
                <Input.Password
                  id="qs-member-password"
                  value={memberPassword}
                  onChange={(e) => setMemberPassword(e.target.value)}
                  autoComplete="new-password"
                />
              </div>
            </div>

            <div className="quick-setup-actions">
              <Button
                htmlType="submit"
                className="touch-btn"
                disabled={creatingMember}
                aria-busy={creatingMember}
                loading={creatingMember ? { delay: 150 } : false}
              >
                {t('admin:team.createSubmit')}
              </Button>
            </div>
          </form>

          <div className="quick-setup-footer">
            <Button className="touch-btn" onClick={() => setStep(2)}>
              {t('common:actions.back')}
            </Button>
            <Button type="primary" className="touch-btn" onClick={onComplete}>
              {t('admin:quickSetup.finish')}
            </Button>
          </div>
        </div>
      )}
    </section>
  );
}
