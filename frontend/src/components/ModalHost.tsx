'use client';

import { useQueue } from '@/context/QueueContext';
import { BookingModal } from './modals/BookingModal';
import { ManagerAccessModal } from './modals/ManagerAccessModal';
import { ManagerRoomsModal } from './modals/ManagerRoomsModal';
import { ManagerStaffModal } from './modals/ManagerStaffModal';
import { ManagerStorageModal } from './modals/ManagerStorageModal';
import { MoveRoundModal } from './modals/MoveRoundModal';
import { QRModal } from './modals/QRModal';
import { RoundModal } from './modals/RoundModal';
import { RoundReminderModal } from './modals/RoundReminderModal';
import { ShiftModal } from './modals/ShiftModal';

/** Only one popup at a time, exactly like the original page. */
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
    case 'managerAccess':
      return <ManagerAccessModal />;
    case 'managerRooms':
      return <ManagerRoomsModal />;
    case 'managerStorage':
      return <ManagerStorageModal />;
    case 'managerStaff':
      return <ManagerStaffModal />;
  }
}
