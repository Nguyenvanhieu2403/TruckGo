import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { DriverWalletComponent } from './driver-wallet.component';
import { envelope } from '../../core/auth/test-helpers';

const empty = { items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 };

describe('DriverWalletComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [DriverWalletComponent], providers: [provideHttpClient(), provideHttpClientTesting()] }));

  function render(wallet: unknown, entries: unknown = empty) {
    const fixture = TestBed.createComponent(DriverWalletComponent);
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/v1/driver/wallet').flush(envelope(wallet));
    http.expectOne(r => r.url === '/api/v1/driver/wallet/entries').flush(envelope(entries));
    http.expectOne(r => r.url === '/api/v1/driver/wallet/payouts').flush(envelope(empty));
    fixture.detectChanges();
    return { fixture, http, el: fixture.nativeElement as HTMLElement };
  }

  it('explains a negative balance as commission to pay', () => {
    const { el } = render({ balance: -47600, pendingPayouts: 0, available: 0, payoutMinimum: 50000, platformBank: { bankName: 'VCB', accountNumber: '001', accountHolder: 'TRUCKGO' } },
      { ...empty, items: [{ id: 'e-1', type: 'CASH_COLLECTED', amount: -476000, shipmentId: 's-1', shipmentCode: 'TG-001', payoutId: null, note: 'Thu tiền mặt', createdAt: '2026-11-17T00:00:00Z' }], totalElements: 1, totalPages: 1 });
    expect(el.textContent).toContain('Vui lòng nộp');
    expect(el.textContent).toContain('Tiền mặt đã thu hộ');
    expect(el.textContent).toContain('Cần số dư khả dụng tối thiểu');
  });

  it('validates and sends a payout request', async () => {
    const { fixture, http, el } = render({ balance: 428400, pendingPayouts: 0, available: 428400, payoutMinimum: 50000, platformBank: null });
    await fixture.whenStable();
    const set = (id: string, value: string) => { const i = el.querySelector('#' + id) as HTMLInputElement; i.value = value; i.dispatchEvent(new Event('input')); };
    set('amount', '500000');
    set('bank', 'Vietcombank'); set('account', '0123456789'); set('holder', 'NGUYEN VAN TAI');
    fixture.detectChanges();
    (el.querySelector('form button[type=submit]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('[role=alert]')?.textContent).toContain('Số tiền rút');
    http.expectNone('/api/v1/driver/wallet/payouts');

    set('amount', '400000');
    fixture.detectChanges();
    (el.querySelector('form button[type=submit]') as HTMLButtonElement).click();
    const req = http.expectOne(r => r.method === 'POST' && r.url === '/api/v1/driver/wallet/payouts');
    expect(req.request.body).toEqual({ amount: 400000, bankName: 'Vietcombank', accountNumber: '0123456789', accountHolder: 'NGUYEN VAN TAI' });
  });
});
