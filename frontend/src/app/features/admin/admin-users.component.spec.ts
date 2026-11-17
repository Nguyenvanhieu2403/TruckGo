import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { AdminUsersComponent } from './admin-users.component';
import { envelope, failure, testUser } from '../../core/auth/test-helpers';
import { User } from '../../core/auth/auth.models';

const driver: User = { ...testUser('DRIVER'), id: 'u-2', fullName: 'Tran Van C' };
const admin: User = { ...testUser('ADMIN'), id: 'u-3', fullName: 'Quan Tri' };

describe('AdminUsersComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [AdminUsersComponent], providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] }));

  function render() {
    const fixture = TestBed.createComponent(AdminUsersComponent);
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    http.expectOne(r => r.url === '/api/v1/admin/users').flush(envelope({ items: [driver, admin], page: 0, size: 20, totalElements: 2, totalPages: 1 }));
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    const buttons = (label: string) => [...el.querySelectorAll('button')].filter(b => b.textContent?.trim() === label);
    const click = (label: string) => { buttons(label)[0].click(); fixture.detectChanges(); };
    return { fixture, http, el, buttons, click };
  }

  it('offers no action on admin accounts', () => {
    const { buttons } = render();
    expect(buttons('Khóa')).toHaveLength(1);
    expect(buttons('Mở khóa')).toHaveLength(0);
  });

  it('requires a reason, then locks the user and updates the row', () => {
    const { http, el, click, fixture } = render();
    click('Khóa');
    expect(el.textContent).toContain('đăng xuất khỏi mọi thiết bị');
    click('Xác nhận');
    expect(el.textContent).toContain('Lý do dài 5–500 ký tự');
    http.expectNone('/api/v1/admin/users/u-2/status');

    const textarea = el.querySelector('textarea')!;
    textarea.value = 'Gian lận đơn hàng';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    click('Xác nhận');
    const req = http.expectOne('/api/v1/admin/users/u-2/status');
    expect(req.request.body).toEqual({ status: 'LOCKED', reason: 'Gian lận đơn hàng' });
    req.flush(envelope({ ...driver, status: 'LOCKED' }));
    fixture.detectChanges();
    expect(el.textContent).toContain('Đã khóa');
    expect(el.querySelector('[role=dialog]')).toBeNull();
  });

  it('shows the backend error and keeps the dialog open', () => {
    const { http, el, click, fixture } = render();
    click('Tạm ngưng');
    const textarea = el.querySelector('textarea')!;
    textarea.value = 'Vi phạm điều khoản';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    click('Xác nhận');
    http.expectOne('/api/v1/admin/users/u-2/status').flush(failure('Tài khoản đã ở trạng thái SUSPENDED'), { status: 409, statusText: 'Conflict' });
    fixture.detectChanges();
    expect(el.querySelector('[role=alert]')?.textContent).toContain('SUSPENDED');
    expect(el.querySelector('[role=dialog]')).not.toBeNull();
  });
});
