import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { ChatPanelComponent } from './chat-panel.component';
import { envelope, failure } from '../../core/auth/test-helpers';
import { Chat } from '../../core/api/chat.api';

const chat: Chat = {
  shipmentId: 's-1', shipmentCode: 'TG-001', writable: true, closedReason: null, unread: 1,
  messages: [{ id: 'm-1', senderRole: 'DRIVER', senderName: 'Trần Văn Tài', mine: false, body: 'Em tới cổng rồi', createdAt: '2026-11-17T10:00:00Z' }],
};

describe('ChatPanelComponent', () => {
  beforeEach(() => TestBed.configureTestingModule({ imports: [ChatPanelComponent], providers: [provideHttpClient(), provideHttpClientTesting()] }));

  function render(data: Chat, mode: 'customer' | 'driver' | 'admin' = 'customer') {
    const fixture = TestBed.createComponent(ChatPanelComponent);
    fixture.componentRef.setInput('shipmentId', 's-1');
    fixture.componentRef.setInput('mode', mode);
    fixture.componentRef.setInput('pollMs', 0);
    fixture.detectChanges();
    const http = TestBed.inject(HttpTestingController);
    const base = mode === 'customer' ? '/api/v1/customer/shipments/s-1/chat' : mode === 'driver' ? '/api/v1/driver/trips/s-1/chat' : '/api/v1/admin/shipments/s-1/chat';
    http.expectOne(r => r.method === 'GET' && r.url === base).flush(envelope(data));
    fixture.detectChanges();
    return { fixture, http, base, el: fixture.nativeElement as HTMLElement };
  }

  it('shows messages, marks them read and sends a new one', async () => {
    const { fixture, http, base, el } = render(chat);
    await fixture.whenStable();
    expect(el.textContent).toContain('Em tới cổng rồi');
    expect(el.textContent).toContain('1 mới');
    http.expectOne(`${base}/read`).flush(envelope(null));
    fixture.detectChanges();
    expect(el.textContent).not.toContain('1 mới');

    const textarea = el.querySelector('textarea')!;
    textarea.value = 'Anh đợi em 2 phút';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    (el.querySelector('button[type=submit]') as HTMLButtonElement).click();
    const req = http.expectOne(r => r.method === 'POST' && r.url === base);
    expect(req.request.body).toEqual({ body: 'Anh đợi em 2 phút' });
    req.flush(envelope({ id: 'm-2', senderRole: 'CUSTOMER', senderName: 'A', mine: true, body: 'Anh đợi em 2 phút', createdAt: '2026-11-17T10:01:00Z' }));
    fixture.detectChanges();
    expect(el.textContent).toContain('Anh đợi em 2 phút');
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el.querySelector('textarea')!.value).toBe('');
  });

  it('keeps the draft and shows the error when sending fails', async () => {
    const { fixture, http, base, el } = render({ ...chat, unread: 0 });
    await fixture.whenStable();
    const textarea = el.querySelector('textarea')!;
    textarea.value = 'Xin chào';
    textarea.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    (el.querySelector('button[type=submit]') as HTMLButtonElement).click();
    http.expectOne(r => r.method === 'POST' && r.url === base).flush(failure('Bạn gửi tin nhắn quá nhanh'), { status: 429, statusText: 'Too Many Requests' });
    fixture.detectChanges();
    expect(el.querySelector('[role=alert]')?.textContent).toContain('quá nhanh');
  });

  it('is read-only for admins and when closed', () => {
    const { el, http } = render({ ...chat, unread: 0, writable: false }, 'admin');
    expect(el.querySelector('textarea')).toBeNull();
    http.expectNone(r => r.url.endsWith('/read'));
    const closed = render({ ...chat, unread: 0, writable: false, closedReason: 'ENDED' }, 'driver');
    expect(closed.el.textContent).toContain('Cuộc trò chuyện đã đóng');
  });
});
