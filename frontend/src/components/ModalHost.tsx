'use client';

import { useQueue } from '@/context/QueueContext';
import { BookingModal } from './modals/BookingModal';
import { ChangePasswordModal } from './modals/ChangePasswordModal';
import { ManagerRoomsModal } from './modals/ManagerRoomsModal';
import { ManagerStorageModal } from './modals/ManagerStorageModal';
import { MoveRoundModal } from './modals/MoveRoundModal';
import { QRModal } from './modals/QRModal';
import { RoundModal } from './modals/RoundModal';
import { RoundReminderModal } from './modals/RoundReminderModal';
import { ShiftModal } from './modals/ShiftModal';
import { TeamModal } from './modals/TeamModal';

/** Hosts the active modal dialog cleanly. */
export function ModalHost() {
  const { modal: m } = useQueue();
  if (!m) return null;
  switch (m.type) {
    case 'booking':
      return <BookingModal key={`b${m.idx}-${m.time}`} idx={m.idx} time={m.time} />;
    case 'round':
      return <RoundModal key={`r${m.idx}-${m.time}`} idx={m.idx} time={m.time} />;
    case 'qr':
      return <QRModal key={`q${m.number}`} number={m.number} name={m.name} time={m.time} />;
    case 'changeTime':
      return <MoveRoundModal key={`c${m.idx}-${m.time}`} idx={m.idx} time={m.time} manager={false} />;
    case 'override':
      return <MoveRoundModal key={`o${m.idx}-${m.time}`} idx={m.idx} time={m.time} manager />;
    case 'roundReminder':
      return <RoundReminderModal key={`n${m.number}`} number={m.number} />;
    case 'shift':
      return <ShiftModal />;
    case 'changePassword':
      return <ChangePasswordModal />;
    case 'team':
      return <TeamModal />;
    case 'managerRooms':
      return <ManagerRoomsModal />;
    case 'managerStorage':
      return <ManagerStorageModal />;
  }
}
