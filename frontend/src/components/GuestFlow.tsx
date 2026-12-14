'use client';

import { Button, Input, Select } from 'antd';
import { useEffect, useRef, useState } from 'react';
import { api } from '@/lib/api';
import { useNow } from '@/lib/hooks';
import { guestLocation, guestWaitMs, isGuestTurn } from '@/lib/queue';
import { mmss } from '@/lib/time';
import type { ActiveGuest, GuestProfile, QueueOption, Rating } from '@/lib/types';

interface Props {
  options: QueueOption[];
  guest: ActiveGuest;
  onGuestChange: (patch: Partial<ActiveGuest>) => void;
  /** Present when opened from a real QR link; absent in the staff "preview". */
  token: string | null;
  toast: (text: string) => void;
  /** 4 = go straight to the status screen (QR link), 1 = start with the welcome questions. */
  startStep: 1 | 4;
}

interface Answers {
  name: string;
  first: boolean | null;
  source: string;
  social: string;
}
const EMPTY: Answers = { name: '', first: null, source: '', social: '' };
const SOURCES = ['Mạng xã hội', 'Bạn bè giới thiệu', 'Đi ngang qua', 'Khác'];
const SOCIALS = ['Facebook', 'Threads', 'TikTok', 'Instagram'];
const RATINGS: { value: Rating; emoji: string; label: string }[] = [
  { value: 'sad', emoji: '😞', label: 'Không hài lòng' },
  { value: 'neutral', emoji: '😐', label: 'Ổn thôi' },
  { value: 'happy', emoji: '😁', label: 'Mình sẽ quay lại nha' },
];

