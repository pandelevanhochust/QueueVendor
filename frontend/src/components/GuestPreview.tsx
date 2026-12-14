'use client';

import { useQueue } from '@/context/QueueContext';
import { GuestCard } from './GuestCard';
import { GuestFlow } from './GuestFlow';

/** Staff-side preview of what a guest sees (no token, so nothing is sent to the server). */
export function GuestPreview() {
  const { options, activeGuest, commit, toast } = useQueue();
  return (
    <div>
      <div className="heading">
        <div>
          <h1>Đón khách</h1>
          <p>Quét mã QR của nhân viên hoặc trải nghiệm quy trình dành cho khách tại đây.</p>
        </div>
        <div className="date">Liên kết riêng cho khách · không cần đăng nhập</div>
      </div>
      <GuestCard>
        <GuestFlow
          options={options}
          guest={activeGuest}
          token={null}
          toast={toast}
          startStep={1}
          onGuestChange={(patch) => commit({ activeGuest: { ...activeGuest, ...patch } })}
        />
      </GuestCard>
    </div>
  );
}
