'use client';

import { Modal } from 'antd';
import type { ReactNode } from 'react';

interface FrameProps {
  title: ReactNode;
  subtitle?: ReactNode;
  onClose?: () => void;
  /** false = blocking dialog (no ×, no click-outside / Esc dismissal). */
  closable?: boolean;
  width?: number;
  children: ReactNode;
}

/** Shared dialog chrome (title + muted subtitle) used by every popup. */
export function Frame({ title, subtitle, onClose, closable = true, width = 510, children }: FrameProps) {
  return (
    <Modal
      open
      centered
      width={width}
      footer={null}
      closable={closable}
      maskClosable={closable}
      keyboard={closable}
      onCancel={onClose}
      title={<span className="manrope" style={{ fontSize: 18, fontWeight: 700 }}>{title}</span>}
    >
      {subtitle && <p className="modal-sub">{subtitle}</p>}
      {children}
    </Modal>
  );
}
