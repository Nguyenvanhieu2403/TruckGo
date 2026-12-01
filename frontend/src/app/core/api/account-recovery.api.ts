import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API_BASE, ApiResponse } from '../api.service';

export interface AccountOptions { requireVerification: boolean; emailAvailable: boolean; smsAvailable: boolean; }
export interface VerificationResult { emailVerified: boolean; phoneVerified: boolean; status: string; }
export interface DeviceSession { id: string; userAgent: string | null; signedInAt: string; lastActiveAt: string; expiresAt: string; current: boolean; }

/** Public endpoints: e-mail/phone verification and password reset. Request endpoints never reveal whether an account exists. */
@Injectable({ providedIn: 'root' })
export class AccountRecoveryApi {
  private readonly http = inject(HttpClient);

  options(): Observable<AccountOptions> { return this.http.get<ApiResponse<AccountOptions>>(`${API_BASE}/auth/options`).pipe(map(r => r.data)); }
  sendVerification(identifier: string): Observable<string> {
    return this.http.post<ApiResponse<null>>(`${API_BASE}/auth/verification/send`, { identifier }).pipe(map(r => r.message));
  }
  confirmVerification(identifier: string, code: string): Observable<VerificationResult> {
    return this.http.post<ApiResponse<VerificationResult>>(`${API_BASE}/auth/verification/confirm`, { identifier, code }).pipe(map(r => r.data));
  }
  forgotPassword(identifier: string): Observable<string> {
    return this.http.post<ApiResponse<null>>(`${API_BASE}/auth/password/forgot`, { identifier }).pipe(map(r => r.message));
  }
  resetPassword(body: { identifier: string; code: string; newPassword: string; confirmNewPassword: string }): Observable<void> {
    return this.http.post<ApiResponse<null>>(`${API_BASE}/auth/password/reset`, body).pipe(map(() => undefined));
  }
}

@Injectable({ providedIn: 'root' })
export class SessionApi {
  private readonly http = inject(HttpClient);
  list(): Observable<DeviceSession[]> { return this.http.get<ApiResponse<DeviceSession[]>>(`${API_BASE}/users/me/sessions`).pipe(map(r => r.data)); }
  revoke(id: string): Observable<void> { return this.http.delete<ApiResponse<null>>(`${API_BASE}/users/me/sessions/${encodeURIComponent(id)}`).pipe(map(() => undefined)); }
  revokeOthers(): Observable<number> {
    return this.http.post<ApiResponse<{ revoked: number }>>(`${API_BASE}/users/me/sessions/revoke-others`, null).pipe(map(r => r.data.revoked));
  }
}

/** Short label for a user agent string: browser and platform. */
export function describeUserAgent(ua: string | null): string {
  if (!ua) return 'Thiết bị không xác định';
  const browser = /Edg\//.test(ua) ? 'Edge' : /OPR\//.test(ua) ? 'Opera' : /Chrome\//.test(ua) ? 'Chrome' : /Firefox\//.test(ua) ? 'Firefox'
    : /Safari\//.test(ua) ? 'Safari' : 'Trình duyệt';
  const os = /Windows/.test(ua) ? 'Windows' : /Android/.test(ua) ? 'Android' : /iPhone|iPad/.test(ua) ? 'iOS' : /Mac OS X/.test(ua) ? 'macOS'
    : /Linux/.test(ua) ? 'Linux' : '';
  return os ? `${browser} trên ${os}` : browser;
}
