import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { PaymentPanelComponent } from './payment-panel.component';
import { DriverPaymentPanelComponent } from './driver-payment-panel.component';
import { envelope } from '../../core/auth/test-helpers';
import { DriverPayment, Payment } from '../../core/api/payment.api';

const payment: Payment = {
  id: 'p-1', shipmentId: 's-1', shipmentCode: 'TG-001', amount: 476000, status: 'PENDING', method: null, transferReference: null, rejectionReason: null,
  reportedAt: null, paidAt: null, bank: { bankName: 'Vietcombank', accountNumber: '0011001234567', accountHolder: 'CONG TY TRUCKGO' }, transferContent: 'TRUCKGO TG-001',
};
const driverPayment: DriverPayment = {
  id: 'p-1', shipmentId: 's-1', shipmentCode: 'TG-001', amount: 476000, status: 'PENDING', method: null, paidAt: null,
  lead: true, canConfirmCash: true, myShare: 476000, myCommission: 47600, myEarning: 428400,
};

describe('Payment panels', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [PaymentPanelComponent, DriverPaymentPanelComponent], providers: [provideHttpClient(), provideHttpClientTesting()] }));

  it('lets the customer report a bank transfer', async () => {
    const fixture = TestBed.createComponent(PaymentPanelComponent);
    fixture.componentRef.setInput('shipmentId', 's-1');
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/v1/customer/shipments/s-1/payment').flush(envelope(payment));
    fixture.detectChanges();
    await fixture.whenStable();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.textContent).toContain('0011001234567');
    expect(el.textContent).toContain('TRUCKGO TG-001');
    const submit = [...el.querySelectorAll('button')].find(b => b.textContent?.includes('Tôi đã chuyển khoản'))!;
    expect(submit.disabled).toBe(true);
    const input = el.querySelector('#transfer-ref') as HTMLInputElement;
    input.value = 'FT123';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    submit.click();
    const req = http.expectOne('/api/v1/customer/shipments/s-1/payment/transfer');
    expect(req.request.body).toEqual({ reference: 'FT123' });
    req.flush(envelope({ ...payment, status: 'AWAITING_CONFIRMATION', method: 'BANK_TRANSFER', transferReference: 'FT123' }));
    fixture.detectChanges();
    expect(el.textContent).toContain('Chờ xác nhận chuyển khoản');
    expect(el.querySelector('#transfer-ref')).toBeNull();
  });

  it('asks the lead driver to confirm before booking cash', () => {
    const fixture = TestBed.createComponent(DriverPaymentPanelComponent);
    fixture.componentRef.setInput('shipmentId', 's-1');
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/v1/driver/trips/s-1/payment').flush(envelope(driverPayment));
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const click = (label: string) => { [...el.querySelectorAll('button')].find(b => b.textContent?.trim() === label)!.click(); fixture.detectChanges(); };
    expect(el.textContent).toContain('428.400');
    click('Đã thu tiền mặt');
    http.expectNone('/api/v1/driver/trips/s-1/payment/cash');
    click('Xác nhận đã thu');
    http.expectOne('/api/v1/driver/trips/s-1/payment/cash').flush(envelope({ ...driverPayment, status: 'PAID', method: 'CASH', canConfirmCash: false }));
    fixture.detectChanges();
    expect(el.textContent).toContain('Đã thanh toán');
    expect([...el.querySelectorAll('button')].some(b => b.textContent?.includes('Đã thu tiền mặt'))).toBe(false);
  });
});
