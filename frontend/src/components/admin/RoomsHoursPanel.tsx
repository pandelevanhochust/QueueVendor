'use client';

import { Button, Input, Modal, Popconfirm } from 'antd';
import { useEffect, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { useAuth } from '@/context/AuthContext';
import { useStudio } from '@/context/StudioContext';
import { useNotify } from '@/lib/notify';
import type { StudioRoom } from '@/lib/types';
import { InlineAlert } from '../InlineAlert';
import { ThemeStrip } from '../ThemeStrip';
import {
  DURATION_LIMITS,
  durationPayload,
  FLEXIBLE_DURATION,
  isValidDuration,
  RoomDurationField,
  type RoomDuration,
} from './RoomDurationField';
import { RoomThemesModal } from './RoomThemesModal';

export function RoomsHoursPanel() {
  const { t } = useTranslation(['admin', 'common', 'errors']);
  const auth = useAuth();
  const studio = useStudio();
  const notify = useNotify();

  // Operating Hours form state
  const [studioName, setStudioName] = useState(
    studio.settings?.name ?? auth.studio?.name ?? '',
  );
  const [openTime, setOpenTime] = useState(
    studio.settings?.defaultOpenTime ?? auth.studio?.defaultOpenTime ?? '09:00',
  );
  const [closeTime, setCloseTime] = useState(
    studio.settings?.defaultCloseTime ?? auth.studio?.defaultCloseTime ?? '21:00',
  );
  const [arrivalWindowMinutes, setArrivalWindowMinutes] = useState(
    studio.settings?.arrivalWindowMinutes ?? 5,
  );
  const [callTimeoutMinutes, setCallTimeoutMinutes] = useState(
    studio.settings?.callTimeoutMinutes ?? 3,
  );
  const [savingHours, setSavingHours] = useState(false);
  const [hoursError, setHoursError] = useState<string | null>(null);

  useEffect(() => {
    if (studio.settings) {
      setStudioName(studio.settings.name);
      setOpenTime(studio.settings.defaultOpenTime);
      setCloseTime(studio.settings.defaultCloseTime);
      if (typeof studio.settings.arrivalWindowMinutes === 'number') {
        setArrivalWindowMinutes(studio.settings.arrivalWindowMinutes);
      }
      if (typeof studio.settings.callTimeoutMinutes === 'number') {
        setCallTimeoutMinutes(studio.settings.callTimeoutMinutes);
      }
    }
  }, [studio.settings]);

  // Create Room modal state
  const [addModalOpen, setAddModalOpen] = useState(false);
  const [roomName, setRoomName] = useState('');
  const [roomDesc, setRoomDesc] = useState('');
  const [roomBackdrop, setRoomBackdrop] = useState('');
  const [roomDuration, setRoomDuration] = useState<RoomDuration>(FLEXIBLE_DURATION);
  const [roomChangeover, setRoomChangeover] = useState(2);
  const [roomMaxFixed, setRoomMaxFixed] = useState(2);
  const [creatingRoom, setCreatingRoom] = useState(false);
  const [roomFormError, setRoomFormError] = useState<string | null>(null);
  const [roomActionError, setRoomActionError] = useState<string | null>(null);
  const [busyRoomId, setBusyRoomId] = useState<number | null>(null);

  // Edit Room modal state
  const [editTarget, setEditTarget] = useState<StudioRoom | null>(null);
  const [editName, setEditName] = useState('');
  const [editDesc, setEditDesc] = useState('');
  const [editDuration, setEditDuration] = useState<RoomDuration>(FLEXIBLE_DURATION);
  const [editChangeover, setEditChangeover] = useState(2);
  const [editMaxFixed, setEditMaxFixed] = useState(2);
  const [themesRoomId, setThemesRoomId] = useState<number | null>(null);
  const [savingEdit, setSavingEdit] = useState(false);
  const [editError, setEditError] = useState<string | null>(null);

  const handleSaveHours = async (e: FormEvent) => {
    e.preventDefault();
    const trimmedName = studioName.trim();
    if (!trimmedName) {
      setHoursError(t('errors:STUDIO_NAME_REQUIRED'));
      return;
    }
    if (!openTime || !closeTime || openTime >= closeTime) {
      setHoursError(t('errors:INVALID_OPERATING_HOURS'));
      return;
    }
    setHoursError(null);
    setSavingHours(true);
    try {
      const res = await studio.updateStudioSettings({
        name: trimmedName,
        defaultOpenTime: openTime,
        defaultCloseTime: closeTime,
        arrivalWindowMinutes,
        callTimeoutMinutes,
      });
      if (!res.ok) {
        const msg = res.error || t('errors:INVALID_OPERATING_HOURS');
        setHoursError(msg);
        notify.error(msg);
        return;
      }
      notify.success(t('admin:roomsHours.hoursSaved', { open: openTime, close: closeTime }));
    } finally {
      setSavingHours(false);
    }
  };

  const openAddModal = () => {
    setRoomFormError(null);
    setRoomName('');
    setRoomDesc('');
    setRoomBackdrop('');
    setRoomDuration(FLEXIBLE_DURATION);
    setRoomChangeover(2);
    setRoomMaxFixed(2);
    setAddModalOpen(true);
  };

  const handleCreateRoom = async (e?: FormEvent) => {
    e?.preventDefault();
    const trimmed = roomName.trim();
    if (!trimmed) {
      setRoomFormError(t('errors:ROOM_NAME_REQUIRED'));
      return;
    }
    if (!isValidDuration(roomDuration)) {
      setRoomFormError(t('errors:INVALID_DURATION', DURATION_LIMITS));
      return;
    }
    setRoomFormError(null);
    setRoomActionError(null);
    setCreatingRoom(true);
    try {
      const res = await studio.createRoom({
        name: trimmed,
        description: roomDesc.trim(),
        backdropTheme: roomBackdrop.trim(),
        ...durationPayload(roomDuration),
        changeoverMinutes: roomChangeover,
        maxFixedPerHour: roomMaxFixed,
      });
      if (!res.ok) {
        const msg = res.error || t('errors:BAD_REQUEST');
        setRoomFormError(msg);
        notify.error(msg);
        return;
      }
      notify.success(t('admin:roomsHours.created', { name: trimmed }));
      setRoomName('');
      setRoomDesc('');
      setRoomBackdrop('');
      setRoomDuration(FLEXIBLE_DURATION);
      setAddModalOpen(false);
    } finally {
      setCreatingRoom(false);
    }
  };

  const openEdit = (room: StudioRoom) => {
    setEditError(null);
    setEditTarget(room);
    setEditName(room.name);
    setEditDesc(room.description || '');
    setEditDuration({
      fixed: room.fixedDuration ?? false,
      minutes: room.defaultDurationMinutes || FLEXIBLE_DURATION.minutes,
    });
    setEditChangeover(room.changeoverMinutes ?? 2);
    setEditMaxFixed(room.maxFixedPerHour ?? 2);
  };

  const handleSaveEdit = async () => {
    if (!editTarget) return;
    const trimmed = editName.trim();
    if (!trimmed) {
      setEditError(t('errors:ROOM_NAME_REQUIRED'));
      return;
    }
    if (!isValidDuration(editDuration)) {
      setEditError(t('errors:INVALID_DURATION', DURATION_LIMITS));
      return;
    }
    setEditError(null);
    setSavingEdit(true);
    try {
      const res = await studio.updateRoom(editTarget.id, {
        name: trimmed,
        description: editDesc.trim(),
        ...durationPayload(editDuration),
        changeoverMinutes: editChangeover,
        maxFixedPerHour: editMaxFixed,
      });
      if (!res.ok) {
        setEditError(res.error || t('errors:BAD_REQUEST'));
        return;
      }
      notify.success(t('admin:roomsHours.updated', { name: trimmed }));
      setEditTarget(null);
    } finally {
      setSavingEdit(false);
    }
  };

  const handleMove = async (index: number, delta: -1 | 1) => {
    const targetIdx = index + delta;
    if (targetIdx < 0 || targetIdx >= studio.rooms.length) return;
    const nextIds = studio.rooms.map((r) => r.id);
    const [moved] = nextIds.splice(index, 1);
    nextIds.splice(targetIdx, 0, moved);
    setRoomActionError(null);
    setBusyRoomId(moved);
    try {
      const res = await studio.reorderRooms(nextIds);
      if (!res.ok) {
        const msg = res.error || t('errors:CONFLICT');
        setRoomActionError(msg);
        notify.error(msg);
        return;
      }
      notify.success(t('admin:roomsHours.reordered'));
    } finally {
      setBusyRoomId(null);
    }
  };

  const handleArchive = async (room: StudioRoom) => {
    setRoomActionError(null);
    setBusyRoomId(room.id);
    try {
      const res = await studio.archiveRoom(room.id);
      if (!res.ok) {
        const msg = res.error || t('errors:ROOM_HAS_ACTIVE_SESSIONS');
        setRoomActionError(msg);
        notify.error(msg);
        return;
      }
      notify.success(t('admin:roomsHours.archived', { name: room.name }));
    } finally {
      setBusyRoomId(null);
    }
  };

  const handleRestore = async (room: StudioRoom) => {
    setRoomActionError(null);
    setBusyRoomId(room.id);
    try {
      const res = await studio.restoreRoom(room.id);
      if (!res.ok) {
        const msg = res.error || t('errors:CONFLICT');
        setRoomActionError(msg);
        notify.error(msg);
        return;
      }
      notify.success(t('admin:roomsHours.restored', { name: room.name }));
    } finally {
      setBusyRoomId(null);
    }
  };

  const handleDelete = async (room: StudioRoom) => {
    setRoomActionError(null);
    setBusyRoomId(room.id);
    try {
      const res = await studio.deleteRoom(room.id);
      if (!res.ok) {
        const msg = res.error || t('errors:ROOM_HAS_HISTORICAL_SESSIONS');
        setRoomActionError(msg);
        notify.error(msg);
        return;
      }
      notify.success(t('admin:roomsHours.deleted', { name: room.name }));
    } finally {
      setBusyRoomId(null);
    }
  };

  const themesRoom = studio.rooms.find((r) => r.id === themesRoomId);

  return (
    <div className="admin-panel-stack">
      <section className="card admin-card" aria-labelledby="hours-heading">
        <div className="cardhead">
          <div>
            <h2 id="hours-heading">{t('admin:roomsHours.hoursTitle')}</h2>
            <div className="sub">{t('admin:roomsHours.hoursSubtitle')}</div>
          </div>
        </div>
        <div className="admin-card-body">
          {hoursError ? <InlineAlert variant="error">{hoursError}</InlineAlert> : null}
          <form onSubmit={(e) => void handleSaveHours(e)} noValidate className="auth-form">
            <div className="hours-grid">
              <div className="auth-field">
                <label htmlFor="admin-studio-name" className="auth-label">
                  {t('admin:roomsHours.studioNameLabel')}
                </label>
                <Input
                  id="admin-studio-name"
                  value={studioName}
                  onChange={(e) => setStudioName(e.target.value)}
                />
              </div>

              <div className="auth-field">
                <label htmlFor="admin-open-time" className="auth-label">
                  {t('admin:roomsHours.openTimeLabel')}
                </label>
                <input
                  id="admin-open-time"
                  type="time"
                  step={300}
                  className="native-select"
                  value={openTime}
                  onChange={(e) => setOpenTime(e.target.value)}
                />
              </div>

              <div className="auth-field">
                <label htmlFor="admin-close-time" className="auth-label">
                  {t('admin:roomsHours.closeTimeLabel')}
                </label>
                <input
                  id="admin-close-time"
                  type="time"
                  step={300}
                  className="native-select"
                  value={closeTime}
                  onChange={(e) => setCloseTime(e.target.value)}
                />
              </div>

              <div className="auth-field">
                <label htmlFor="admin-arrival-window" className="auth-label">
                  {t('admin:roomsHours.arrivalWindowLabel')}
                </label>
                <input
                  id="admin-arrival-window"
                  type="number"
                  min={0}
                  max={30}
                  className="native-select"
                  value={arrivalWindowMinutes}
                  onChange={(e) => setArrivalWindowMinutes(Number(e.target.value))}
                />
              </div>

              <div className="auth-field">
                <label htmlFor="admin-call-timeout" className="auth-label">
                  {t('admin:roomsHours.callTimeoutLabel')}
                </label>
                <input
                  id="admin-call-timeout"
                  type="number"
                  min={1}
                  max={15}
                  className="native-select"
                  value={callTimeoutMinutes}
                  onChange={(e) => setCallTimeoutMinutes(Number(e.target.value))}
                />
              </div>
            </div>

            <div>
              <Button
                type="primary"
                htmlType="submit"
                className="touch-btn"
                disabled={savingHours}
                aria-busy={savingHours}
                loading={savingHours ? { delay: 150 } : false}
              >
                {t('admin:roomsHours.saveHours')}
              </Button>
            </div>
          </form>
        </div>
      </section>

      <section className="card admin-card" aria-labelledby="rooms-heading">
        <div className="cardhead">
          <div>
            <h2 id="rooms-heading">{t('admin:roomsHours.roomsTitle')}</h2>
            <div className="sub">{t('admin:roomsHours.roomsSubtitle')}</div>
          </div>
          <Button
            type="primary"
            className="compact-header-btn"
            data-testid="open-add-room-modal-btn"
            onClick={openAddModal}
          >
            + {t('admin:actions.addRoom')}
          </Button>
        </div>
        <div className="admin-card-body">
          {roomActionError ? <InlineAlert variant="error">{roomActionError}</InlineAlert> : null}

          {studio.rooms.length === 0 ? (
            <p className="empty-inline-note">{t('admin:roomsHours.emptyRooms')}</p>
          ) : (
            <ul className="flat-room-admin-list">
              {studio.rooms.map((room, index) => (
                <li
                  key={room.id}
                  data-testid={`room-row-${room.id}`}
                  className={`flat-room-admin-item ${room.active ? '' : 'is-archived'}`}
                >
                  <div className="flat-room-admin-info">
                    <div className="flat-room-admin-title-row">
                      <strong>{room.name}</strong>
                      <span
                        className={`status-pill ${
                          room.active ? 'status-pill--active' : 'status-pill--archived'
                        }`}
                      >
                        <span aria-hidden="true">{room.active ? '●' : '◌'}</span>{' '}
                        {room.active
                          ? t('admin:roomsHours.statusActive')
                          : t('admin:roomsHours.statusArchived')}
                      </span>
                      <span className="meta-pill">
                        {room.fixedDuration === false
                          ? t('admin:roomsHours.flexibleValue', {
                              min: room.sessionMinMinutes,
                              max: room.defaultDurationMinutes,
                            })
                          : t('admin:roomsHours.durationValue', {
                              minutes: room.defaultDurationMinutes,
                            })}
                      </span>
                      <span className="meta-pill">
                        {t('admin:roomsHours.changeoverValue', {
                          minutes: room.changeoverMinutes ?? 2,
                        })}
                      </span>
                      <span className="meta-pill">
                        {t('admin:roomsHours.maxFixedValue', {
                          count: room.maxFixedPerHour ?? 2,
                        })}
                      </span>
                      {!room.themes?.length && room.backdropTheme ? (
                        <span className="meta-pill">{room.backdropTheme}</span>
                      ) : null}
                    </div>
                    {room.description ? (
                      <p className="flat-room-admin-desc">{room.description}</p>
                    ) : null}
                    <ThemeStrip themes={room.themes} />
                  </div>

                  <div className="flat-room-admin-actions">
                    <Button
                      className="touch-btn-sm"
                      aria-label={`${t('common:actions.moveUp')} ${room.name}`}
                      disabled={busyRoomId === room.id || index === 0}
                      onClick={() => void handleMove(index, -1)}
                    >
                      ↑
                    </Button>
                    <Button
                      className="touch-btn-sm"
                      aria-label={`${t('common:actions.moveDown')} ${room.name}`}
                      disabled={busyRoomId === room.id || index === studio.rooms.length - 1}
                      onClick={() => void handleMove(index, 1)}
                    >
                      ↓
                    </Button>
                    <Button
                      className="touch-btn-sm"
                      disabled={busyRoomId === room.id}
                      onClick={() => setThemesRoomId(room.id)}
                    >
                      {t('admin:themes.manage')}
                    </Button>
                    <Button
                      className="touch-btn-sm"
                      disabled={busyRoomId === room.id}
                      onClick={() => openEdit(room)}
                    >
                      {t('common:actions.edit')}
                    </Button>

                    {room.active ? (
                      <Popconfirm
                        title={t('admin:roomsHours.archiveConfirmTitle', { name: room.name })}
                        description={t('admin:roomsHours.archiveConfirmDesc')}
                        okText={t('common:actions.confirm')}
                        cancelText={t('common:actions.cancel')}
                        onConfirm={() => void handleArchive(room)}
                      >
                        <Button className="touch-btn-sm" disabled={busyRoomId === room.id}>
                          {t('common:actions.archive')}
                        </Button>
                      </Popconfirm>
                    ) : (
                      <Button
                        type="primary"
                        ghost
                        className="touch-btn-sm"
                        disabled={busyRoomId === room.id}
                        onClick={() => void handleRestore(room)}
                      >
                        {t('common:actions.restore')}
                      </Button>
                    )}

                    <Popconfirm
                      title={t('admin:roomsHours.deleteConfirmTitle', { name: room.name })}
                      description={t('admin:roomsHours.deleteConfirmDesc')}
                      okText={t('common:actions.confirm')}
                      cancelText={t('common:actions.cancel')}
                      okButtonProps={{ danger: true }}
                      onConfirm={() => void handleDelete(room)}
                    >
                      <Button className="touch-btn-sm" danger disabled={busyRoomId === room.id}>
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

      {themesRoom ? (
        <RoomThemesModal room={themesRoom} onClose={() => setThemesRoomId(null)} />
      ) : null}

      <Modal
        open={addModalOpen}
        centered
        title={t('admin:roomsHours.addRoomTitle')}
        okText={t('admin:actions.addRoom')}
        cancelText={t('common:actions.cancel')}
        confirmLoading={creatingRoom}
        onOk={() => void handleCreateRoom()}
        onCancel={() => {
          setAddModalOpen(false);
          setRoomFormError(null);
        }}
      >
        {roomFormError ? <InlineAlert variant="error">{roomFormError}</InlineAlert> : null}
        <form onSubmit={(e) => void handleCreateRoom(e)} noValidate className="auth-form">
          <div className="auth-field">
            <label htmlFor="room-name-input" className="auth-label">
              {t('admin:roomsHours.nameLabel')}
            </label>
            <Input
              id="room-name-input"
              value={roomName}
              placeholder={t('admin:roomsHours.namePlaceholder')}
              onChange={(e) => setRoomName(e.target.value)}
            />
          </div>

          <div className="auth-field">
            <label htmlFor="room-backdrop-input" className="auth-label">
              {t('admin:roomsHours.backdropLabel')}
            </label>
            <Input
              id="room-backdrop-input"
              value={roomBackdrop}
              placeholder={t('admin:roomsHours.backdropPlaceholder')}
              onChange={(e) => setRoomBackdrop(e.target.value)}
            />
          </div>

          <div className="auth-field">
            <label htmlFor="room-desc-input" className="auth-label">
              {t('admin:roomsHours.descriptionLabel')}
            </label>
            <Input
              id="room-desc-input"
              value={roomDesc}
              placeholder={t('admin:roomsHours.descriptionPlaceholder')}
              onChange={(e) => setRoomDesc(e.target.value)}
            />
          </div>

          <RoomDurationField
            id="room-duration"
            value={roomDuration}
            onChange={setRoomDuration}
          />

          <div className="task-form-two-col">
            <div className="auth-field">
              <label htmlFor="room-changeover-input" className="auth-label">
                {t('admin:roomsHours.changeoverLabel')}
              </label>
              <input
                id="room-changeover-input"
                type="number"
                min={0}
                max={30}
                className="native-select"
                value={roomChangeover}
                onChange={(e) => setRoomChangeover(Number(e.target.value))}
              />
            </div>
            <div className="auth-field">
              <label htmlFor="room-max-fixed-input" className="auth-label">
                {t('admin:roomsHours.maxFixedLabel')}
              </label>
              <input
                id="room-max-fixed-input"
                type="number"
                min={0}
                max={12}
                className="native-select"
                value={roomMaxFixed}
                onChange={(e) => setRoomMaxFixed(Number(e.target.value))}
              />
            </div>
          </div>
        </form>
      </Modal>

      <Modal
        open={!!editTarget}
        centered
        title={t('admin:roomsHours.editRoomTitle')}
        okText={t('common:actions.save')}
        cancelText={t('common:actions.cancel')}
        confirmLoading={savingEdit}
        onOk={() => void handleSaveEdit()}
        onCancel={() => {
          setEditTarget(null);
          setEditError(null);
        }}
      >
        {editError ? <InlineAlert variant="error">{editError}</InlineAlert> : null}
        <div className="auth-form">
          <div className="auth-field">
            <label htmlFor="edit-room-name" className="auth-label">
              {t('admin:roomsHours.nameLabel')}
            </label>
            <Input
              id="edit-room-name"
              value={editName}
              onChange={(e) => setEditName(e.target.value)}
            />
          </div>
          <div className="auth-field">
            <label htmlFor="edit-room-desc" className="auth-label">
              {t('admin:roomsHours.descriptionLabel')}
            </label>
            <Input
              id="edit-room-desc"
              value={editDesc}
              onChange={(e) => setEditDesc(e.target.value)}
            />
          </div>
          <RoomDurationField
            id="edit-room-duration"
            value={editDuration}
            onChange={setEditDuration}
          />

          <div className="task-form-two-col">
            <div className="auth-field">
              <label htmlFor="edit-room-changeover" className="auth-label">
                {t('admin:roomsHours.changeoverLabel')}
              </label>
              <input
                id="edit-room-changeover"
                type="number"
                min={0}
                max={30}
                className="native-select"
                value={editChangeover}
                onChange={(e) => setEditChangeover(Number(e.target.value))}
              />
            </div>
            <div className="auth-field">
              <label htmlFor="edit-room-max-fixed" className="auth-label">
                {t('admin:roomsHours.maxFixedLabel')}
              </label>
              <input
                id="edit-room-max-fixed"
                type="number"
                min={0}
                max={12}
                className="native-select"
                value={editMaxFixed}
                onChange={(e) => setEditMaxFixed(Number(e.target.value))}
              />
            </div>
          </div>
        </div>
      </Modal>
    </div>
  );
}
