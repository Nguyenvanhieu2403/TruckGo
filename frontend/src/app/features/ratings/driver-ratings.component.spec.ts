import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { DriverRatingsComponent } from './driver-ratings.component';
import { envelope } from '../../core/auth/test-helpers';

describe('DriverRatingsComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [DriverRatingsComponent], providers: [provideHttpClient(), provideHttpClientTesting()] }));

  function render(data: unknown) {
    const fixture = TestBed.createComponent(DriverRatingsComponent);
    fixture.detectChanges();
    TestBed.inject(HttpTestingController).expectOne(r => r.url === '/api/v1/drivers/me/ratings').flush(envelope(data));
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('shows the average and the received ratings', () => {
    const el = render({ count: 2, average: 4.5, page: 0, size: 20, totalElements: 2, totalPages: 1, items: [
      { id: 'r-1', shipmentCode: 'TG-001', stars: 5, comment: 'Rất cẩn thận', createdAt: '2026-11-17T00:00:00Z' },
      { id: 'r-2', shipmentCode: 'TG-002', stars: 4, comment: null, createdAt: '2026-11-16T00:00:00Z' }] });
    expect(el.textContent).toContain('★ 4.5');
    expect(el.textContent).toContain('Từ 2 lượt đánh giá');
    expect(el.textContent).toContain('Rất cẩn thận');
    expect(el.textContent).toContain('TG-002');
  });

  it('explains when there is no rating yet', () => {
    const el = render({ count: 0, average: null, page: 0, size: 20, totalElements: 0, totalPages: 0, items: [] });
    expect(el.textContent).toContain('chưa có đánh giá');
  });
});
