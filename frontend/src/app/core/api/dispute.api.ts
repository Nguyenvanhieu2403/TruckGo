import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API_BASE, ApiResponse, PageResponse } from '../api.service';
import { toParams } from './marketplace.api';

export type DisputeCategory = 'DAMAGED_GOODS' | 'LOST_GOODS' | 'LATE_DELIVERY' | 'OVERCHARGED' | 'DRIVER_BEHAVIOR' | 'PAYMENT' | 'OTHER';
export type DisputeStatus = 'OPEN' | 'IN_REVIEW' | 'RESOLVED' | 'REJECTED';
export type RefundMethod = 'CASH' | 'BANK_TRANSFER' | 'ONLINE';

export interface Dispute {
  id: string; shipmentId: string; shipmentCode: string | null; customerId: string; customerName: string | null; category: DisputeCategory;
  description: string; status: DisputeStatus; resolution: string | null; refundId: string | null; refundAmount: number | null;
  resolvedAt: string | null; createdAt: string; attachmentIds: string[];
}
export interface Refund {
  id: string; paymentId: string; shipmentId: string; amount: number; method: RefundMethod; reference: string | null; reason: string;
  driverDeduction: number; disputeId: string | null; createdAt: string;
}
export interface RefundPayload { amount: number; method: RefundMethod; reference: string | null; reason: string; driverDeduction: number | null; }
export interface UploadedPhoto { id: string; fileName: string; contentUrl: string; }

export const DISPUTE_CATEGORY_LABELS: Record<DisputeCategory, string> = {
  DAMAGED_GOODS: 'Hàng hư hỏng', LOST_GOODS: 'Mất hàng', LATE_DELIVERY: 'Giao trễ', OVERCHARGED: 'Tính sai tiền', DRIVER_BEHAVIOR: 'Thái độ tài xế',
  PAYMENT: 'Thanh toán', OTHER: 'Khác',
};
export const DISPUTE_STATUS_LABELS: Record<DisputeStatus, string> = { OPEN: 'Mới', IN_REVIEW: 'Đang xem xét', RESOLVED: 'Đã giải quyết', REJECTED: 'Không chấp nhận' };

const enc = encodeURIComponent;

@Injectable({ providedIn: 'root' })
export class DisputeApi {
  private readonly http = inject(HttpClient);
  private url(id: string): string { return `${API_BASE}/customer/shipments/${enc(id)}`; }

  list(shipmentId: string): Observable<Dispute[]> { return this.http.get<ApiResponse<Dispute[]>>(`${this.url(shipmentId)}/disputes`).pipe(map(r => r.data)); }
  uploadPhoto(shipmentId: string, file: File): Observable<UploadedPhoto> {
    const form = new FormData();
    form.append('file', file);
    return this.http.post<ApiResponse<UploadedPhoto>>(`${this.url(shipmentId)}/disputes/photos`, form).pipe(map(r => r.data));
  }
  create(shipmentId: string, body: { category: DisputeCategory; description: string; attachments: string[] }): Observable<Dispute> {
    return this.http.post<ApiResponse<Dispute>>(`${this.url(shipmentId)}/disputes`, body).pipe(map(r => r.data));
  }
  refunds(shipmentId: string): Observable<Refund[]> { return this.http.get<ApiResponse<Refund[]>>(`${this.url(shipmentId)}/refunds`).pipe(map(r => r.data)); }
  photoUrl(shipmentId: string, attachmentId: string): string { return `${API_BASE}/shipments/${enc(shipmentId)}/attachments/${enc(attachmentId)}/content`; }
}

@Injectable({ providedIn: 'root' })
export class AdminDisputeApi {
  private readonly http = inject(HttpClient);
  list(open: boolean, page: number): Observable<PageResponse<Dispute>> {
    return this.http.get<ApiResponse<PageResponse<Dispute>>>(`${API_BASE}/admin/disputes`, { params: toParams({ open, page, size: 20 }) }).pipe(map(r => r.data));
  }
  review(id: string): Observable<Dispute> { return this.http.post<ApiResponse<Dispute>>(`${API_BASE}/admin/disputes/${enc(id)}/review`, null).pipe(map(r => r.data)); }
  resolve(id: string, body: { accepted: boolean; resolution: string; refund: RefundPayload | null }): Observable<Dispute> {
    return this.http.post<ApiResponse<Dispute>>(`${API_BASE}/admin/disputes/${enc(id)}/resolve`, body).pipe(map(r => r.data));
  }
  refunds(paymentId: string): Observable<Refund[]> { return this.http.get<ApiResponse<Refund[]>>(`${API_BASE}/admin/payments/${enc(paymentId)}/refunds`).pipe(map(r => r.data)); }
  refund(paymentId: string, body: RefundPayload): Observable<Refund> {
    return this.http.post<ApiResponse<Refund>>(`${API_BASE}/admin/payments/${enc(paymentId)}/refunds`, body).pipe(map(r => r.data));
  }
}
