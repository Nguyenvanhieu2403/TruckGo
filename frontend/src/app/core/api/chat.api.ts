import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API_BASE, ApiResponse } from '../api.service';

export type ChatMode = 'customer' | 'driver' | 'admin';
export interface ChatMessage { id: string; senderRole: 'CUSTOMER' | 'DRIVER'; senderName: string | null; mine: boolean; body: string; createdAt: string; imageUrl?: string | null; }
export interface Chat { shipmentId: string; shipmentCode: string; writable: boolean; closedReason: 'NOT_STARTED' | 'ENDED' | null; unread: number; messages: ChatMessage[]; }

/** The same conversation under the customer's order, the driver's trip or the admin's order. */
@Injectable({ providedIn: 'root' })
export class ChatApi {
  private readonly http = inject(HttpClient);

  private base(mode: ChatMode, shipmentId: string): string {
    return mode === 'customer' ? `${API_BASE}/customer/shipments/${shipmentId}/chat`
      : mode === 'driver' ? `${API_BASE}/driver/trips/${shipmentId}/chat` : `${API_BASE}/admin/shipments/${shipmentId}/chat`;
  }

  get(mode: ChatMode, shipmentId: string): Observable<Chat> { return this.http.get<ApiResponse<Chat>>(this.base(mode, shipmentId)).pipe(map(r => r.data)); }
  send(mode: ChatMode, shipmentId: string, body: string): Observable<ChatMessage> {
    return this.http.post<ApiResponse<ChatMessage>>(this.base(mode, shipmentId), { body }).pipe(map(r => r.data));
  }
  sendImage(mode: ChatMode, shipmentId: string, file: File, caption: string | null): Observable<ChatMessage> {
    const form = new FormData();
    form.append('file', file);
    if (caption) form.append('caption', caption);
    return this.http.post<ApiResponse<ChatMessage>>(`${this.base(mode, shipmentId)}/images`, form).pipe(map(r => r.data));
  }
  read(mode: ChatMode, shipmentId: string): Observable<void> {
    return this.http.post<ApiResponse<null>>(`${this.base(mode, shipmentId)}/read`, {}).pipe(map(() => undefined));
  }
}