export function GuestFlow({ options, guest, onGuestChange, token, toast, startStep }: Props) {
  const [step, setStep] = useState<1 | 2 | 3 | 4 | 5>(startStep);
  const [a, setA] = useState<Answers>(EMPTY);
  const [nameInput, setNameInput] = useState('');
  const [feedback, setFeedback] = useState('');
  const [sourceSaved, setSourceSaved] = useState(false);
  const answers = useRef(a);
  answers.current = a;
  const profileSaved = useRef(false);
  const profileSaving = useRef(false);
  const now = useNow(step === 4 ? 1000 : null);

  // Once per QR visit: adopt the profile the server already has, or store what we know so far.
  useEffect(() => {
    if (step !== 4 || !token || profileSaved.current || profileSaving.current) return;
    if (guest.profile) {
      const p = guest.profile;
      setA((cur) => ({ name: p.name || cur.name, first: p.firstVisit ?? null, source: p.source || '', social: p.social || '' }));
      profileSaved.current = true;
      return;
    }
    profileSaving.current = true;
    const cur = answers.current;
    api(`/api/guest/${encodeURIComponent(token)}/profile`, {
      body: { profile: { name: cur.name || guest.name || '', firstVisit: cur.first, source: cur.source || '', social: cur.social || '' } },
    })
      .then((r) => {
        if (r.ok) profileSaved.current = true;
      })
      .catch(() => {})
      .finally(() => {
        profileSaving.current = false;
      });
  }, [step, token, guest.profile, guest.name]);

  const saveSource = async (source: string) => {
    if (!token || !source) return;
    const profile: GuestProfile = { name: a.name || guest.name || '', firstVisit: a.first, source, social: a.social || '' };
    try {
      const r = await api(`/api/guest/${encodeURIComponent(token)}/profile`, { body: { profile } });
      if (!r.ok) throw new Error();
      onGuestChange({ profile });
      profileSaved.current = true;
      setSourceSaved(true);
    } catch {
      toast('Không lưu được thông tin. Vui lòng thử lại.');
    }
  };

  const submitRating = async (rating: Rating) => {
    if (!token) {
      toast('Chỉ gửi được đánh giá khi mở liên kết khách từ mã QR.');
      return;
    }
    try {
      const r = await api(`/api/guest/${encodeURIComponent(token)}/rating`, { body: { rating } });
      if (!r.ok) throw new Error();
      onGuestChange({ rating });
    } catch {
      toast('Không gửi được đánh giá. Hãy mở liên kết khách qua máy chủ của ứng dụng và thử lại.');
    }
  };

  const submitFeedback = async (skip: boolean) => {
    if (!token) return;
    const text = skip ? '' : feedback;
    try {
      const r = await api(`/api/guest/${encodeURIComponent(token)}/feedback`, { body: { feedback: text } });
      if (!r.ok) throw new Error();
      onGuestChange({ feedback: text, feedbackSubmitted: true });
    } catch {
      toast('Không gửi được góp ý. Vui lòng thử lại.');
    }
  };

  const restart = () => {
    setStep(1);
    setA(EMPTY);
    setNameInput('');
  };

  const head = (
    <>
      <div className="guestlogo">❋ Favori Foto</div>
      {step !== 4 && <div className="progress">Lời chào nhỏ · bước {step === 5 ? 3 : step}/3</div>}
    </>
  );

  if (step === 1)
    return (
      <>
        {head}
        <h3>Chào mừng bạn 🌿</h3>
        <p>Chúng tôi nên gọi bạn là gì khi phòng sẵn sàng?</p>
        <div style={{ maxWidth: 290, margin: '14px auto' }}>
          <Input value={nameInput} onChange={(e) => setNameInput(e.target.value)} placeholder="Tên của bạn (không bắt buộc)" />
        </div>
        <div className="choices">
          <Button type="primary" onClick={() => { setA((c) => ({ ...c, name: nameInput })); setStep(2); }}>Tiếp tục</Button>
          <Button onClick={() => { setA((c) => ({ ...c, name: '' })); setStep(2); }}>Bỏ qua</Button>
        </div>
      </>
    );

  if (step === 2)
    return (
      <>
        {head}
        <h3>Đây có phải lần đầu bạn đến đây không?</h3>
        <p>Chúng tôi muốn biết thêm một chút về chuyến ghé thăm của bạn.</p>
        <div className="choices">
          <Button onClick={() => { setA((c) => ({ ...c, first: true })); setStep(3); }}>Đúng, lần đầu tiên</Button>
          <Button onClick={() => { setA((c) => ({ ...c, first: false })); setStep(4); }}>Không, tôi đã từng đến</Button>
        </div>
      </>
    );

  if (step === 3)
    return (
      <>
        {head}
        <h3>Bạn biết đến chúng tôi qua đâu?</h3>
        <p>Hãy chọn câu trả lời phù hợp.</p>
        <div className="choices">
          <Button onClick={() => { setA((c) => ({ ...c, source: 'Mạng xã hội' })); setStep(5); }}>Mạng xã hội</Button>
          <Button onClick={() => { setA((c) => ({ ...c, source: 'Đi ngang qua' })); setStep(4); }}>Đi ngang qua</Button>
          <Button onClick={() => { setA((c) => ({ ...c, source: 'Bạn bè giới thiệu' })); setStep(4); }}>Được giới thiệu</Button>
        </div>
      </>
    );

  if (step === 5)
    return (
      <>
        {head}
        <h3>Bạn biết đến chúng tôi qua mạng xã hội nào?</h3>
        <p>Chúng tôi muốn gửi lời cảm ơn đến bạn!</p>
        <div className="choices">
          {SOCIALS.map((s) => (
            <Button key={s} onClick={() => { setA((c) => ({ ...c, social: s })); setStep(4); }}>{s}</Button>
          ))}
        </div>
      </>
    );

  // ---- step 4: where is my turn? ----------------------------------------------------------------------
  const { round } = guestLocation(options, guest);
  const underway = round?.status === 'on air';
  const finished = round?.status === 'done';
  const ready = isGuestTurn(options, guest, now);
  const sourceValue = guest.profile?.source || undefined;

  let box: React.ReactNode;
  if (finished) {
    if (guest.rating) {
      box =
        guest.rating === 'sad' && !guest.feedbackSubmitted ? (
          <div className="guest-feedback">
            <h2>Bọn mình có thể cải thiện điều gì?</h2>
            <Input.TextArea
              value={feedback || guest.feedback || ''}
              onChange={(e) => setFeedback(e.target.value)}
              maxLength={1000}
              rows={5}
              placeholder="Chia sẻ ngắn với chúng tớ nhé…"
            />
            <div className="feedback-actions">
              <Button onClick={() => void submitFeedback(true)}>Bỏ qua</Button>
              <Button type="primary" onClick={() => void submitFeedback(false)}>Gửi</Button>
            </div>
          </div>
        ) : (
          <div className="guest-thankyou">
            <h2>Cảm ơn bạn!</h2>
            <p>Hẹn gặp lại bạn nha 💚</p>
          </div>
        );
    } else {
      box = (
        <div className="guest-rating">
          <h2>Bạn hài lòng chứ?</h2>
          <p>Đánh giá chúng tớ:</p>
          <div className="rating-options">
            {RATINGS.map((r) => (
              <button key={r.value} className="rating-choice" onClick={() => void submitRating(r.value)}>
                <span className="rating-emoji">{r.emoji}</span>
                <span>{r.label}</span>
              </button>
            ))}
          </div>
        </div>
      );
    }
  } else if (underway) {
    box = (
      <>
        <div className="guest-number">Lượt của bạn là số {guest.number}</div>
        <div className="gueststatus">Đến lượt bạn rồi đó! Chụp vui nhé!</div>
      </>
    );
  } else {
    box = (
      <>
        {ready && <div className="yourturn">Đến lượt bạn!<br />Mời vào!</div>}
        <b>Số thứ tự của bạn là #{guest.number}.</b>
        <br />
        {ready ? 'Phòng của bạn đã sẵn sàng!' : <>Đang chờ đến lượt · còn <b>{mmss(guestWaitMs(options, guest, now))}</b></>}
        <br />
        <span style={{ color: '#829087' }}>{guest.room} · Lựa chọn {guest.label}</span>
        {token && round?.status === 'waiting' && (
          <div className="guest-source">
            <label>Bạn biết đến chúng tớ qua đâu?</label>
            <Select
              value={sourceValue}
              placeholder="Chọn câu trả lời (không bắt buộc)"
              options={SOURCES.map((s) => ({ value: s, label: s }))}
              onChange={(v) => void saveSource(v)}
            />
            <span>{sourceValue || sourceSaved ? 'Đã lưu câu trả lời' : ' '}</span>
          </div>
        )}
      </>
    );
  }

  return (
    <>
      {head}
      <h3>Bạn đã hoàn tất{a.name ? ', ' + a.name : ''} ✨</h3>
      <p>Chúng tôi sẽ gọi bạn khi đến lượt.</p>
      <div className="output">{box}</div>
      <p style={{ fontSize: 10 }}>Cảm ơn bạn đã ghé Favori Foto</p>
      <Button onClick={restart}>Bắt đầu lại</Button>
    </>
  );
}
