import { DestroyRef, inject, signal } from '@angular/core';

/** Seconds left before another code may be requested (server sends Retry-After on 429). */
export function createCountdown() {
  const remaining = signal(0);
  let timer: ReturnType<typeof setInterval> | null = null;
  const stop = () => { if (timer) { clearInterval(timer); timer = null; } };
  inject(DestroyRef).onDestroy(stop);
  return {
    remaining: remaining.asReadonly(),
    start(seconds: number) {
      stop();
      remaining.set(Math.max(0, Math.ceil(seconds)));
      if (remaining() === 0) return;
      timer = setInterval(() => { remaining.update(v => v - 1); if (remaining() <= 0) { remaining.set(0); stop(); } }, 1000);
    },
  };
}

export function retryAfterSeconds(error: unknown, fallback = 60): number {
  const headers = (error as { headers?: { get(name: string): string | null } } | null)?.headers;
  const value = headers?.get?.('Retry-After');
  const parsed = value ? Number(value) : NaN;
  return Number.isFinite(parsed) && parsed > 0 ? parsed : fallback;
}
