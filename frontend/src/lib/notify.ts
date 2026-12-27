'use client';

import { App } from 'antd';
import { useCallback, useMemo } from 'react';

export type ToastKind = 'success' | 'warning' | 'error' | 'info';

export interface NotifyApi {
  show: (kind: ToastKind, content: string, duration?: number) => void;
  success: (content: string, duration?: number) => void;
  warning: (content: string, duration?: number) => void;
  error: (content: string, duration?: number) => void;
  info: (content: string, duration?: number) => void;
}

const DEFAULT_DURATION: Record<ToastKind, number> = {
  success: 2.8,
  info: 3.0,
  warning: 4.0,
  error: 4.5,
};

/**
 * Typed semantic toast helper wrapping Ant Design's App.useApp().message.
 * Never communicates state by color alone: Ant Design renders distinct icons + text per type.
 */
export function useNotify(): NotifyApi {
  const { message } = App.useApp();

  const show = useCallback(
    (kind: ToastKind, content: string, duration?: number) => {
      message.open({
        type: kind,
        content,
        duration: duration ?? DEFAULT_DURATION[kind],
      });
    },
    [message],
  );

  return useMemo<NotifyApi>(
    () => ({
      show,
      success: (content, duration) => show('success', content, duration),
      warning: (content, duration) => show('warning', content, duration),
      error: (content, duration) => show('error', content, duration),
      info: (content, duration) => show('info', content, duration),
    }),
    [show],
  );
}
