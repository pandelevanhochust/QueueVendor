'use client';

import { Button, Input, Spin, Switch } from 'antd';
import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import { api, translateApiError } from '@/lib/api';
import { useNotify } from '@/lib/notify';
import type { ShiftAction, TodayShifts } from '@/lib/types';
import { InlineAlert } from '../InlineAlert';

function initialsOf(name: string): string {
  return (name || 'FF')
    .split(/\s+/)
    .filter(Boolean)
    .map((part) => part[0])
    .join('')
    .slice(0, 2)
    .toUpperCase();
}

export function ShiftsCleaningSection() {
  const { t } = useTranslation(['shifts', 'admin', 'common', 'errors']);
  const auth = useAuth();
  const studio = useStudio();
  const notify = useNotify();

  // ---- Shifts state ---------------------------------------------------------------------------------
  const [shifts, setShifts] = useState<TodayShifts | null>(null);
  const [shiftsLoading, setShiftsLoading] = useState(true);
  const [shiftsError, setShiftsError] = useState<string | null>(null);
  const [shiftBusy, setShiftBusy] = useState(false);
  const [assistAccountId, setAssistAccountId] = useState<string>('');

  // ---- Cleaning checklist & Admin config state ------------------------------------------------------
  const [checkedItems, setCheckedItems] = useState<string[]>([]);
  const [intervalMinutes, setIntervalMinutes] = useState<number>(
    studio.cleaningStatus?.intervalMinutes ?? studio.settings?.cleaningIntervalMinutes ?? 120,
  );
  const [draftChecklist, setDraftChecklist] = useState<string[]>(
    studio.cleaningStatus?.checklist ?? studio.settings?.cleaningChecklist ?? [],
  );
  const [newItemText, setNewItemText] = useState('');
  const [configError, setConfigError] = useState<string | null>(null);
  const [savingConfig, setSavingConfig] = useState(false);
  const [togglingEnabled, setTogglingEnabled] = useState(false);
  const [cleaningActionError, setCleaningActionError] = useState<string | null>(null);

  const loadShifts = useCallback(async () => {
    try {
      const r = await api('/api/shifts/today');
      if (r.status === 401) {
        auth.markExpired();
        return;
      }
      if (!r.ok) {
        setShiftsError(translateApiError(r));
        return;
      }
      setShiftsError(null);
      setShifts(r.data as TodayShifts);
    } catch {
      setShiftsError(translateApiError({ data: { code: 'NETWORK_ERROR' } }));
    } finally {
      setShiftsLoading(false);
    }
  }, [auth]);

  useEffect(() => {
    void loadShifts();
    void studio.refreshCleaning();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // Sync interval & checklist drafts independently so saving one never clobbers edits to the other
  const serverInterval =
    studio.cleaningStatus?.intervalMinutes ?? studio.settings?.cleaningIntervalMinutes;
  const serverChecklist = studio.cleaningStatus?.checklist ?? studio.settings?.cleaningChecklist;

  useEffect(() => {
    if (typeof serverInterval === 'number') {
      setIntervalMinutes(serverInterval);
    }
  }, [serverInterval]);

  useEffect(() => {
    if (Array.isArray(serverChecklist) && serverChecklist.length > 0) {
      setDraftChecklist(serverChecklist);
    }
  }, [serverChecklist]);

  // Active Studio members sorted with STAFF first for Admin-assisted clock-in/out
  const activeMembers = useMemo(() => {
    const list = (shifts?.members ?? []).filter((m) => m.active);
    return [...list].sort((a, b) => {
      if (a.role === 'STAFF' && b.role !== 'STAFF') return -1;
      if (a.role !== 'STAFF' && b.role === 'STAFF') return 1;
      return a.displayName.localeCompare(b.displayName);
    });
  }, [shifts?.members]);

  useEffect(() => {
    if (!auth.isAdmin || activeMembers.length === 0) return;
    if (!assistAccountId || !activeMembers.some((m) => String(m.accountId) === assistAccountId)) {
      const preferred =
        activeMembers.find((m) => m.role === 'STAFF') ?? activeMembers[0];
      setAssistAccountId(String(preferred.accountId));
    }
  }, [auth.isAdmin, activeMembers, assistAccountId]);

  const selectedAssistMember = useMemo(
    () => activeMembers.find((m) => String(m.accountId) === assistAccountId) ?? null,
    [activeMembers, assistAccountId],
  );

  const recordShift = async (action: ShiftAction, accountId?: number) => {
    setShiftBusy(true);
    setShiftsError(null);
    try {
      const payload: { action: ShiftAction; accountId?: number } = { action };
      if (accountId !== undefined) payload.accountId = accountId;
      const r = await api('/api/shifts', { method: 'POST', body: payload });
      if (r.status === 401) {
        auth.markExpired();
        return;
      }
      if (!r.ok) {
        const msg = translateApiError(r);
        setShiftsError(msg);
        notify.error(msg);
        return;
      }
      const next = r.data as TodayShifts;
      setShifts(next);

      if (next.changed === false) {
        notify.info(
          action === 'IN'
            ? t('shifts:attendance.alreadyClockedIn')
            : t('shifts:attendance.alreadyClockedOut'),
        );
        return;
      }

      const latestEvent = next.events?.[0];
      const timeText = latestEvent?.recordedTime || '';
      const isSelf = !accountId || accountId === auth.account?.id;
      if (isSelf) {
        notify.success(
          action === 'IN'
            ? t('shifts:attendance.clockInSuccess', { time: timeText })
            : t('shifts:attendance.clockOutSuccess', { time: timeText }),
        );
      } else {
        const targetName = latestEvent?.accountName || selectedAssistMember?.displayName || '';
        notify.success(
          action === 'IN'
            ? t('shifts:attendance.assistClockInSuccess', { name: targetName, time: timeText })
            : t('shifts:attendance.assistClockOutSuccess', { name: targetName, time: timeText }),
        );
      }
    } catch {
      const msg = translateApiError({ data: { code: 'NETWORK_ERROR' } });
      setShiftsError(msg);
      notify.error(msg);
    } finally {
      setShiftBusy(false);
    }
  };

  // ---- Cleaning handlers ----------------------------------------------------------------------------
  const toggleChecklistItem = (item: string) => {
    setCheckedItems((prev) =>
      prev.includes(item) ? prev.filter((x) => x !== item) : [...prev, item],
    );
  };

  const handleCompleteCleaning = async () => {
    setCleaningActionError(null);
    const activeChecklist = studio.cleaningStatus?.checklist ?? [];
    const itemsToSubmit = checkedItems.length > 0 ? checkedItems : activeChecklist;
    const res = await studio.completeCleaning({
      taskId: studio.cleaningStatus?.activeTask?.id,
      completedItems: itemsToSubmit,
    });
    if (!res.ok) {
      const msg = res.error || t('errors:UNKNOWN_ERROR');
      setCleaningActionError(msg);
      notify.error(msg);
      return;
    }
    setCheckedItems([]);
    const latest = res.data?.history?.[0];
    notify.success(
      t('shifts:cleaning.doneSuccess', {
        name: latest?.completedByName || auth.account?.displayName || '',
        time: latest?.completedTime || '',
      }),
    );
  };

  const handleSnoozeCleaning = async () => {
    setCleaningActionError(null);
    const res = await studio.snoozeCleaning();
    if (!res.ok) {
      const msg = res.error || t('errors:CLEANING_NOT_DUE');
      setCleaningActionError(msg);
      notify.error(msg);
      return;
    }
    notify.info(
      t('shifts:cleaning.snoozeSuccess', {
        time: res.data?.snoozedUntilTime || '',
      }),
    );
  };

  const handleAddChecklistItem = async () => {
    const trimmed = newItemText.trim();
    if (!trimmed || savingConfig) return;
    if (draftChecklist.length >= 20) return;
    const nextList = [...draftChecklist, trimmed];
    setConfigError(null);
    setSavingConfig(true);
    try {
      const res = await studio.updateStudioSettings({ cleaningChecklist: nextList });
      if (!res.ok) {
        const msg = res.error || t('errors:BAD_REQUEST');
        setConfigError(msg);
        notify.error(msg);
        return;
      }
      setDraftChecklist(nextList);
      setNewItemText('');
      notify.success(t('shifts:cleaning.itemAdded'));
    } finally {
      setSavingConfig(false);
    }
  };

  const handleRemoveChecklistItem = async (index: number) => {
    if (savingConfig) return;
    const removed = draftChecklist[index];
    const nextList = draftChecklist.filter((_, idx) => idx !== index);
    if (nextList.length === 0) {
      const msg = t('errors:CLEANING_CHECKLIST_REQUIRED');
      setConfigError(msg);
      notify.warning(msg);
      return;
    }
    setConfigError(null);
    setSavingConfig(true);
    try {
      const res = await studio.updateStudioSettings({ cleaningChecklist: nextList });
      if (!res.ok) {
        const msg = res.error || t('errors:BAD_REQUEST');
        setConfigError(msg);
        notify.error(msg);
        return;
      }
      setDraftChecklist(nextList);
      if (removed) {
        setCheckedItems((prev) => prev.filter((item) => item !== removed));
      }
      notify.success(t('shifts:cleaning.itemRemoved'));
    } finally {
      setSavingConfig(false);
    }
  };

  const handleToggleCleaningEnabled = async (nextEnabled: boolean) => {
    setConfigError(null);
    setTogglingEnabled(true);
    try {
      const res = await studio.updateStudioSettings({ cleaningEnabled: nextEnabled });
      if (!res.ok) {
        const msg = res.error || t('errors:BAD_REQUEST');
        setConfigError(msg);
        notify.error(msg);
        return;
      }
      notify.success(
        nextEnabled ? t('shifts:cleaning.enabledToast') : t('shifts:cleaning.disabledToast'),
      );
    } finally {
      setTogglingEnabled(false);
    }
  };

  const handleSaveCleaningConfig = async (e: FormEvent) => {
    e.preventDefault();
    if (!Number.isFinite(intervalMinutes) || intervalMinutes < 15 || intervalMinutes > 720) {
      setConfigError(t('errors:INVALID_CLEANING_INTERVAL', { min: 15, max: 720 }));
      return;
    }
    const cleaned = draftChecklist.map((s) => s.trim()).filter(Boolean);
    if (cleaned.length === 0) {
      setConfigError(t('errors:CLEANING_CHECKLIST_REQUIRED'));
      return;
    }
    setConfigError(null);
    setSavingConfig(true);
    try {
      const res = await studio.updateStudioSettings({
        cleaningIntervalMinutes: Math.round(intervalMinutes),
        cleaningChecklist: cleaned,
      });
      if (!res.ok) {
        const msg = res.error || t('errors:BAD_REQUEST');
        setConfigError(msg);
        notify.error(msg);
        return;
      }
      notify.success(t('shifts:cleaning.configSaved'));
    } finally {
      setSavingConfig(false);
    }
  };

  const onDutyCount = shifts?.onDutyCount ?? 0;
  const myStatus = shifts?.myStatus;
  const cleaning = studio.cleaningStatus;
  const cleaningEnabled =
    cleaning?.enabled ??
    (cleaning ? cleaning.status !== 'DISABLED' : (studio.settings?.cleaningEnabled ?? false));

  const cleaningStatusMeta = useMemo(() => {
    if (!cleaning) {
      return { pillClass: 'status-pill--archived', icon: '◌', label: '' };
    }
    if (!cleaningEnabled || cleaning.status === 'DISABLED') {
      return {
        pillClass: 'status-pill--archived',
        icon: '◌',
        label: t('shifts:cleaning.statusDisabled'),
      };
    }
    switch (cleaning.status) {
      case 'DUE':
        return {
          pillClass: 'status-pill--warning',
          icon: '✦',
          label: cleaning.activeTask?.dueTime
            ? `${t('shifts:cleaning.statusDue')} · ${t('shifts:cleaning.dueSince', {
                time: cleaning.activeTask.dueTime,
              })}`
            : t('shifts:cleaning.statusDue'),
        };
      case 'SNOOZED':
        return {
          pillClass: 'status-pill--info',
          icon: '◷',
          label: t('shifts:cleaning.statusSnoozed', {
            time: cleaning.snoozedUntilTime || '',
          }),
        };
      case 'UPCOMING':
        return {
          pillClass: 'status-pill--active',
          icon: '●',
          label: cleaning.nextDueTime
            ? t('shifts:cleaning.statusUpcoming', { time: cleaning.nextDueTime })
            : t('shifts:cleaning.statusUpcomingNone'),
        };
      default:
        return {
          pillClass: 'status-pill--archived',
          icon: '◌',
          label: t('shifts:cleaning.statusOutsideHours', {
            open: cleaning.openTime,
            close: cleaning.closeTime,
          }),
        };
    }
  }, [cleaning, t]);

  return (
    <div className="section-stack">
      <div className="heading">
        <div>
          <h1>{t('shifts:title')}</h1>
          <p>{t('shifts:subtitle')}</p>
        </div>
        <div className="day-summary-pills">
          <span
            className={`status-pill ${
              onDutyCount > 0 ? 'status-pill--active' : 'status-pill--archived'
            }`}
            data-testid="on-duty-count-pill"
          >
            <span aria-hidden="true">{onDutyCount > 0 ? '●' : '◌'}</span>
            {onDutyCount === 0
              ? t('shifts:noStaffOnDuty')
              : t('shifts:activeStaffCount', { count: onDutyCount })}
          </span>
          {cleaning && cleaningEnabled ? (
            <span className="meta-pill">
              {t('shifts:cleaning.everyMinutes', { minutes: cleaning.intervalMinutes })}
            </span>
          ) : null}
        </div>
      </div>

      <div className="shifts-grid">
        {/* ---- Column 1: Shifts & Attendance (GMT+7) ---- */}
        <section className="card admin-card" aria-labelledby="shifts-attendance-heading">
          <div className="cardhead">
            <div>
              <h2 id="shifts-attendance-heading">{t('shifts:attendance.title')}</h2>
              <div className="sub">{t('shifts:attendance.subtitle')}</div>
            </div>
          </div>

          <div className="admin-card-body shifts-card-stack">
            {shiftsError ? <InlineAlert variant="error">{shiftsError}</InlineAlert> : null}

            {shiftsLoading && !shifts ? (
              <div className="shifts-loading">
                <Spin />
              </div>
            ) : (
              <>
                {/* Self-service clock in / out */}
                <div className="shift-my-card" data-testid="my-shift-card">
                  <div>
                    <h3 className="shift-subhead">{t('shifts:attendance.myShiftTitle')}</h3>
                    <p className="shift-status-line">
                      {myStatus?.onDuty
                        ? t('shifts:attendance.onDutySince', {
                            time: myStatus.checkedInTime || '',
                          })
                        : t('shifts:attendance.offDuty')}
                    </p>
                    {myStatus && myStatus.workedMinutesToday > 0 ? (
                      <p className="shift-worked-meta">
                        {t('shifts:attendance.workedToday', {
                          minutes: myStatus.workedMinutesToday,
                        })}
                      </p>
                    ) : null}
                  </div>
                  <div>
                    {myStatus?.onDuty ? (
                      <Button
                        danger
                        className="touch-btn"
                        disabled={shiftBusy}
                        aria-busy={shiftBusy}
                        onClick={() => void recordShift('OUT')}
                      >
                        {t('shifts:clockOut')}
                      </Button>
                    ) : (
                      <Button
                        type="primary"
                        className="touch-btn"
                        disabled={shiftBusy}
                        aria-busy={shiftBusy}
                        onClick={() => void recordShift('IN')}
                      >
                        {t('shifts:clockIn')}
                      </Button>
                    )}
                  </div>
                </div>

                {/* Admin-assisted shift controls (Owner Admin / Co-Admin) */}
                {auth.isAdmin && activeMembers.length > 0 ? (
                  <div className="shift-assist-card" data-testid="admin-assist-shift">
                    <h3 className="shift-subhead">{t('shifts:attendance.assistTitle')}</h3>
                    <div className="shift-assist-row">
                      <div className="auth-field shift-assist-select-wrap">
                        <label htmlFor="assist-member-select" className="auth-label">
                          {t('shifts:attendance.assistLabel')}
                        </label>
                        <select
                          id="assist-member-select"
                          className="native-select"
                          value={assistAccountId}
                          onChange={(e) => setAssistAccountId(e.target.value)}
                        >
                          {activeMembers.map((m) => (
                            <option key={m.accountId} value={String(m.accountId)}>
                              {m.displayName} ({t(`admin:roles.${m.role}`)}) —{' '}
                              {m.onDuty
                                ? t('shifts:attendance.onDutySince', {
                                    time: m.checkedInTime || '',
                                  })
                                : t('shifts:attendance.offDuty')}
                            </option>
                          ))}
                        </select>
                      </div>
                      <div className="shift-assist-actions">
                        <Button
                          type="primary"
                          className="touch-btn-sm"
                          disabled={shiftBusy || !selectedAssistMember || selectedAssistMember.onDuty}
                          onClick={() =>
                            selectedAssistMember &&
                            void recordShift('IN', selectedAssistMember.accountId)
                          }
                        >
                          {t('shifts:attendance.assistClockIn')}
                        </Button>
                        <Button
                          danger
                          className="touch-btn-sm"
                          disabled={
                            shiftBusy || !selectedAssistMember || !selectedAssistMember.onDuty
                          }
                          onClick={() =>
                            selectedAssistMember &&
                            void recordShift('OUT', selectedAssistMember.accountId)
                          }
                        >
                          {t('shifts:attendance.assistClockOut')}
                        </Button>
                      </div>
                    </div>
                  </div>
                ) : null}

                {/* Currently on duty */}
                <div>
                  <h3 className="shift-subhead">{t('shifts:attendance.onDutyHeading')}</h3>
                  {!shifts || shifts.onDuty.length === 0 ? (
                    <p className="empty-inline-note" data-testid="empty-on-duty-note">
                      {t('shifts:attendance.emptyOnDuty')}
                    </p>
                  ) : (
                    <ul className="on-duty-list" data-testid="on-duty-list">
                      {shifts.onDuty.map((person) => (
                        <li
                          key={person.accountId}
                          className="on-duty-row"
                          data-testid={`on-duty-row-${person.accountId}`}
                        >
                          <div className="person">
                            <span className="miniav" aria-hidden="true">
                              {initialsOf(person.displayName)}
                            </span>
                            <div>
                              <div className="on-duty-name-row">
                                <b>{person.displayName}</b>
                                <span
                                  className={`team-badge team-badge--${person.role.toLowerCase()}`}
                                >
                                  {t(`admin:roles.${person.role}`)}
                                </span>
                              </div>
                              <small>
                                {t('shifts:attendance.checkedInAt', {
                                  time: person.checkedInTime,
                                })}
                                {person.recordedById &&
                                person.recordedById !== person.accountId &&
                                person.recordedByName
                                  ? ` · ${t('shifts:attendance.recordedBy', {
                                      name: person.recordedByName,
                                    })}`
                                  : ''}
                              </small>
                            </div>
                          </div>
                          {auth.isAdmin ? (
                            <Button
                              className="touch-btn-sm"
                              danger
                              disabled={shiftBusy}
                              onClick={() => void recordShift('OUT', person.accountId)}
                            >
                              {t('shifts:clockOut')}
                            </Button>
                          ) : null}
                        </li>
                      ))}
                    </ul>
                  )}
                </div>

                {/* Today's shift log */}
                <div>
                  <h3 className="shift-subhead">{t('shifts:attendance.logHeading')}</h3>
                  {!shifts || shifts.events.length === 0 ? (
                    <p className="empty-inline-note">{t('shifts:attendance.logEmpty')}</p>
                  ) : (
                    <div className="shift-table-wrap">
                      <table className="shift-log-table">
                        <thead>
                          <tr>
                            <th scope="col">{t('shifts:attendance.colStaff')}</th>
                            <th scope="col">{t('shifts:attendance.colAction')}</th>
                            <th scope="col">{t('shifts:attendance.colTime')}</th>
                            <th scope="col">{t('shifts:attendance.colRecordedBy')}</th>
                          </tr>
                        </thead>
                        <tbody>
                          {shifts.events.map((ev) => (
                            <tr key={ev.id}>
                              <td>
                                <strong>{ev.accountName}</strong>
                              </td>
                              <td>
                                <span
                                  className={`shift-action-pill ${
                                    ev.action === 'IN' ? 'is-in' : 'is-out'
                                  }`}
                                >
                                  <span aria-hidden="true">{ev.action === 'IN' ? '●' : '○'}</span>{' '}
                                  {ev.action === 'IN'
                                    ? t('shifts:attendance.actionIn')
                                    : t('shifts:attendance.actionOut')}
                                </span>
                              </td>
                              <td>{ev.recordedTime}</td>
                              <td>{ev.recordedByName || '—'}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}
                </div>
              </>
            )}
          </div>
        </section>

        {/* ---- Column 2: Cleaning Schedule & Separate Cleaning History Card ---- */}
        <div className="shifts-right-stack">
          <section className="card admin-card" aria-labelledby="cleaning-tasks-heading">
            <div className="cardhead">
              <div>
                <h2 id="cleaning-tasks-heading">{t('shifts:cleaning.title')}</h2>
                <div className="sub">{t('shifts:cleaning.subtitle')}</div>
              </div>
            </div>

            <div className="admin-card-body shifts-card-stack">
              {cleaningActionError ? (
                <InlineAlert variant="error">{cleaningActionError}</InlineAlert>
              ) : null}

              {cleaning ? (
                <div className="cleaning-status-box" data-testid="cleaning-status-box">
                  <div className="cleaning-status-header">
                    <span className={`status-pill ${cleaningStatusMeta.pillClass}`}>
                      <span aria-hidden="true">{cleaningStatusMeta.icon}</span>{' '}
                      {cleaningStatusMeta.label}
                    </span>
                  </div>

                  {cleaningEnabled ? (
                    <>
                      {/* Interactive checklist */}
                      <div>
                        <h3 className="shift-subhead">{t('shifts:cleaning.checklistHeading')}</h3>
                        <ul className="cleaning-checklist">
                          {cleaning.checklist.map((item, idx) => {
                            const checkId = `cleaning-check-${idx}`;
                            const isChecked = checkedItems.includes(item);
                            return (
                              <li key={`${item}-${idx}`}>
                                <label htmlFor={checkId} className="cleaning-check-item">
                                  <input
                                    id={checkId}
                                    type="checkbox"
                                    checked={isChecked}
                                    onChange={() => toggleChecklistItem(item)}
                                  />
                                  <span>{item}</span>
                                </label>
                              </li>
                            );
                          })}
                        </ul>
                      </div>

                      {/* Action buttons */}
                      <div className="cleaning-card-actions">
                        {cleaning.status === 'DUE' ? (
                          <>
                            <Button
                              type="primary"
                              className="touch-btn"
                              disabled={studio.cleaningBusy}
                              aria-busy={studio.cleaningBusy}
                              loading={studio.cleaningBusy ? { delay: 150 } : false}
                              onClick={() => void handleCompleteCleaning()}
                            >
                              {t('shifts:cleaning.markDone')}
                            </Button>
                            <Button
                              className="touch-btn"
                              disabled={studio.cleaningBusy}
                              onClick={() => void handleSnoozeCleaning()}
                            >
                              {t('shifts:cleaning.snooze20')}
                            </Button>
                          </>
                        ) : (
                          <Button
                            type={cleaning.status === 'SNOOZED' ? 'primary' : 'default'}
                            className="touch-btn"
                            disabled={studio.cleaningBusy}
                            aria-busy={studio.cleaningBusy}
                            loading={studio.cleaningBusy ? { delay: 150 } : false}
                            onClick={() => void handleCompleteCleaning()}
                          >
                            {cleaning.status === 'SNOOZED'
                              ? t('shifts:cleaning.markDone')
                              : t('shifts:cleaning.logDoneNow')}
                          </Button>
                        )}
                      </div>
                    </>
                  ) : (
                    <p className="shift-worked-meta" data-testid="cleaning-disabled-note">
                      {auth.isAdmin
                        ? t('shifts:cleaning.disabledDesc')
                        : t('shifts:cleaning.staffDisabledNote')}
                    </p>
                  )}
                </div>
              ) : (
                <div className="shifts-loading">
                  <Spin />
                </div>
              )}

              {/* Admin-editable cleaning schedule & checklist with On/Off toggle */}
              {auth.isAdmin ? (
                <div className="cleaning-config-section" data-testid="cleaning-config-section">
                  <div className="cleaning-config-head">
                    <div>
                      <h3 className="shift-subhead">{t('shifts:cleaning.configHeading')}</h3>
                      <p className="shift-worked-meta">{t('shifts:cleaning.configSubtitle')}</p>
                    </div>
                    <div className="cleaning-toggle-wrap">
                      <span className="cleaning-toggle-state">
                        {cleaningEnabled
                          ? t('shifts:cleaning.toggleOn')
                          : t('shifts:cleaning.toggleOff')}
                      </span>
                      <Switch
                        checked={cleaningEnabled}
                        loading={togglingEnabled}
                        disabled={togglingEnabled}
                        aria-label={t('shifts:cleaning.toggleLabel')}
                        data-testid="cleaning-enabled-switch"
                        onChange={(checked) => void handleToggleCleaningEnabled(checked)}
                      />
                    </div>
                  </div>
                  {configError ? <InlineAlert variant="error">{configError}</InlineAlert> : null}

                  {cleaningEnabled ? (
                    <form
                      onSubmit={(e) => void handleSaveCleaningConfig(e)}
                      noValidate
                      className="auth-form"
                    >
                      <div className="auth-field">
                        <label htmlFor="cleaning-interval-input" className="auth-label">
                          {t('shifts:cleaning.intervalLabel')}
                        </label>
                        <input
                          id="cleaning-interval-input"
                          type="number"
                          min={15}
                          max={720}
                          step={5}
                          className="native-select"
                          value={intervalMinutes}
                          onChange={(e) => setIntervalMinutes(Number(e.target.value))}
                        />
                      </div>

                      <div className="auth-field">
                        <span className="auth-label">{t('shifts:cleaning.checklistLabel')}</span>
                        <ul className="cleaning-config-list">
                          {draftChecklist.map((item, idx) => (
                            <li key={`${item}-${idx}`} className="cleaning-config-row">
                              <span>{item}</span>
                              <Button
                                className="touch-btn-sm"
                                danger
                                disabled={savingConfig}
                                aria-label={t('shifts:cleaning.removeItem', { item })}
                                onClick={() => void handleRemoveChecklistItem(idx)}
                              >
                                ✕
                              </Button>
                            </li>
                          ))}
                        </ul>
                      </div>

                      <div className="cleaning-add-row">
                        <div className="auth-field cleaning-add-input-wrap">
                          <label htmlFor="new-cleaning-item" className="auth-label">
                            {t('shifts:cleaning.newItemLabel')}
                          </label>
                          <Input
                            id="new-cleaning-item"
                            value={newItemText}
                            placeholder={t('shifts:cleaning.newItemPlaceholder')}
                            onChange={(e) => setNewItemText(e.target.value)}
                            onKeyDown={(e) => {
                              if (e.key === 'Enter') {
                                e.preventDefault();
                                void handleAddChecklistItem();
                              }
                            }}
                          />
                        </div>
                        <Button
                          type="default"
                          className="touch-btn-sm"
                          disabled={savingConfig}
                          onClick={() => void handleAddChecklistItem()}
                        >
                          {t('shifts:cleaning.addItem')}
                        </Button>
                      </div>

                      <div>
                        <Button
                          type="primary"
                          htmlType="submit"
                          className="touch-btn"
                          disabled={savingConfig}
                          aria-busy={savingConfig}
                          loading={savingConfig ? { delay: 150 } : false}
                        >
                          {t('shifts:cleaning.saveConfig')}
                        </Button>
                      </div>
                    </form>
                  ) : null}
                </div>
              ) : cleaning && cleaningEnabled ? (
                <p className="shift-worked-meta">
                  {t('shifts:cleaning.staffConfigNote', {
                    minutes: cleaning.intervalMinutes,
                    open: cleaning.openTime,
                    close: cleaning.closeTime,
                  })}
                </p>
              ) : null}
            </div>
          </section>

          {/* ---- Separate Card: Today's Cleaning History ---- */}
          <section
            className="card admin-card"
            aria-labelledby="cleaning-history-heading"
            data-testid="cleaning-history-card"
          >
            <div className="cardhead">
              <div>
                <h2 id="cleaning-history-heading">{t('shifts:cleaning.historyHeading')}</h2>
                <div className="sub">{t('shifts:cleaning.historySubtitle')}</div>
              </div>
            </div>
            <div className="admin-card-body">
              {!cleaning || cleaning.history.length === 0 ? (
                <p className="empty-inline-note">{t('shifts:cleaning.historyEmpty')}</p>
              ) : (
                <ul className="cleaning-history-list" data-testid="cleaning-history-list">
                  {cleaning.history.map((item) => (
                    <li key={item.id} className="cleaning-history-row">
                      <div className="cleaning-history-top">
                        <strong>
                          {t('shifts:cleaning.completedByAt', {
                            name: item.completedByName || '—',
                            time: item.completedTime || '',
                          })}
                        </strong>
                      </div>
                      {item.checklist.length > 0 ? (
                        <ul className="cleaning-preview-chips">
                          {item.checklist.map((c, idx) => (
                            <li key={`${item.id}-${idx}`} className="cleaning-preview-chip">
                              {c}
                            </li>
                          ))}
                        </ul>
                      ) : null}
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </section>
        </div>
      </div>
    </div>
  );
}
