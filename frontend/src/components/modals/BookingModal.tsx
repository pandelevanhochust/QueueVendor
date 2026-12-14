'use client';

import { Button, Form, Input, Select } from 'antd';
import { useState } from 'react';
import { Frame } from '../Frame';
import { useQueue } from '@/context/QueueContext';
import { roomStartAvailable, roomsOf } from '@/lib/queue';
import { TIMES, nowHHmm, timeMinutes } from '@/lib/time';
import type { QueueOption } from '@/lib/types';

/** Start times offered: still in the future, on the chosen grid, and free in the room. */
function freeTimes(options: QueueOption[], room: string, spacing: number, requested: string, current: string): string[] {
  const free = TIMES.filter((t) => t >= current && timeMinutes(t) % spacing === 0 && roomStartAvailable(options, room, t));
  if (
    TIMES.includes(requested) &&
    timeMinutes(requested) % spacing === 0 &&
    roomStartAvailable(options, room, requested) &&
    !free.includes(requested)
  ) {
    free.push(requested);
  }
  return free.sort((a, b) => timeMinutes(a) - timeMinutes(b));
}

export function BookingModal({ idx, time }: { idx: number; time: string }) {
  const q = useQueue();
  const { options } = q;
  const [current] = useState(nowHHmm);
  const [room, setRoom] = useState(options[idx].room);
  const [optIdx, setOptIdx] = useState(idx);
  const [spacing, setSpacing] = useState(5);
  const [rounds, setRounds] = useState(1);
  const [name, setName] = useState('');
  const [busy, setBusy] = useState(false);

  const pick = (r: string, sp: number, prev: string | null) => {
    const free = freeTimes(options, r, sp, time, current);
    if (free.includes(time)) return time;
    return prev && free.includes(prev) ? prev : (free[0] ?? '');
  };
  const [start, setStart] = useState(() => pick(options[idx].room, 5, null));

  const free = freeTimes(options, room, spacing, time, current);
  const effStart = free.includes(start) ? start : (free[0] ?? '');

  let max = 0;
  if (effStart) {
    for (let i = TIMES.indexOf(effStart); i < TIMES.length; i += 2) {
      if (!roomStartAvailable(options, room, TIMES[i])) break;
      max++;
    }
  }
  const effRounds = Math.max(1, Math.min(rounds, max || 1));
  const optionsInRoom = options.map((o, i) => ({ o, i })).filter((x) => x.o.room === room);
  const chosen = options[optIdx];

  const changeRoom = (r: string) => {
    setRoom(r);
    setOptIdx(options.findIndex((o) => o.room === r));
    setStart(pick(r, spacing, effStart));
  };
  const changeSpacing = (sp: number) => {
    setSpacing(sp);
    setStart(pick(room, sp, effStart));
  };
  const submit = async () => {
    if (!effStart) {
      q.toast('Không còn khung giờ nào trống');
      return;
    }
    if (busy) return;
    setBusy(true);
    await q.createBooking({ idx: optIdx, time: effStart, rounds: effRounds, name });
    setBusy(false);
  };

  return (
    <Frame title="Đón khách" subtitle={`${chosen.room} · Lựa chọn ${chosen.label} · ${effStart} trở đi`} onClose={q.closeModal}>
      <Form layout="vertical" requiredMark={false}>
        <div className="formrow">
          <Form.Item label="Phòng">
            <Select value={room} onChange={changeRoom} options={roomsOf(options).map((r) => ({ value: r, label: r }))} />
          </Form.Item>
          <Form.Item label="Lựa chọn">
            <Select value={optIdx} onChange={setOptIdx} options={optionsInRoom.map(({ o, i }) => ({ value: i, label: `Lựa chọn ${o.label}` }))} />
          </Form.Item>
        </div>
        <div className="formrow">
          <Form.Item label="Giờ bắt đầu · GMT+7">
            <Select
              value={effStart || undefined}
              onChange={setStart}
              placeholder="Không còn khung giờ sắp tới"
              options={free.map((t) => ({ value: t, label: t }))}
            />
          </Form.Item>
          <Form.Item label="Số lượt">
            <Select
              value={effRounds}
              onChange={setRounds}
              options={Array.from({ length: max }, (_, i) => ({ value: i + 1, label: String(i + 1) }))}
            />
          </Form.Item>
        </div>
        <Form.Item label="Khoảng cách giờ bắt đầu">
          <Select
            value={spacing}
            onChange={changeSpacing}
            options={[{ value: 5, label: 'Mỗi 5 phút' }, { value: 10, label: 'Mỗi 10 phút' }]}
          />
        </Form.Item>
        <Form.Item label={<>Tên khách <span style={{ color: '#a6afa7' }}>· không bắt buộc</span></>}>
          <Input value={name} onChange={(e) => setName(e.target.value)} placeholder="Tên để gọi khách" onPressEnter={() => void submit()} />
        </Form.Item>
        <Button type="primary" block loading={busy} onClick={() => void submit()}>Tạo lượt & hiển thị mã QR</Button>
      </Form>
    </Frame>
  );
}
