'use client';

import { Button, Input, Modal, Popconfirm, Spin, Switch } from 'antd';
import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import { api, translateApiError } from '@/lib/api';
import { useNotify } from '@/lib/notify';
import type {
  ShiftAction,
  StudioTaskItem,
  TaskChecklistItem,
  TaskTag,
  TodayShifts,
} from '@/lib/types';
import { InlineAlert } from '../InlineAlert';

const TAG_COLOR_SWATCHES = [
  '#2f6b47',
  '#1d5b8c',
  '#8b5e34',
  '#9c4221',
  '#6b46c1',
  '#b7791f',
  '#b83280',
  '#374151',
];

const INTERVAL_PRESETS = [30, 60, 120, 240] as const;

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

  // ---- Studio Tasks & Tags state --------------------------------------------------------------------
  const [selectedTagFilter, setSelectedTagFilter] = useState<string>('ALL');
  const [taskActionError, setTaskActionError] = useState<string | null>(null);
  const [newItemDrafts, setNewItemDrafts] = useState<Record<number, string>>({});

  // Create / Edit Task modal state
  const [taskModalOpen, setTaskModalOpen] = useState(false);
  const [editingTask, setEditingTask] = useState<StudioTaskItem | null>(null);
  const [formTitle, setFormTitle] = useState('');
  const [formTagId, setFormTagId] = useState<string>('');
  const [formAssigneeId, setFormAssigneeId] = useState<string>('');
  const [formDeadlineMode, setFormDeadlineMode] = useState<'eod' | 'specific'>('eod');
  const [formDueTime, setFormDueTime] = useState('18:00');
  const [formReminderEnabled, setFormReminderEnabled] = useState(false);
  const [formReminderInterval, setFormReminderInterval] = useState<string>('');
  const [formChecklist, setFormChecklist] = useState<string[]>([]);
  const [formChecklistInput, setFormChecklistInput] = useState('');
  const [formError, setFormError] = useState<string | null>(null);
  const [formSaving, setFormSaving] = useState(false);

  // Manage Tags modal state
  const [tagsModalOpen, setTagsModalOpen] = useState(false);
  const [editingTag, setEditingTag] = useState<TaskTag | null>(null);
  const [tagName, setTagName] = useState('');
  const [tagColor, setTagColor] = useState(TAG_COLOR_SWATCHES[0]);
  const [tagFormError, setTagFormError] = useState<string | null>(null);
  const [tagSaving, setTagSaving] = useState(false);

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
    void studio.refreshTasks();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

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
      const preferred = activeMembers.find((m) => m.role === 'STAFF') ?? activeMembers[0];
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

  // ---- Task board derived lists ---------------------------------------------------------------------
  const taskBoard = studio.taskBoard;
  const studioTags = taskBoard?.tags ?? [];
  const allTasks = taskBoard?.tasks ?? [];
  const assignableStaff = taskBoard?.assignableStaff ?? [];
  const history = taskBoard?.history ?? [];

  const hasUntagged = useMemo(() => allTasks.some((task) => task.tagId === null), [allTasks]);

  const filteredTasks = useMemo(() => {
    if (selectedTagFilter === 'ALL') return allTasks;
    if (selectedTagFilter === 'UNTAGGED') return allTasks.filter((task) => task.tagId === null);
    const id = Number(selectedTagFilter);
    return allTasks.filter((task) => task.tagId === id);
  }, [allTasks, selectedTagFilter]);

  const openTaskCount = useMemo(
    () => allTasks.filter((task) => task.status === 'OPEN').length,
    [allTasks],
  );

  // Reset filter if the selected tag was removed
  useEffect(() => {
    if (selectedTagFilter === 'ALL' || selectedTagFilter === 'UNTAGGED') return;
    if (!studioTags.some((tag) => String(tag.id) === selectedTagFilter)) {
      setSelectedTagFilter('ALL');
    }
  }, [selectedTagFilter, studioTags]);

  const formatIntervalLabel = useCallback(
    (minutes: number | null | undefined) => {
      if (minutes == null) return t('shifts:tasks.intervalNone');
      if (minutes === 30) return t('shifts:tasks.interval30m');
      if (minutes === 60) return t('shifts:tasks.interval60m');
      if (minutes === 120) return t('shifts:tasks.interval2h');
      if (minutes === 240) return t('shifts:tasks.interval4h');
      return t('shifts:tasks.intervalCustom', { minutes });
    },
    [t],
  );

  const taskStatusMeta = useCallback(
    (task: StudioTaskItem) => {
      if (task.status === 'DONE' || task.reminderState === 'DONE') {
        return {
          pillClass: 'status-pill--active',
          icon: '✓',
          label: t('shifts:tasks.statusDone'),
        };
      }
      switch (task.reminderState) {
        case 'DUE':
          return {
            pillClass: 'status-pill--warning',
            icon: '✦',
            label: t('shifts:tasks.statusDue'),
          };
        case 'SNOOZED':
          return {
            pillClass: 'status-pill--info',
            icon: '◷',
            label: t('shifts:tasks.statusSnoozed', {
              time: task.snoozedUntilTime || '',
            }),
          };
        case 'UPCOMING':
          return {
            pillClass: 'status-pill--info',
            icon: '●',
            label: task.nextRemindTime
              ? t('shifts:tasks.statusUpcoming', { time: task.nextRemindTime })
              : t('shifts:tasks.statusUpcomingNone'),
          };
        case 'OUTSIDE_HOURS':
          return {
            pillClass: 'status-pill--archived',
            icon: '◌',
            label: t('shifts:tasks.statusOutsideHours', {
              open: taskBoard?.openTime || '09:00',
              close: taskBoard?.closeTime || '21:00',
            }),
          };
        default:
          return {
            pillClass: 'status-pill--archived',
            icon: '◌',
            label: t('shifts:tasks.statusOff'),
          };
      }
    },
    [t, taskBoard?.closeTime, taskBoard?.openTime],
  );

  // ---- Task inline action handlers ------------------------------------------------------------------
  const handleToggleChecklistItem = async (task: StudioTaskItem, item: TaskChecklistItem) => {
    setTaskActionError(null);
    const res = await studio.toggleTaskChecklistItem(task.id, item.id, !item.checked);
    if (!res.ok) {
      const msg = res.error || t('errors:UNKNOWN_ERROR');
      setTaskActionError(msg);
      notify.error(msg);
    }
  };

  const handleAddInlineItem = async (taskId: number) => {
    const label = (newItemDrafts[taskId] ?? '').trim();
    if (!label) return;
    setTaskActionError(null);
    const res = await studio.addTaskChecklistItem(taskId, label);
    if (!res.ok) {
      const msg = res.error || t('errors:BAD_REQUEST');
      setTaskActionError(msg);
      notify.error(msg);
      return;
    }
    setNewItemDrafts((prev) => ({ ...prev, [taskId]: '' }));
    notify.success(t('shifts:tasks.itemAddedToast'));
  };

  const handleRemoveInlineItem = async (taskId: number, itemId: string) => {
    setTaskActionError(null);
    const res = await studio.removeTaskChecklistItem(taskId, itemId);
    if (!res.ok) {
      const msg = res.error || t('errors:BAD_REQUEST');
      setTaskActionError(msg);
      notify.error(msg);
      return;
    }
    notify.success(t('shifts:tasks.itemRemovedToast'));
  };

  const handleToggleTaskReminder = async (task: StudioTaskItem, enabled: boolean) => {
    setTaskActionError(null);
    const nextInterval = enabled ? (task.reminderIntervalMinutes ?? 60) : task.reminderIntervalMinutes;
    const res = await studio.updateTask(task.id, {
      reminderEnabled: enabled,
      reminderIntervalMinutes: nextInterval,
    });
    if (!res.ok) {
      const msg = res.error || t('errors:BAD_REQUEST');
      setTaskActionError(msg);
      notify.error(msg);
      return;
    }
    notify.success(t('shifts:tasks.reminderUpdatedToast'));
  };

  const handleChangeTaskInterval = async (task: StudioTaskItem, rawValue: string) => {
    setTaskActionError(null);
    const interval = rawValue === '' ? null : Number(rawValue);
    const res = await studio.updateTask(task.id, {
      reminderEnabled: true,
      reminderIntervalMinutes: interval,
    });
    if (!res.ok) {
      const msg = res.error || t('errors:BAD_REQUEST');
      setTaskActionError(msg);
      notify.error(msg);
      return;
    }
    notify.success(t('shifts:tasks.reminderUpdatedToast'));
  };

  const handleCompleteTask = async (task: StudioTaskItem) => {
    setTaskActionError(null);
    const res = await studio.completeTask(task.id);
    if (!res.ok) {
      const msg = res.error || t('errors:UNKNOWN_ERROR');
      setTaskActionError(msg);
      notify.error(msg);
      return;
    }
    const latest = res.data?.history?.[0];
    notify.success(
      t('shifts:tasks.doneSuccess', {
        title: task.title,
        name: latest?.completedByName || auth.account?.displayName || '',
        time: latest?.completedTime || '',
      }),
    );
  };

  const handleSnoozeTask = async (task: StudioTaskItem) => {
    setTaskActionError(null);
    const res = await studio.snoozeTask(task.id);
    if (!res.ok) {
      const msg = res.error || t('errors:TASK_NOT_DUE');
      setTaskActionError(msg);
      notify.error(msg);
      return;
    }
    notify.info(
      t('shifts:tasks.snoozeSuccess', {
        title: task.title,
        time: res.data?.task?.snoozedUntilTime || '',
      }),
    );
  };

  const handleReopenTask = async (task: StudioTaskItem) => {
    setTaskActionError(null);
    const res = await studio.reopenTask(task.id);
    if (!res.ok) {
      const msg = res.error || t('errors:UNKNOWN_ERROR');
      setTaskActionError(msg);
      notify.error(msg);
      return;
    }
    notify.success(t('shifts:tasks.reopenedToast', { title: task.title }));
  };

  const handleDeleteTask = async (task: StudioTaskItem) => {
    setTaskActionError(null);
    const res = await studio.deleteTask(task.id);
    if (!res.ok) {
      const msg = res.error || t('errors:UNKNOWN_ERROR');
      setTaskActionError(msg);
      notify.error(msg);
      return;
    }
    notify.success(t('shifts:tasks.deletedToast', { title: task.title }));
  };

  // ---- Create / Edit Task Modal handlers ------------------------------------------------------------
  const openCreateTaskModal = () => {
    setEditingTask(null);
    setFormTitle('');
    const defaultTag = studioTags.find((tag) => tag.name.toLowerCase() === 'cleaning') ?? studioTags[0];
    setFormTagId(defaultTag ? String(defaultTag.id) : '');
    setFormAssigneeId('');
    setFormDeadlineMode('eod');
    setFormDueTime(taskBoard?.closeTime || '18:00');
    setFormReminderEnabled(false);
    setFormReminderInterval('');
    setFormChecklist([]);
    setFormChecklistInput('');
    setFormError(null);
    setTaskModalOpen(true);
  };

  const openEditTaskModal = (task: StudioTaskItem) => {
    setEditingTask(task);
    setFormTitle(task.title);
    setFormTagId(task.tagId !== null ? String(task.tagId) : '');
    setFormAssigneeId(task.assignedAccountId !== null ? String(task.assignedAccountId) : '');
    setFormDeadlineMode(task.dueTime ? 'specific' : 'eod');
    setFormDueTime(task.dueTime || taskBoard?.closeTime || '18:00');
    setFormReminderEnabled(task.reminderEnabled);
    setFormReminderInterval(
      task.reminderIntervalMinutes != null ? String(task.reminderIntervalMinutes) : '',
    );
    setFormChecklist(task.checklist.map((item) => item.label));
    setFormChecklistInput('');
    setFormError(null);
    setTaskModalOpen(true);
  };

  const handleAddDraftChecklistItem = () => {
    const trimmed = formChecklistInput.trim();
    if (!trimmed) return;
    if (formChecklist.length >= 30) return;
    setFormChecklist((prev) => [...prev, trimmed]);
    setFormChecklistInput('');
  };

  const handleSubmitTaskModal = async (e: FormEvent) => {
    e.preventDefault();
    const title = formTitle.trim();
    if (!title) {
      setFormError(t('errors:TASK_TITLE_REQUIRED'));
      return;
    }
    setFormError(null);
    setFormSaving(true);
    try {
      const pendingDraft = formChecklistInput.trim();
      const checklistLabels = pendingDraft ? [...formChecklist, pendingDraft] : formChecklist;
      const tagId = formTagId ? Number(formTagId) : null;
      const assignedAccountId = formAssigneeId ? Number(formAssigneeId) : null;
      const dueTime = formDeadlineMode === 'specific' ? formDueTime.trim() : null;
      const reminderIntervalMinutes =
        formReminderEnabled && formReminderInterval !== '' ? Number(formReminderInterval) : null;

      if (editingTask) {
        const existingByLabel = new Map(editingTask.checklist.map((c) => [c.label, c]));
        const nextChecklist: TaskChecklistItem[] = checklistLabels.map((label) => {
          const prev = existingByLabel.get(label);
          return prev ? { ...prev } : { id: '', label, checked: false };
        });
        const res = await studio.updateTask(editingTask.id, {
          title,
          tagId,
          assignedAccountId,
          dueTime,
          reminderEnabled: formReminderEnabled,
          reminderIntervalMinutes,
          checklist: nextChecklist,
        });
        if (!res.ok) {
          setFormError(res.error || t('errors:BAD_REQUEST'));
          return;
        }
        notify.success(t('shifts:tasks.updatedToast', { title }));
      } else {
        const res = await studio.createTask({
          title,
          tagId,
          assignedAccountId,
          dueTime,
          reminderEnabled: formReminderEnabled,
          reminderIntervalMinutes,
          checklist: checklistLabels,
        });
        if (!res.ok) {
          setFormError(res.error || t('errors:BAD_REQUEST'));
          return;
        }
        notify.success(t('shifts:tasks.createdToast', { title }));
      }
      setTaskModalOpen(false);
    } finally {
      setFormSaving(false);
    }
  };

  // ---- Manage Tags Modal handlers -------------------------------------------------------------------
  const openTagsModal = () => {
    setEditingTag(null);
    setTagName('');
    setTagColor(TAG_COLOR_SWATCHES[0]);
    setTagFormError(null);
    setTagsModalOpen(true);
  };

  const startEditTag = (tag: TaskTag) => {
    setEditingTag(tag);
    setTagName(tag.name);
    setTagColor(tag.color);
    setTagFormError(null);
  };

  const handleSubmitTagForm = async (e: FormEvent) => {
    e.preventDefault();
    const trimmed = tagName.trim();
    if (!trimmed) {
      setTagFormError(t('errors:TAG_NAME_REQUIRED'));
      return;
    }
    setTagFormError(null);
    setTagSaving(true);
    try {
      if (editingTag) {
        const res = await studio.updateTaskTag(editingTag.id, { name: trimmed, color: tagColor });
        if (!res.ok) {
          setTagFormError(res.error || t('errors:BAD_REQUEST'));
          return;
        }
        notify.success(t('shifts:tasks.tagsModal.updatedToast', { name: trimmed }));
        setEditingTag(null);
        setTagName('');
      } else {
        const res = await studio.createTaskTag({ name: trimmed, color: tagColor });
        if (!res.ok) {
          setTagFormError(res.error || t('errors:BAD_REQUEST'));
          return;
        }
        notify.success(t('shifts:tasks.tagsModal.createdToast', { name: trimmed }));
        setTagName('');
      }
    } finally {
      setTagSaving(false);
    }
  };

  const handleDeleteTag = async (tag: TaskTag) => {
    setTagFormError(null);
    const res = await studio.deleteTaskTag(tag.id);
    if (!res.ok) {
      const msg = res.error || t('errors:UNKNOWN_ERROR');
      setTagFormError(msg);
      notify.error(msg);
      return;
    }
    if (editingTag?.id === tag.id) {
      setEditingTag(null);
      setTagName('');
    }
    notify.success(t('shifts:tasks.tagsModal.deletedToast', { name: tag.name }));
  };

  const onDutyCount = shifts?.onDutyCount ?? 0;
  const myStatus = shifts?.myStatus;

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
          {taskBoard ? (
            <span className="meta-pill" data-testid="open-tasks-count-pill">
              {t('shifts:tasks.openCount', { count: openTaskCount })}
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

        {/* ---- Column 2: Unified Studio Tasks Card + Separate Task History Card ---- */}
        <div className="shifts-right-stack">
          <section className="card admin-card" aria-labelledby="studio-tasks-heading">
            <div className="cardhead task-cardhead">
              <div>
                <h2 id="studio-tasks-heading">{t('shifts:tasks.title')}</h2>
                <div className="sub">{t('shifts:tasks.subtitle')}</div>
              </div>
              {auth.isAdmin ? (
                <div className="task-header-actions">
                  <Button
                    className="touch-btn-sm"
                    data-testid="manage-tags-btn"
                    onClick={openTagsModal}
                  >
                    {t('shifts:tasks.manageTags')}
                  </Button>
                  <Button
                    type="primary"
                    className="touch-btn-sm"
                    data-testid="new-task-btn"
                    onClick={openCreateTaskModal}
                  >
                    + {t('shifts:tasks.newTask')}
                  </Button>
                </div>
              ) : null}
            </div>

            <div className="admin-card-body shifts-card-stack">
              {taskActionError ? <InlineAlert variant="error">{taskActionError}</InlineAlert> : null}

              {!taskBoard ? (
                <div className="shifts-loading">
                  <Spin />
                </div>
              ) : (
                <>
                  {/* Colored tag filter bar */}
                  {studioTags.length > 0 || hasUntagged ? (
                    <div
                      className="task-filter-bar"
                      role="group"
                      aria-label={t('shifts:tasks.manageTags')}
                      data-testid="task-tag-filter-bar"
                    >
                      <button
                        type="button"
                        className={`task-filter-pill ${selectedTagFilter === 'ALL' ? 'is-active' : ''}`}
                        aria-pressed={selectedTagFilter === 'ALL'}
                        onClick={() => setSelectedTagFilter('ALL')}
                      >
                        {t('shifts:tasks.filterAll')} ({allTasks.length})
                      </button>
                      {studioTags.map((tag) => {
                        const active = selectedTagFilter === String(tag.id);
                        return (
                          <button
                            key={tag.id}
                            type="button"
                            className={`task-filter-pill ${active ? 'is-active' : ''}`}
                            aria-pressed={active}
                            style={{ borderColor: active ? tag.color : undefined }}
                            onClick={() => setSelectedTagFilter(String(tag.id))}
                          >
                            <span
                              className="task-tag-dot"
                              aria-hidden="true"
                              style={{ backgroundColor: tag.color }}
                            />
                            <span>{tag.name}</span>
                          </button>
                        );
                      })}
                      {hasUntagged ? (
                        <button
                          type="button"
                          className={`task-filter-pill ${selectedTagFilter === 'UNTAGGED' ? 'is-active' : ''}`}
                          aria-pressed={selectedTagFilter === 'UNTAGGED'}
                          onClick={() => setSelectedTagFilter('UNTAGGED')}
                        >
                          {t('shifts:tasks.filterUntagged')}
                        </button>
                      ) : null}
                    </div>
                  ) : null}

                  {/* Task cards */}
                  {allTasks.length === 0 ? (
                    <div className="task-empty-box" data-testid="tasks-empty-state">
                      <p className="shift-status-line">{t('shifts:tasks.emptyTitle')}</p>
                      <p className="shift-worked-meta">
                        {auth.isAdmin
                          ? t('shifts:tasks.emptyAdminHint')
                          : t('shifts:tasks.emptyStaffHint')}
                      </p>
                    </div>
                  ) : filteredTasks.length === 0 ? (
                    <p className="empty-inline-note">{t('shifts:tasks.emptyFiltered')}</p>
                  ) : (
                    <ul className="task-list" data-testid="task-list">
                      {filteredTasks.map((task) => {
                        const statusMeta = taskStatusMeta(task);
                        const isDone = task.status === 'DONE';
                        const draftItem = newItemDrafts[task.id] ?? '';
                        const intervalIsPreset =
                          task.reminderIntervalMinutes === null ||
                          INTERVAL_PRESETS.includes(
                            task.reminderIntervalMinutes as (typeof INTERVAL_PRESETS)[number],
                          );

                        return (
                          <li
                            key={task.id}
                            className={`task-card ${isDone ? 'is-done' : ''} ${
                              task.isDue ? 'is-due' : ''
                            }`}
                            data-testid={`task-card-${task.id}`}
                          >
                            <div className="task-card-top">
                              <div className="task-card-title-group">
                                {task.tagName ? (
                                  <span
                                    className="task-tag-pill"
                                    style={{ borderColor: task.tagColor || '#2f6b47' }}
                                  >
                                    <span
                                      className="task-tag-dot"
                                      aria-hidden="true"
                                      style={{ backgroundColor: task.tagColor || '#2f6b47' }}
                                    />
                                    <span>{task.tagName}</span>
                                  </span>
                                ) : null}
                                <h3 className={`task-card-title ${isDone ? 'is-done' : ''}`}>
                                  {task.title}
                                </h3>
                              </div>

                              <div className="task-card-top-right">
                                <span className={`status-pill ${statusMeta.pillClass}`}>
                                  <span aria-hidden="true">{statusMeta.icon}</span>{' '}
                                  {statusMeta.label}
                                </span>
                                {auth.isAdmin ? (
                                  <div className="task-admin-icon-actions">
                                    <Button
                                      className="touch-btn-sm"
                                      aria-label={t('shifts:tasks.editTaskAria', {
                                        title: task.title,
                                      })}
                                      onClick={() => openEditTaskModal(task)}
                                    >
                                      {t('common:actions.edit')}
                                    </Button>
                                    <Popconfirm
                                      title={t('shifts:tasks.deleteConfirmTitle', {
                                        title: task.title,
                                      })}
                                      description={t('shifts:tasks.deleteConfirmDesc')}
                                      okText={t('common:actions.delete')}
                                      cancelText={t('common:actions.cancel')}
                                      okButtonProps={{ danger: true }}
                                      onConfirm={() => void handleDeleteTask(task)}
                                    >
                                      <Button
                                        danger
                                        className="touch-btn-sm"
                                        aria-label={t('shifts:tasks.deleteTaskAria', {
                                          title: task.title,
                                        })}
                                      >
                                        ✕
                                      </Button>
                                    </Popconfirm>
                                  </div>
                                ) : null}
                              </div>
                            </div>

                            {/* Assignee, deadline & checklist progress */}
                            <div className="task-meta-row">
                              <span className="task-meta-chip">
                                {task.assignedDisplayName
                                  ? t('shifts:tasks.assignedTo', {
                                      name: task.assignedDisplayName,
                                    })
                                  : t('shifts:tasks.allStaff')}
                              </span>
                              <span
                                className={`task-meta-chip ${task.isOverdue ? 'is-overdue' : ''}`}
                              >
                                {task.dueTime
                                  ? t('shifts:tasks.dueBy', { time: task.dueTime })
                                  : t('shifts:tasks.endOfDay', { time: task.effectiveDueTime })}
                                {task.isOverdue ? ` · ${t('shifts:tasks.overdue')}` : ''}
                              </span>
                              {task.totalItemsCount > 0 ? (
                                <span className="task-meta-chip">
                                  {t('shifts:tasks.progress', {
                                    done: task.completedItemsCount,
                                    total: task.totalItemsCount,
                                  })}
                                </span>
                              ) : null}
                            </div>

                            {/* Interactive per-item todo checklist */}
                            {task.checklist.length > 0 ? (
                              <ul className="cleaning-checklist">
                                {task.checklist.map((item) => {
                                  const checkId = `task-${task.id}-item-${item.id}`;
                                  return (
                                    <li key={item.id} className="task-check-row">
                                      <label
                                        htmlFor={checkId}
                                        className={`cleaning-check-item task-check-label ${
                                          item.checked ? 'is-checked' : ''
                                        }`}
                                      >
                                        <input
                                          id={checkId}
                                          type="checkbox"
                                          checked={item.checked}
                                          disabled={!task.canAct || isDone || studio.taskBusy}
                                          onChange={() => void handleToggleChecklistItem(task, item)}
                                        />
                                        <span>{item.label}</span>
                                      </label>
                                      {auth.isAdmin && !isDone ? (
                                        <Button
                                          danger
                                          className="touch-btn-sm task-item-remove-btn"
                                          disabled={studio.taskBusy}
                                          aria-label={t('shifts:tasks.removeItemAria', {
                                            item: item.label,
                                          })}
                                          onClick={() =>
                                            void handleRemoveInlineItem(task.id, item.id)
                                          }
                                        >
                                          ✕
                                        </Button>
                                      ) : null}
                                    </li>
                                  );
                                })}
                              </ul>
                            ) : null}

                            {/* Admin inline add checklist item */}
                            {auth.isAdmin && !isDone ? (
                              <div className="task-inline-add-row">
                                <Input
                                  value={draftItem}
                                  placeholder={t('shifts:tasks.addItemPlaceholder')}
                                  aria-label={t('shifts:tasks.addItemPlaceholder')}
                                  disabled={studio.taskBusy}
                                  onChange={(e) =>
                                    setNewItemDrafts((prev) => ({
                                      ...prev,
                                      [task.id]: e.target.value,
                                    }))
                                  }
                                  onPressEnter={(e) => {
                                    e.preventDefault();
                                    void handleAddInlineItem(task.id);
                                  }}
                                />
                                <Button
                                  className="touch-btn-sm"
                                  disabled={studio.taskBusy || !draftItem.trim()}
                                  onClick={() => void handleAddInlineItem(task.id)}
                                >
                                  + {t('shifts:tasks.addItem')}
                                </Button>
                              </div>
                            ) : null}

                            {/* Inline Reminder Toggle & Interval (None / 30m / 60m / 2h / 4h) */}
                            {!isDone ? (
                              <div className="task-reminder-row">
                                <div className="task-reminder-toggle-group">
                                  <span className="task-reminder-label">
                                    {t('shifts:tasks.reminderLabel')}
                                  </span>
                                  {auth.isAdmin ? (
                                    <>
                                      <Switch
                                        checked={task.reminderEnabled}
                                        disabled={studio.taskBusy}
                                        aria-label={t('shifts:tasks.reminderToggleAria', {
                                          title: task.title,
                                        })}
                                        data-testid={`task-reminder-switch-${task.id}`}
                                        onChange={(checked) =>
                                          void handleToggleTaskReminder(task, checked)
                                        }
                                      />
                                      <span className="cleaning-toggle-state">
                                        {task.reminderEnabled
                                          ? t('shifts:tasks.reminderOn')
                                          : t('shifts:tasks.reminderOff')}
                                      </span>
                                    </>
                                  ) : (
                                    <span className="cleaning-toggle-state">
                                      {task.reminderEnabled && task.reminderIntervalMinutes != null
                                        ? `${t('shifts:tasks.intervalLabel')}: ${formatIntervalLabel(
                                            task.reminderIntervalMinutes,
                                          )}`
                                        : t('shifts:tasks.reminderOff')}
                                    </span>
                                  )}
                                </div>

                                {auth.isAdmin && task.reminderEnabled ? (
                                  <div className="task-interval-select-wrap">
                                    <label
                                      htmlFor={`task-interval-${task.id}`}
                                      className="task-interval-label"
                                    >
                                      {t('shifts:tasks.intervalLabel')}
                                    </label>
                                    <select
                                      id={`task-interval-${task.id}`}
                                      className="native-select task-interval-select"
                                      data-testid={`task-interval-select-${task.id}`}
                                      disabled={studio.taskBusy}
                                      value={
                                        task.reminderIntervalMinutes != null
                                          ? String(task.reminderIntervalMinutes)
                                          : ''
                                      }
                                      onChange={(e) =>
                                        void handleChangeTaskInterval(task, e.target.value)
                                      }
                                    >
                                      <option value="">{t('shifts:tasks.intervalNone')}</option>
                                      <option value="30">{t('shifts:tasks.interval30m')}</option>
                                      <option value="60">{t('shifts:tasks.interval60m')}</option>
                                      <option value="120">{t('shifts:tasks.interval2h')}</option>
                                      <option value="240">{t('shifts:tasks.interval4h')}</option>
                                      {!intervalIsPreset && task.reminderIntervalMinutes != null ? (
                                        <option value={String(task.reminderIntervalMinutes)}>
                                          {formatIntervalLabel(task.reminderIntervalMinutes)}
                                        </option>
                                      ) : null}
                                    </select>
                                  </div>
                                ) : null}
                              </div>
                            ) : null}

                            {/* Task completion / snooze / reopen footer */}
                            <div className="cleaning-card-actions">
                              {!isDone && task.canAct ? (
                                <>
                                  <Button
                                    type="primary"
                                    className="touch-btn-sm"
                                    data-testid={`task-mark-done-${task.id}`}
                                    disabled={studio.taskBusy}
                                    aria-busy={studio.taskBusy}
                                    onClick={() => void handleCompleteTask(task)}
                                  >
                                    {t('shifts:tasks.markDone')}
                                  </Button>
                                  {task.isDue ? (
                                    <Button
                                      className="touch-btn-sm"
                                      data-testid={`task-snooze-${task.id}`}
                                      disabled={studio.taskBusy}
                                      onClick={() => void handleSnoozeTask(task)}
                                    >
                                      {t('shifts:tasks.snooze20')}
                                    </Button>
                                  ) : null}
                                </>
                              ) : null}
                              {isDone && auth.isAdmin ? (
                                <Button
                                  className="touch-btn-sm"
                                  data-testid={`task-reopen-${task.id}`}
                                  disabled={studio.taskBusy}
                                  onClick={() => void handleReopenTask(task)}
                                >
                                  {t('shifts:tasks.reopen')}
                                </Button>
                              ) : null}
                            </div>
                          </li>
                        );
                      })}
                    </ul>
                  )}
                </>
              )}
            </div>
          </section>

          {/* Separate card: Today's Task History */}
          <section
            className="card admin-card"
            aria-labelledby="task-history-heading"
            data-testid="task-history-card"
          >
            <div className="cardhead">
              <div>
                <h2 id="task-history-heading">{t('shifts:tasks.historyHeading')}</h2>
                <div className="sub">{t('shifts:tasks.historySubtitle')}</div>
              </div>
            </div>

            <div className="admin-card-body">
              {!taskBoard ? (
                <div className="shifts-loading">
                  <Spin />
                </div>
              ) : history.length === 0 ? (
                <p className="empty-inline-note">{t('shifts:tasks.historyEmpty')}</p>
              ) : (
                <ul className="cleaning-history-list" data-testid="task-history-list">
                  {history.map((entry) => (
                    <li key={entry.id} className="cleaning-history-row">
                      <div className="task-history-head">
                        {entry.tagName ? (
                          <span
                            className="task-tag-pill"
                            style={{ borderColor: entry.tagColor || '#2f6b47' }}
                          >
                            <span
                              className="task-tag-dot"
                              aria-hidden="true"
                              style={{ backgroundColor: entry.tagColor || '#2f6b47' }}
                            />
                            <span>{entry.tagName}</span>
                          </span>
                        ) : null}
                        <strong>{entry.taskTitle}</strong>
                      </div>
                      <div className="cleaning-history-top">
                        {t('shifts:tasks.completedByAt', {
                          name: entry.completedByName || '—',
                          time: entry.completedTime || '',
                        })}
                      </div>
                      {entry.checklist.length > 0 ? (
                        <ul className="cleaning-preview-chips">
                          {entry.checklist.map((item, idx) => (
                            <li key={`${entry.id}-${idx}`} className="cleaning-preview-chip">
                              {item}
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

      {/* ---- Admin Modal: Create / Edit Task ---- */}
      <Modal
        open={taskModalOpen}
        title={editingTask ? t('shifts:tasks.editTask') : t('shifts:tasks.newTask')}
        onCancel={() => setTaskModalOpen(false)}
        footer={null}
        destroyOnHidden
      >
        <form onSubmit={(e) => void handleSubmitTaskModal(e)} noValidate className="auth-form">
          {formError ? <InlineAlert variant="error">{formError}</InlineAlert> : null}

          <div className="auth-field">
            <label htmlFor="task-form-title" className="auth-label">
              {t('shifts:tasks.form.titleLabel')}
            </label>
            <Input
              id="task-form-title"
              value={formTitle}
              maxLength={160}
              placeholder={t('shifts:tasks.form.titlePlaceholder')}
              onChange={(e) => setFormTitle(e.target.value)}
            />
          </div>

          <div className="task-form-two-col">
            <div className="auth-field">
              <label htmlFor="task-form-tag" className="auth-label">
                {t('shifts:tasks.form.tagLabel')}
              </label>
              <select
                id="task-form-tag"
                className="native-select"
                value={formTagId}
                onChange={(e) => setFormTagId(e.target.value)}
              >
                <option value="">{t('shifts:tasks.form.noTag')}</option>
                {studioTags.map((tag) => (
                  <option key={tag.id} value={String(tag.id)}>
                    {tag.name}
                  </option>
                ))}
              </select>
            </div>

            <div className="auth-field">
              <label htmlFor="task-form-assignee" className="auth-label">
                {t('shifts:tasks.form.assigneeLabel')}
              </label>
              <select
                id="task-form-assignee"
                className="native-select"
                value={formAssigneeId}
                onChange={(e) => setFormAssigneeId(e.target.value)}
              >
                <option value="">{t('shifts:tasks.allStaff')}</option>
                {assignableStaff.map((member) => (
                  <option key={member.id} value={String(member.id)}>
                    {member.displayName}
                  </option>
                ))}
              </select>
            </div>
          </div>

          <div className="auth-field">
            <span className="auth-label">{t('shifts:tasks.form.deadlineLabel')}</span>
            <div className="task-deadline-options">
              <label className="task-radio-pill">
                <input
                  type="radio"
                  name="task-deadline-mode"
                  checked={formDeadlineMode === 'eod'}
                  onChange={() => setFormDeadlineMode('eod')}
                />
                <span>
                  {t('shifts:tasks.form.deadlineEndOfDay', {
                    close: taskBoard?.closeTime || '21:00',
                  })}
                </span>
              </label>
              <label className="task-radio-pill">
                <input
                  type="radio"
                  name="task-deadline-mode"
                  checked={formDeadlineMode === 'specific'}
                  onChange={() => setFormDeadlineMode('specific')}
                />
                <span>{t('shifts:tasks.form.deadlineSpecific')}</span>
              </label>
            </div>
            {formDeadlineMode === 'specific' ? (
              <div className="task-due-time-input-wrap">
                <label htmlFor="task-form-due-time" className="sr-only">
                  {t('shifts:tasks.form.dueTimeLabel')}
                </label>
                <input
                  id="task-form-due-time"
                  type="time"
                  className="native-input"
                  value={formDueTime}
                  onChange={(e) => setFormDueTime(e.target.value)}
                />
              </div>
            ) : null}
          </div>

          <div className="task-form-reminder-box">
            <div className="cleaning-config-head">
              <div>
                <span className="auth-label">{t('shifts:tasks.form.reminderToggleLabel')}</span>
                <p className="shift-worked-meta">
                  {formReminderEnabled
                    ? t('shifts:tasks.form.reminderHintOn')
                    : t('shifts:tasks.form.reminderHintOff')}
                </p>
              </div>
              <Switch
                checked={formReminderEnabled}
                aria-label={t('shifts:tasks.form.reminderToggleLabel')}
                data-testid="task-modal-reminder-switch"
                onChange={(checked) => {
                  setFormReminderEnabled(checked);
                  if (checked && formReminderInterval === '') {
                    setFormReminderInterval('60');
                  }
                }}
              />
            </div>

            {formReminderEnabled ? (
              <div className="auth-field">
                <label htmlFor="task-form-interval" className="auth-label">
                  {t('shifts:tasks.intervalLabel')}
                </label>
                <select
                  id="task-form-interval"
                  className="native-select"
                  value={formReminderInterval}
                  onChange={(e) => setFormReminderInterval(e.target.value)}
                >
                  <option value="">{t('shifts:tasks.intervalNone')}</option>
                  <option value="30">{t('shifts:tasks.interval30m')}</option>
                  <option value="60">{t('shifts:tasks.interval60m')}</option>
                  <option value="120">{t('shifts:tasks.interval2h')}</option>
                  <option value="240">{t('shifts:tasks.interval4h')}</option>
                </select>
              </div>
            ) : null}
          </div>

          <div className="auth-field">
            <span className="auth-label">{t('shifts:tasks.form.checklistLabel')}</span>
            {formChecklist.length > 0 ? (
              <ul className="cleaning-config-list">
                {formChecklist.map((item, idx) => (
                  <li key={`${item}-${idx}`} className="cleaning-config-row">
                    <span>{item}</span>
                    <Button
                      danger
                      className="touch-btn-sm"
                      aria-label={t('shifts:tasks.removeItemAria', { item })}
                      onClick={() =>
                        setFormChecklist((prev) => prev.filter((_, i) => i !== idx))
                      }
                    >
                      ✕
                    </Button>
                  </li>
                ))}
              </ul>
            ) : null}
            <div className="task-inline-add-row">
              <Input
                value={formChecklistInput}
                placeholder={t('shifts:tasks.form.checklistInputPlaceholder')}
                aria-label={t('shifts:tasks.form.checklistInputPlaceholder')}
                onChange={(e) => setFormChecklistInput(e.target.value)}
                onPressEnter={(e) => {
                  e.preventDefault();
                  handleAddDraftChecklistItem();
                }}
              />
              <Button className="touch-btn-sm" onClick={handleAddDraftChecklistItem}>
                + {t('shifts:tasks.addItem')}
              </Button>
            </div>
          </div>

          <div className="modal-footer-actions">
            <Button className="touch-btn-sm" onClick={() => setTaskModalOpen(false)}>
              {t('common:actions.cancel')}
            </Button>
            <Button
              type="primary"
              htmlType="submit"
              className="touch-btn-sm"
              loading={formSaving}
              disabled={formSaving}
            >
              {editingTask ? t('shifts:tasks.form.saveEdit') : t('shifts:tasks.form.saveCreate')}
            </Button>
          </div>
        </form>
      </Modal>

      {/* ---- Admin Modal: Manage Colored Task Tags ---- */}
      <Modal
        open={tagsModalOpen}
        title={t('shifts:tasks.tagsModal.title')}
        onCancel={() => setTagsModalOpen(false)}
        footer={null}
        destroyOnHidden
      >
        <div className="shifts-card-stack">
          <p className="shift-worked-meta">{t('shifts:tasks.tagsModal.subtitle')}</p>
          {tagFormError ? <InlineAlert variant="error">{tagFormError}</InlineAlert> : null}

          <div>
            <h3 className="shift-subhead">{t('shifts:tasks.tagsModal.existingHeading')}</h3>
            {studioTags.length === 0 ? (
              <p className="empty-inline-note">{t('shifts:tasks.tagsModal.empty')}</p>
            ) : (
              <ul className="cleaning-config-list" data-testid="tags-modal-list">
                {studioTags.map((tag) => (
                  <li key={tag.id} className="cleaning-config-row">
                    <span className="task-tag-pill" style={{ borderColor: tag.color }}>
                      <span
                        className="task-tag-dot"
                        aria-hidden="true"
                        style={{ backgroundColor: tag.color }}
                      />
                      <span>{tag.name}</span>
                    </span>
                    <div className="task-admin-icon-actions">
                      <Button
                        className="touch-btn-sm"
                        aria-label={t('shifts:tasks.tagsModal.editAria', { name: tag.name })}
                        onClick={() => startEditTag(tag)}
                      >
                        {t('common:actions.edit')}
                      </Button>
                      <Button
                        danger
                        className="touch-btn-sm"
                        disabled={studio.taskBusy}
                        aria-label={t('shifts:tasks.tagsModal.deleteAria', { name: tag.name })}
                        onClick={() => void handleDeleteTag(tag)}
                      >
                        ✕
                      </Button>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </div>

          <form onSubmit={(e) => void handleSubmitTagForm(e)} noValidate className="auth-form">
            <div className="auth-field">
              <label htmlFor="tag-form-name" className="auth-label">
                {t('shifts:tasks.tagsModal.nameLabel')}
              </label>
              <Input
                id="tag-form-name"
                value={tagName}
                maxLength={60}
                placeholder={t('shifts:tasks.tagsModal.namePlaceholder')}
                onChange={(e) => setTagName(e.target.value)}
              />
            </div>

            <div className="auth-field">
              <span className="auth-label">{t('shifts:tasks.tagsModal.colorLabel')}</span>
              <div className="tag-color-picker-row">
                {TAG_COLOR_SWATCHES.map((swatch) => (
                  <button
                    key={swatch}
                    type="button"
                    className={`tag-color-swatch ${tagColor.toLowerCase() === swatch ? 'is-selected' : ''}`}
                    style={{ backgroundColor: swatch }}
                    aria-label={swatch}
                    aria-pressed={tagColor.toLowerCase() === swatch}
                    onClick={() => setTagColor(swatch)}
                  />
                ))}
                <input
                  type="color"
                  className="tag-color-native"
                  aria-label={t('shifts:tasks.tagsModal.colorLabel')}
                  value={tagColor}
                  onChange={(e) => setTagColor(e.target.value)}
                />
              </div>
            </div>

            <div className="modal-footer-actions">
              {editingTag ? (
                <Button
                  className="touch-btn-sm"
                  onClick={() => {
                    setEditingTag(null);
                    setTagName('');
                    setTagColor(TAG_COLOR_SWATCHES[0]);
                  }}
                >
                  {t('common:actions.cancel')}
                </Button>
              ) : null}
              <Button
                type="primary"
                htmlType="submit"
                className="touch-btn-sm"
                loading={tagSaving}
                disabled={tagSaving}
              >
                {editingTag
                  ? t('shifts:tasks.tagsModal.saveBtn')
                  : t('shifts:tasks.tagsModal.createBtn')}
              </Button>
            </div>
          </form>
        </div>
      </Modal>
    </div>
  );
}
