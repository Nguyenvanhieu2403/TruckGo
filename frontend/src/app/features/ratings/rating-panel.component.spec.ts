import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { RatingPanelComponent } from './rating-panel.component';
import { envelope, failure } from '../../core/auth/test-helpers';
import { ShipmentRatings } from '../../core/api/rating.api';

const open: ShipmentRatings = {
  shipmentId: 's-1', shipmentCode: 'TG-001', rateUntil: '2026-12-17T00:00:00Z', closedReason: null,
  drivers: [{ driverId: 'd-1', fullName: 'Trần Văn Tài', plateNumber: '51C12345', rating: null, canRate: true }],
};

describe('RatingPanelComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [RatingPanelComponent], providers: [provideHttpClient(), provideHttpClientTesting()] }));

  function render(data: ShipmentRatings) {
    const fixture = TestBed.createComponent(RatingPanelComponent);
    fixture.componentRef.setInput('shipmentId', 's-1');
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    http.expectOne('/api/v1/customer/shipments/s-1/ratings').flush(envelope(data));
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const button = (label: string) => [...el.querySelectorAll('button')].find(b => b.textContent?.trim() === label || b.getAttribute('aria-label')?.startsWith(label))!;
    return { fixture, http, el, button };
  }

  it('needs stars before sending, then shows the stored rating', () => {
    const { fixture, http, el, button } = render(open);
    expect(button('Gửi đánh giá').disabled).toBe(true);
    button('4 sao').click();
    fixture.detectChanges();
    expect(el.textContent).toContain('Tốt');
    const textarea = el.querySelector('textarea')!;
    textarea.value = ' Đúng giờ ';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    button('Gửi đánh giá').click();
    const req = http.expectOne('/api/v1/customer/shipments/s-1/ratings');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual({ driverId: 'd-1', stars: 4, comment: 'Đúng giờ' });
    req.flush(envelope({ id: 'r-1', driverId: 'd-1', stars: 4, comment: 'Đúng giờ', createdAt: '2026-11-17T00:00:00Z' }));
    fixture.detectChanges();
    expect(el.textContent).toContain('★★★★☆');
    expect(el.textContent).toContain('Đúng giờ');
    expect(el.querySelector('textarea')).toBeNull();
  });

  it('shows the backend error when the rating is refused', () => {
    const { fixture, http, el, button } = render(open);
    button('5 sao').click();
    fixture.detectChanges();
    button('Gửi đánh giá').click();
    http.expectOne('/api/v1/customer/shipments/s-1/ratings').flush(failure('Bạn đã đánh giá tài xế này cho đơn này', { code: 'ALREADY_RATED' }), { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[role=alert]')?.textContent).toContain('đã đánh giá');
  });

  it('offers no form once the window has closed', () => {
    const { el } = render({ ...open, closedReason: 'RATING_WINDOW_CLOSED', drivers: [{ ...open.drivers[0], canRate: false }] });
    expect(el.textContent).toContain('Đã hết thời hạn đánh giá');
    expect(el.querySelector('textarea')).toBeNull();
  });
});
