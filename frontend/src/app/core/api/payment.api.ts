import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API_BASE, ApiResponse, PageResponse } from '../api.service';

export type PaymentStatus = 'PENDING' | 'AWAITING_CONFIRMATION' | 'PAID';
export type PaymentMethod = 'CASH' | 'BANK_TRANSFER' | 'ONLINE';
export type PayoutStatus = 'REQUESTED' | 'PAID' | 'REJECTED' | 'CANCELLED';
export type WalletEntryType = 'EARNING' | 'CASH_COLLECTED' | 'PAYOUT' | 'DEPOSIT' | 'ADJUSTMENT';

export interface BankInfo { bankName: string | null; accountNumber: string; accountHolder: string | null; }
export interface Payment {
  id: string; shipmentId: string; shipmentCode: string; amount: number; status: PaymentStatus; method: PaymentMethod | null;
  transferReference: string | null; rejectionReason: string | null; reportedAt: string | null; paidAt: string | null; bank: BankInfo | null; transferContent: string;
  refundedAmount?: number | null;
}
export interface DriverPayment {
  id: string; shipmentId: string; shipmentCode: string; amount: number; status: PaymentStatus; method: PaymentMethod | null; paidAt: string | null;
  lead: boolean; canConfirmCash: boolean; myShare: number; myCommission: number; myEarning: number;
}
export interface AdminPayment {
  id: string; shipmentId: string; shipmentCode: string | null; customerName: string | null; amount: number; commissionRate: number; commissionAmount: number;
  status: PaymentStatus; method: PaymentMethod | null; transferReference: string | null; rejectionReason: string | null;
  reportedAt: string | null; paidAt: string | null; createdAt: string; refundedAmount?: number | null;
}
export interface Wallet { balance: number; pendingPayouts: number; available: number; payoutMinimum: number; platformBank: BankInfo | null; }
export interface WalletEntry { id: string; type: WalletEntryType; amount: number; shipmentId: string | null; shipmentCode: string | null; payoutId: string | null; note: string | null; createdAt: string; }
export interface Payout {
  id: string; driverId: string; driverName: string | null; amount: number; bankName: string; accountNumber: string; accountHolder: string;
  status: PayoutStatus; transferReference: string | null; rejectionReason: string | null; requestedAt: string; processedAt: string | null;
}
export interface PayoutRequest { amount: number; bankName: string; accountNumber: string; accountHolder: string; }
export interface FinanceSummary {
  from: string; to: string; paidOrders: number; paidAmount: number; commission: number; paidCash: number; paidTransfer: number;
  unpaidOrders: number; unpaidAmount: number; awaitingConfirmation: number;
  earnings: number; cashCollected: number; payouts: number; deposits: number; adjustments: number;
  owedToDrivers: number; owedByDrivers: number; openPayouts: number; openPayoutAmount: number;
}
export interface DriverBalance { driverId: string; fullName: string | null; phone: string | null; balance: number; lastEntryAt: string | null; }

export const PAYMENT_STATUS_LABELS: Record<PaymentStatus, string> = { PENDING: 'Chưa thanh toán', AWAITING_CONFIRMATION: 'Chờ xác nhận chuyển khoản', PAID: 'Đã thanh toán' };
export const PAYMENT_METHOD_LABELS: Record<PaymentMethod, string> = { CASH: 'Tiền mặt', BANK_TRANSFER: 'Chuyển khoản', ONLINE: 'Trực tuyến (VNPay/MoMo/ZaloPay)' };
export type OnlineProvider = 'VNPAY' | 'MOMO' | 'ZALOPAY';
export interface OnlineOptions { enabled: boolean; provider: OnlineProvider | null; providers: { code: OnlineProvider; label: string }[]; }
export const PAYOUT_STATUS_LABELS: Record<PayoutStatus, string> = { REQUESTED: 'Chờ xử lý', PAID: 'Đã chi trả', REJECTED: 'Bị từ chối', CANCELLED: 'Đã hủy' };
export const WALLET_ENTRY_LABELS: Record<WalletEntryType, string> = {
  EARNING: 'Thu nhập chuyến', CASH_COLLECTED: 'Tiền mặt đã thu hộ', PAYOUT: 'Chi trả về tài khoản', DEPOSIT: 'Nộp tiền cho TruckGo', ADJUSTMENT: 'Điều chỉnh',
};

const unwrap = <T>(o: Observable<ApiResponse<T>>) => o.pipe(map(r => r.data));
const page = (p: number, size = 20, extra: Record<string, string | boolean | undefined> = {}) => {
  let params = new HttpParams().set('page', p).set('size', size);
  for (const [k, v] of Object.entries(extra)) if (v !== undefined && v !== '') params = params.set(k, String(v));
  return params;
};

@Injectable({ providedIn: 'root' })
export class PaymentApi {
  private readonly http = inject(HttpClient);

