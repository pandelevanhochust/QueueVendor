import { translateApiError, type StructuredApiError } from './errors';

export type { StructuredApiError };
export { translateApiError };

export interface ApiResult<T = any> {
  ok: boolean;
  status: number;
  data: T;
}

/**
 * Thin fetch wrapper. All calls go to /api/* on this origin; next.config.mjs proxies them to BACKEND_URL,
 * which keeps the backend's HttpOnly login cookies first-party.
 */
export async function api<T = any>(url: string, opts: { method?: string; body?: unknown } = {}): Promise<ApiResult<T>> {
  const hasBody = opts.body !== undefined;
  const res = await fetch(url, {
    method: opts.method ?? (hasBody ? 'POST' : 'GET'),
    headers: hasBody ? { 'Content-Type': 'application/json' } : undefined,
    body: hasBody ? JSON.stringify(opts.body) : undefined,
    credentials: 'same-origin',
    cache: 'no-store',
  });
  let data: any = null;
  try {
    data = await res.json();
  } catch {
    /* empty or non-JSON body */
  }
  return { ok: res.ok, status: res.status, data };
}

/** Sends one file as multipart/form-data (field `file`). The browser sets the boundary header itself. */
export async function apiUpload<T = any>(url: string, file: File, method = 'PUT'): Promise<ApiResult<T>> {
  const form = new FormData();
  form.append('file', file);
  const res = await fetch(url, { method, body: form, credentials: 'same-origin', cache: 'no-store' });
  let data: any = null;
  try {
    data = await res.json();
  } catch {
    /* empty or non-JSON body */
  }
  return { ok: res.ok, status: res.status, data };
}

export const errorMessage = (r: ApiResult, fallback: string): string => translateApiError(r, fallback);
