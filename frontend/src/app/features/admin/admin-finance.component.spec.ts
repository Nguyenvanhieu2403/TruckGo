import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { AdminFinanceComponent } from './admin-finance.component';
import { envelope } from '../../core/auth/test-helpers';

const summary = {
  from: '2026-11-01T00:00:00Z', to: '2026-11-18T00:00:00Z', paidOrders: 3, paidAmount: 1500000, commission: 150000, paidCash: 1000000, paidTransfer: 500000,
  unpaidOrders: 1, unpaidAmount: 476000, awaitingConfirmation: 1, earnings: 1350000, cashCollected: 1000000, payouts: 200000, deposits: 50000, adjustments: 0,
  owedToDrivers: 250000, owedByDrivers: 50000, openPayouts: 1, openPayoutAmount: 100000,
};

describe('AdminFinanceComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [AdminFinanceComponent], providers: [provideHttpClient(), provideHttpClientTesting()] }));

  function render() {
    const fixture = TestBed.createComponent(AdminFinanceComponent);
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    http.expectOne(r => r.url === '/api/v1/admin/finance/summary').flush(envelope(summary));
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const click = (label: string) => { [...el.querySelectorAll('button')].find(b => b.textContent?.trim() === label)!.click(); fixture.detectChanges(); };
    return { fixture, http, el, click };
  }

  it('shows the reconciliation figures', () => {
    const { el } = render();
    expect(el.textContent).toContain('Hoa hồng TruckGo');
    expect(el.textContent).toContain('150.000');
    expect(el.textContent).toContain('Tài xế nợ TruckGo');
  });

  it('confirms a reported transfer', () => {
    const { http, el, click, fixture } = render();
    click('Chuyển khoản chờ xác nhận');
    http.expectOne(r => r.url === '/api/v1/admin/payments' && r.params.get('status') === 'AWAITING_CONFIRMATION').flush(envelope({ items: [{
      id: 'p-1', shipmentId: 's-1', shipmentCode: 'TG-001', customerName: 'Nguyen Van A', amount: 476000, commissionRate: 0.1, commissionAmount: 47600,
      status: 'AWAITING_CONFIRMATION', method: 'BANK_TRANSFER', transferReference: 'FT123', rejectionReason: null, reportedAt: '2026-11-17T00:00:00Z', paidAt: null,
      createdAt: '2026-11-17T00:00:00Z' }], page: 0, size: 20, totalElements: 1, totalPages: 1 }));
    fixture.detectChanges();
    expect(el.textContent).toContain('FT123');
    click('Đã nhận tiền');
    http.expectOne('/api/v1/admin/payments/p-1/confirm').flush(envelope({}));
    http.expectOne(r => r.url === '/api/v1/admin/payments').flush(envelope({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }));
  });

  it('requires a reference before recording a payout', () => {
    const { http, el, click, fixture } = render();
    click('Yêu cầu rút tiền');
    http.expectOne(r => r.url === '/api/v1/admin/payouts').flush(envelope({ items: [{
      id: 'po-1', driverId: 'd-1', driverName: 'Trần Văn Tài', amount: 400000, bankName: 'VCB', accountNumber: '0123456789', accountHolder: 'TAI',
      status: 'REQUESTED', transferReference: null, rejectionReason: null, requestedAt: '2026-11-17T00:00:00Z', processedAt: null }], page: 0, size: 20, totalElements: 1, totalPages: 1 }));
    fixture.detectChanges();
    click('Đã chuyển tiền');
    click('Xác nhận');
    expect(el.querySelector('[role=alert]')?.textContent).toContain('mã giao dịch');
    http.expectNone('/api/v1/admin/payouts/po-1/pay');
    const input = el.querySelector('#act-text') as HTMLInputElement;
    input.value = 'VCB-1';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    click('Xác nhận');
    expect(http.expectOne('/api/v1/admin/payouts/po-1/pay').request.body).toEqual({ reference: 'VCB-1' });
  });
});
