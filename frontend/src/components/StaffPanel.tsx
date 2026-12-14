'use client';

import { Button, Tag } from 'antd';
import { useEffect, useState } from 'react';
import { useQueue } from '@/context/QueueContext';
import { roomStartAvailable, roomsOf } from '@/lib/queue';
import { TIMES, todayLabel } from '@/lib/time';

export function StaffPanel() {
  const [date, setDate] = useState('');
  useEffect(() => setDate(todayLabel()), []);
  return (
    <div>
      <div className="heading">
        <div>
          <h1>Quản lý phòng</h1>
          <p>Theo dõi phòng và đón vị khách tiếp theo.</p>
        </div>
        <div className="date">✳　{date}</div>
      </div>
      <div className="content">
        <div>
          <RoomsCard />
          <TimelineCard />
        </div>
        <div className="sidecol">
          <ShiftCard />
          <CleaningCard />
          <QuickActions />
        </div>
      </div>
    </div>
  );
}

function RoomsCard() {
  const { options, openModal } = useQueue();
  return (
    <section className="card">
      <div className="cardhead">
        <div>
          <h2>Phòng & lựa chọn</h2>
          <div className="sub">Chọn khung giờ để đón khách.</div>
        </div>
        <Button size="small" type="primary" onClick={() => openModal({ type: 'booking', idx: 0, time: '10:40' })}>＋ Thêm khách</Button>
      </div>
      <div className="roomlist">
        {roomsOf(options).map((room) => {
          const arr = options.map((o, i) => ({ o, i })).filter((x) => x.o.room === room);
          const rounds = arr.flatMap((x) => Object.values(x.o.slots));
          const busy = rounds.some((r) => r.status === 'on air');
          const waitingAll = rounds.filter((r) => r.status === 'waiting').length;
          return (
            <div className="room" key={room}>
              <div className="roomtop">
                <div>
                  <span className="roomname">{room}</span>
                  <span className="roommeta">{arr.length} lựa chọn · mỗi lượt 10 phút</span>
                </div>
                <span className="roomstate">{busy ? 'Đang có khách' : waitingAll ? `${waitingAll} lượt đang chờ` : 'Còn trống'}</span>
              </div>
              <div className="options">
                {arr.map(({ o, i }) => {
                  const waiting = Object.values(o.slots).filter((r) => r.status === 'waiting').length;
                  return (
                    <div key={i} className={`option ${busy ? 'busy' : ''}`} onClick={() => openModal({ type: 'booking', idx: i, time: '10:40' })}>
                      <span>Lựa chọn {o.label}</span>
                      <span className="state">{busy ? 'Đang có khách' : waiting ? `${waiting} đang chờ` : 'Còn trống'}</span>
                    </div>
                  );
                })}
              </div>
            </div>
          );
        })}
      </div>
    </section>
  );
}

function TimelineCard() {
  const { options, openModal, toast } = useQueue();
  return (
    <section className="card timelinewrap">
      <div className="cardhead">
        <div>
          <h2>Lượt hôm nay</h2>
          <div className="sub">Mỗi lượt kéo dài 10 phút.</div>
        </div>
        <Button size="small" onClick={() => toast('Đang hiển thị hôm nay · GMT+7')}>Hôm nay⌄</Button>
      </div>
      <div className="timeline">
        <div className="timehead">
          <span>Phòng / lựa chọn</span>
          {TIMES.map((t) => <span key={t}>{t}</span>)}
        </div>
        {options.map((o, idx) => {
          const cells: React.ReactNode[] = [];
          for (let i = 0; i < TIMES.length; i++) {
            const t = TIMES[i];
            const r = o.slots[t];
            if (r) {
              const cls = r.status === 'done' ? 'done' : r.status === 'on air' ? 'current occupied' : 'occupied';
              const span = i < TIMES.length - 1;
              cells.push(
                <div key={t} className={`slot ${cls}`} style={span ? { gridColumn: 'span 2' } : undefined} onClick={() => openModal({ type: 'round', idx, time: t })}>
                  #{r.number}
                </div>,
              );
              if (span) i++; // the next 5-minute cell is covered by this round
            } else if (!roomStartAvailable(options, o.room, t)) {
              cells.push(<div key={t} className="slot unavailable" aria-disabled="true">+</div>);
            } else {
              cells.push(<div key={t} className="slot" onClick={() => openModal({ type: 'booking', idx, time: t })}>+</div>);
            }
          }
          return (
            <div className="timeRow" key={idx}>
              <span className="timeRoom">{o.room} · {o.label}</span>
              {cells}
            </div>
          );
        })}
      </div>
    </section>
  );
}

function ShiftCard() {
  const { checkedIn, openModal } = useQueue();
  return (
    <section className="card">
      <div className="cardhead">
        <div>
          <h2>Đang trong ca</h2>
          <div className="sub">Chấm công trực tiếp · GMT+7</div>
        </div>
        <Button size="small" onClick={() => openModal({ type: 'shift' })}>＋ Ca làm</Button>
      </div>
      <div className="shiftbody">
        {checkedIn.map((n, i) => (
          <div className="shiftrow" key={n}>
            <div className="person">
              <div className="miniav">{n.split(' ').map((x) => x[0]).join('')}</div>
              <div>
                <b>{n}</b>
                <small>Đã vào ca · {i ? '10:10' : '08:30'} SA</small>
              </div>
            </div>
            <Tag color="green" variant="filled" style={{ margin: 0 }}>Đang trong ca</Tag>
          </div>
        ))}
        <div className="divider">
          <div className="cleanhint">
            <span>◷</span>
            <span>Đang có nhân viên trực<br /><b>{checkedIn.length} nhân viên đang làm việc</b></span>
          </div>
        </div>
      </div>
    </section>
  );
}

function CleaningCard() {
  const { setCleaning } = useQueue();
  return (
    <section className="card">
      <div className="cardhead">
        <div>
          <h2>Lịch nhắc dọn dẹp</h2>
          <div className="sub">Một lần mỗi ngày, sau đó cứ 4 giờ một lần.</div>
        </div>
        <Button size="small" onClick={() => setCleaning(true)}>Nhắc ngay</Button>
      </div>
      <div className="shiftbody">
        <div className="cleanhint">
          <span>✿</span>
          <span>Lần nhắc tiếp theo lúc <b>12:30 CH</b><br />Nếu bỏ qua, sẽ nhắc lại sau 20 phút.</span>
        </div>
      </div>
    </section>
  );
}

function QuickActions() {
  const { openModal, setView } = useQueue();
  return (
    <section className="card">
      <div className="cardhead">
        <div>
          <h2>Thao tác nhanh</h2>
          <div className="sub">Công cụ trong ca</div>
        </div>
      </div>
      <div className="shiftbody" style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
        <Button size="small" onClick={() => openModal({ type: 'shift' })}>Vào ca / tan ca</Button>
        <Button size="small" onClick={() => setView('guest')}>Mã QR khách hàng</Button>
      </div>
    </section>
  );
}
