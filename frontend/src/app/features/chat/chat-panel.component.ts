import { Component, DestroyRef, OnInit, inject, input, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Chat, ChatApi, ChatMode } from '../../core/api/chat.api';
import { toApiError } from '../../core/api.service';
import { NotificationStreamClient } from '../../core/notification-stream';
import { SecureImageComponent } from '../../shared/secure-image.component';

/**
 * Order chat. New messages arrive in real time through the server-sent event stream ("chat" signals); a slower poll
 * stays as a fallback. Marks messages read when it shows unread ones.
 */
@Component({
  selector: 'app-chat-panel',
  standalone: true,
  imports: [DatePipe, FormsModule, SecureImageComponent],
  template: `
  <section class="card" aria-labelledby="chat-title">
    <div class="actions-row" style="justify-content:space-between">
      <h2 id="chat-title" style="margin:0">Tin nhắn @if (unread()) { <span class="badge badge--pending_review">{{ unread() }} mới</span> }</h2>
    </div>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (chat(); as c) {
      <div class="chat-log" role="log" aria-live="polite">
        @for (m of c.messages; track m.id) {
          <div class="chat-msg" [class.mine]="m.mine">
            <div class="chat-meta">{{ m.mine ? 'Bạn' : (m.senderName || (m.senderRole === 'DRIVER' ? 'Tài xế' : 'Khách hàng')) }}
              @if (!m.mine) { · {{ m.senderRole === 'DRIVER' ? 'Tài xế' : 'Khách hàng' }} } · {{ m.createdAt | date: 'HH:mm dd/MM' }}</div>
            @if (m.body) { <div class="chat-body">{{ m.body }}</div> }
            @if (m.imageUrl) { <app-secure-img [src]="m.imageUrl" alt="Ảnh trong tin nhắn" imgClass="chat-img" [zoom]="true" /> }
          </div>
        } @empty { <p class="muted" style="margin:8px 0">Chưa có tin nhắn.</p> }
      </div>
      @if (c.writable) {
        <form class="chat-form" (ngSubmit)="send()">
          <label class="sr-only" for="chat-input">Tin nhắn</label>
          <textarea id="chat-input" name="body" rows="2" maxlength="1000" [(ngModel)]="draft" placeholder="Nhập tin nhắn…" (keydown.enter)="enter($event)"></textarea>
          <label class="btn btn-ghost" title="Gửi ảnh">Ảnh
            <input type="file" class="sr-only" accept="image/jpeg,image/png,image/webp" aria-label="Gửi ảnh" (change)="sendImage($event)" [disabled]="busy()" />
          </label>
          <button class="btn btn-primary" type="submit" [disabled]="busy() || !draft.trim()">{{ busy() ? 'Đang gửi…' : 'Gửi' }}</button>
        </form>
      } @else if (mode() !== 'admin') {
        <p class="muted" style="margin:8px 0 0">{{ c.closedReason === 'NOT_STARTED' ? 'Bạn có thể nhắn tin khi đơn đã có tài xế.' : 'Cuộc trò chuyện đã đóng.' }}</p>
      }
    } @else if (!error()) { <p class="muted">Đang tải…</p> }
  </section>`,
})
export class ChatPanelComponent implements OnInit {
  readonly shipmentId = input.required<string>();
  readonly mode = input.required<ChatMode>();
  /** Milliseconds between fallback refreshes; 0 turns polling (and the live stream) off (tests). */
  readonly pollMs = input(20000);
  private readonly stream = inject(NotificationStreamClient);
  private readonly api = inject(ChatApi);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly chat = signal<Chat | null>(null);
  protected readonly unread = signal(0);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected draft = '';

  ngOnInit(): void {
    this.load();
    if (this.pollMs() > 0) {
      const timer = setInterval(() => this.load(), this.pollMs());
      this.destroyRef.onDestroy(() => clearInterval(timer));
      const live = this.stream.signals<{ shipmentId: string }>('chat').subscribe(sig => { if (sig?.shipmentId === this.shipmentId()) this.load(); });
      this.destroyRef.onDestroy(() => live.unsubscribe());
    }
  }

  load(): void {
    this.api.get(this.mode(), this.shipmentId()).subscribe({
      next: c => {
        this.chat.set(c);
        this.unread.set(c.unread);
        this.error.set(null);
        if (c.unread > 0 && this.mode() !== 'admin') this.api.read(this.mode(), this.shipmentId()).subscribe({ next: () => this.unread.set(0), error: () => undefined });
      },
      error: (e: unknown) => this.error.set(toApiError(e).message),
    });
  }

  protected sendImage(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    input.value = '';
    if (!file || this.busy()) return;
    if (file.size > 10 * 1024 * 1024) { this.error.set('Ảnh tối đa 10 MB'); return; }
    this.busy.set(true);
    this.api.sendImage(this.mode(), this.shipmentId(), file, this.draft.trim() || null).subscribe({
      next: m => { this.busy.set(false); this.draft = ''; this.chat.update(c => c ? { ...c, messages: [...c.messages, m] } : c); },
      error: (e: unknown) => { this.busy.set(false); const err = toApiError(e); this.error.set(err.fieldErrors['file'] ?? err.message); },
    });
  }

  protected enter(event: Event): void {
    const e = event as KeyboardEvent;
    if (e.shiftKey || e.isComposing) return;
    e.preventDefault();
    this.send();
  }

  protected send(): void {
    const body = this.draft.trim();
    if (!body || this.busy()) return;
    this.busy.set(true);
    this.api.send(this.mode(), this.shipmentId(), body).subscribe({
      next: m => {
        this.busy.set(false);
        this.draft = '';
        this.chat.update(c => c && { ...c, messages: [...c.messages, m] });
      },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
