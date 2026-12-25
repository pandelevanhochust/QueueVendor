import i18n from '@/i18n';

export interface StructuredApiError {
  code?: string;
  params?: Record<string, unknown>;
  message?: string;
  /** Legacy fallback field from pre-v2 endpoints if ever encountered. */
  error?: string;
}

export interface ErrorLikeResponse {
  ok?: boolean;
  status?: number;
  data?: unknown;
}

export function parseApiError(input: ErrorLikeResponse | StructuredApiError | null | undefined): StructuredApiError | null {
  if (!input || typeof input !== 'object') return null;
  const candidate = 'data' in input ? input.data : input;
  if (!candidate || typeof candidate !== 'object') return null;
  const obj = candidate as Record<string, unknown>;
  const code = typeof obj.code === 'string' && obj.code.trim() ? obj.code.trim() : undefined;
  const params =
    obj.params && typeof obj.params === 'object' && !Array.isArray(obj.params)
      ? (obj.params as Record<string, unknown>)
      : undefined;
  const message = typeof obj.message === 'string' && obj.message.trim() ? obj.message.trim() : undefined;
  const error = typeof obj.error === 'string' && obj.error.trim() ? obj.error.trim() : undefined;
  if (!code && !message && !error) return null;
  return { code, params, message, error };
}

/**
 * Translates a backend structured error ({ code, params, message }) using the bundled `errors` namespace
 * in the active language (`vi` or `en`). Falls back cleanly to `message`, legacy `error`, or `fallback`.
 */
export function translateApiError(
  input: ErrorLikeResponse | StructuredApiError | null | undefined,
  fallback?: string,
): string {
  const parsed = parseApiError(input);
  if (parsed?.code) {
    const key = `errors:${parsed.code}`;
    if (i18n.exists(key)) {
      return i18n.t(key, parsed.params ?? {});
    }
  }
  if (parsed?.message) return parsed.message;
  if (parsed?.error) return parsed.error;
  if (fallback) return fallback;
  return i18n.t('errors:UNKNOWN_ERROR');
}
