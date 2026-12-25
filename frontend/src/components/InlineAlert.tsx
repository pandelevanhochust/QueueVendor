'use client';

import type { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';

export type InlineAlertVariant = 'success' | 'warning' | 'error' | 'info';

export interface InlineAlertProps {
  variant: InlineAlertVariant;
  title?: string;
  children: ReactNode;
  action?: ReactNode;
  className?: string;
}

const ICONS: Record<InlineAlertVariant, string> = {
  success: '✓',
  warning: '!',
  error: '✕',
  info: 'i',
};

/**
 * Accessible WCAG 2.1 AA inline alert using icon + high-contrast text + semantic live region role.
 * `error` and `warning` announce immediately (`role="alert"`); `info` and `success` use `role="status"`.
 */
export function InlineAlert({ variant, title, children, action, className }: InlineAlertProps) {
  const { t } = useTranslation('common');
  const role = variant === 'error' || variant === 'warning' ? 'alert' : 'status';
  const ariaLabel = t(`alert.${variant}`);

  return (
    <div
      role={role}
      aria-live={role === 'alert' ? 'assertive' : 'polite'}
      className={`inline-alert inline-alert--${variant}${className ? ` ${className}` : ''}`}
    >
      <span className="inline-alert__icon" aria-hidden="true">
        {ICONS[variant]}
      </span>
      <div className="inline-alert__body">
        {title ? <strong className="inline-alert__title">{title}</strong> : <span className="sr-only">{ariaLabel}: </span>}
        <div className="inline-alert__text">{children}</div>
      </div>
      {action ? <div className="inline-alert__action">{action}</div> : null}
    </div>
  );
}
