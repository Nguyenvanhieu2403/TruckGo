import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API_BASE, ApiResponse, PageResponse } from '../api.service';

export type BuyerType = 'PERSONAL' | 'COMPANY';
export type InvoiceStatus = 'PENDING' | 'ISSUED' | 'FAILED' | 'CANCELLED';
export interface InvoiceProfile { buyerType: BuyerType; buyerName: string | null; companyName: string | null; taxCode: string | null; address: string | null; email: string | null; autoIssue: boolean; }
export interface Invoice {
  id: string; shipmentId: string; shipmentCode: string | null; status: InvoiceStatus; provider: string; buyerType: BuyerType; buyerName: string | null; companyName: string | null;
  taxCode: string | null; address: string | null; email: string | null; itemName: string; amountBeforeTax: number; vatRate: number; vatAmount: number; totalAmount: number;
  series: string | null; invoiceNo: string | null; lookupCode: string | null; issuedAt: string | null; failureReason: string | null; cancelledAt: string | null; cancelReason: string | null; createdAt: string;
}
export interface OrderInvoice { enabled: boolean; canRequest: boolean; hasProfile: boolean; invoice: Invoice | null; }

export const INVOICE_STATUS_LABELS: Record<InvoiceStatus, string> = { PENDING: 'Đang phát hành', ISSUED: 'Đã phát hành', FAILED: 'Lỗi phát hành', CANCELLED: 'Đã hủy' };

@Injectable({ providedIn: 'root' })
export class InvoiceApi {
  private readonly http = inject(HttpClient);

  profile(): Observable<InvoiceProfile | null> { return this.http.get<ApiResponse<InvoiceProfile | null>>(`${API_BASE}/customer/invoice-profile`).pipe(map(r => r.data)); }
  saveProfile(p: InvoiceProfile): Observable<InvoiceProfile> { return this.http.put<ApiResponse<InvoiceProfile>>(`${API_BASE}/customer/invoice-profile`, p).pipe(map(r => r.data)); }
  forOrder(shipmentId: string): Observable<OrderInvoice> { return this.http.get<ApiResponse<OrderInvoice>>(`${API_BASE}/customer/shipments/${shipmentId}/invoice`).pipe(map(r => r.data)); }
  request(shipmentId: string): Observable<OrderInvoice> { return this.http.post<ApiResponse<OrderInvoice>>(`${API_BASE}/customer/shipments/${shipmentId}/invoice`, null).pipe(map(r => r.data)); }
  list(status: InvoiceStatus | '', page = 0): Observable<PageResponse<Invoice>> {
    return this.http.get<ApiResponse<PageResponse<Invoice>>>(`${API_BASE}/admin/invoices`, { params: status ? { status, page } : { page } }).pipe(map(r => r.data));
  }
  retry(id: string): Observable<Invoice> { return this.http.post<ApiResponse<Invoice>>(`${API_BASE}/admin/invoices/${id}/retry`, null).pipe(map(r => r.data)); }
  cancel(id: string, reason: string): Observable<Invoice> { return this.http.post<ApiResponse<Invoice>>(`${API_BASE}/admin/invoices/${id}/cancel`, { reason }).pipe(map(r => r.data)); }

  /** The document needs the bearer token, so it is fetched as a blob and opened in a new tab. */
  open(id: string): void {
    const tab = window.open('', '_blank');
    this.http.get(`${API_BASE}/invoices/${id}/document`, { responseType: 'blob' }).subscribe({
      next: blob => { const url = URL.createObjectURL(blob); if (tab) tab.location.href = url; else window.location.assign(url); setTimeout(() => URL.revokeObjectURL(url), 60_000); },
      error: () => tab?.close(),
    });
  }
}