  customer(shipmentId: string): Observable<Payment> { return unwrap(this.http.get<ApiResponse<Payment>>(`${API_BASE}/customer/shipments/${shipmentId}/payment`)); }
  onlineOptions(): Observable<OnlineOptions> {
    return unwrap(this.http.get<ApiResponse<OnlineOptions>>(`${API_BASE}/payments/online/options`));
  }
  startOnline(shipmentId: string, provider?: OnlineProvider): Observable<{ redirectUrl: string; txnRef: string }> {
    return unwrap(this.http.post<ApiResponse<{ redirectUrl: string; txnRef: string }>>(`${API_BASE}/customer/shipments/${shipmentId}/payment/online`, null,
      provider ? { params: { provider } } : {}));
  }
  gatewayReturn(provider: 'vnpay' | 'momo' | 'zalopay', query: string): Observable<{ code: string; message: string; paid: boolean; shipmentId: string | null }> {
    return unwrap(this.http.get<ApiResponse<{ code: string; message: string; paid: boolean; shipmentId: string | null }>>(`${API_BASE}/payments/${provider}/return${query}`));
  }
  vnpayReturn(query: string): Observable<{ code: string; message: string; paid: boolean; shipmentId: string | null }> {
    return unwrap(this.http.get<ApiResponse<{ code: string; message: string; paid: boolean; shipmentId: string | null }>>(`${API_BASE}/payments/vnpay/return${query}`));
  }
  reportTransfer(shipmentId: string, reference: string): Observable<Payment> {
    return unwrap(this.http.post<ApiResponse<Payment>>(`${API_BASE}/customer/shipments/${shipmentId}/payment/transfer`, { reference }));
  }

  driver(shipmentId: string): Observable<DriverPayment> { return unwrap(this.http.get<ApiResponse<DriverPayment>>(`${API_BASE}/driver/trips/${shipmentId}/payment`)); }
  confirmCash(shipmentId: string): Observable<DriverPayment> {
    return unwrap(this.http.post<ApiResponse<DriverPayment>>(`${API_BASE}/driver/trips/${shipmentId}/payment/cash`, {}));
  }

  wallet(): Observable<Wallet> { return unwrap(this.http.get<ApiResponse<Wallet>>(`${API_BASE}/driver/wallet`)); }
  entries(p = 0): Observable<PageResponse<WalletEntry>> { return unwrap(this.http.get<ApiResponse<PageResponse<WalletEntry>>>(`${API_BASE}/driver/wallet/entries`, { params: page(p) })); }
  myPayouts(p = 0): Observable<PageResponse<Payout>> { return unwrap(this.http.get<ApiResponse<PageResponse<Payout>>>(`${API_BASE}/driver/wallet/payouts`, { params: page(p, 10) })); }
  requestPayout(body: PayoutRequest): Observable<Payout> { return unwrap(this.http.post<ApiResponse<Payout>>(`${API_BASE}/driver/wallet/payouts`, body)); }
  cancelPayout(id: string): Observable<Payout> { return unwrap(this.http.post<ApiResponse<Payout>>(`${API_BASE}/driver/wallet/payouts/${id}/cancel`, {})); }
}

@Injectable({ providedIn: 'root' })
export class FinanceApi {
  private readonly http = inject(HttpClient);

  payments(status: PaymentStatus | '', p = 0): Observable<PageResponse<AdminPayment>> {
    return unwrap(this.http.get<ApiResponse<PageResponse<AdminPayment>>>(`${API_BASE}/admin/payments`, { params: page(p, 20, { status }) }));
  }
  confirm(id: string): Observable<AdminPayment> { return unwrap(this.http.post<ApiResponse<AdminPayment>>(`${API_BASE}/admin/payments/${id}/confirm`, {})); }
  reject(id: string, reason: string): Observable<AdminPayment> { return unwrap(this.http.post<ApiResponse<AdminPayment>>(`${API_BASE}/admin/payments/${id}/reject`, { reason })); }
  recordCash(id: string): Observable<AdminPayment> { return unwrap(this.http.post<ApiResponse<AdminPayment>>(`${API_BASE}/admin/payments/${id}/cash`, {})); }

  payouts(status: PayoutStatus | '', p = 0): Observable<PageResponse<Payout>> {
    return unwrap(this.http.get<ApiResponse<PageResponse<Payout>>>(`${API_BASE}/admin/payouts`, { params: page(p, 20, { status }) }));
  }
  pay(id: string, reference: string): Observable<Payout> { return unwrap(this.http.post<ApiResponse<Payout>>(`${API_BASE}/admin/payouts/${id}/pay`, { reference })); }
  rejectPayout(id: string, reason: string): Observable<Payout> { return unwrap(this.http.post<ApiResponse<Payout>>(`${API_BASE}/admin/payouts/${id}/reject`, { reason })); }

  summary(from?: string, to?: string): Observable<FinanceSummary> {
    return unwrap(this.http.get<ApiResponse<FinanceSummary>>(`${API_BASE}/admin/finance/summary`, { params: page(0, 1, { from, to }).delete('page').delete('size') }));
  }
  balances(owing: boolean | undefined, p = 0): Observable<PageResponse<DriverBalance>> {
    return unwrap(this.http.get<ApiResponse<PageResponse<DriverBalance>>>(`${API_BASE}/admin/finance/balances`, { params: page(p, 20, { owing }) }));
  }
  deposit(driverId: string, amount: number, note: string): Observable<WalletEntry> {
    return unwrap(this.http.post<ApiResponse<WalletEntry>>(`${API_BASE}/admin/finance/drivers/${driverId}/deposits`, { amount, note }));
  }
  adjust(driverId: string, amount: number, note: string): Observable<WalletEntry> {
    return unwrap(this.http.post<ApiResponse<WalletEntry>>(`${API_BASE}/admin/finance/drivers/${driverId}/adjustments`, { amount, note }));
  }
  ledgerCsv(from?: string, to?: string): Observable<Blob> {
    return this.http.get(`${API_BASE}/admin/finance/ledger.csv`, { params: page(0, 1, { from, to }).delete('page').delete('size'), responseType: 'blob' });
  }
}
