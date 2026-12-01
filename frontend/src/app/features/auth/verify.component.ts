import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AccountRecoveryApi } from '../../core/api/account-recovery.api';
import { toApiError } from '../../core/api.service';
import { fieldError } from '../../shared/form-utils';
import { createCountdown, retryAfterSeconds } from './code-countdown';

/** Confirms the six-digit code sent to an e-mail or phone (after registration or from the login page). */
@Component({
  selector: 'app-verify',
  standalone: true,
  imports: [ReactiveFormsModule, RouterLink],
  template: `
  <main class="auth-page">
    <section class="auth-card">
      <a routerLink="/" class="kicker">← TruckGo</a>
      <h1>Xác minh tài khoản</h1>
      <p class="sub">Nhập mã 6 số đã gửi tới email hoặc số điện thoại của bạn.</p>
      @if (notice()) { <div class="alert alert-info" role="status">{{ notice() }}</div> }
      @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
      <form [formGroup]="form" (ngSubmit)="confirm()" novalidate>
        <div class="field" [class.invalid]="err('identifier')">
          <label for="identifier">Email hoặc số điện thoại</label>
          <input id="identifier" formControlName="identifier" autocomplete="username" />
          @if (err('identifier'); as e) { <span class="error">{{ e }}</span> }
        </div>
        <div class="field" [class.invalid]="err('code')">
          <label for="code">Mã xác nhận</label>
          <input id="code" formControlName="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" placeholder="••••••" />
          @if (err('code'); as e) { <span class="error">{{ e }}</span> }
        </div>
        <button class="btn btn-primary btn-block" type="submit" [disabled]="loading()">{{ loading() ? 'Đang xác minh…' : 'Xác minh' }}</button>
      </form>
      <p class="auth-foot">
        Chưa nhận được mã?
        <button type="button" class="btn-link" (click)="resend()" [disabled]="sending() || countdown.remaining() > 0">
          {{ countdown.remaining() > 0 ? 'Gửi lại sau ' + countdown.remaining() + 's' : 'Gửi lại mã' }}
        </button>
      </p>
      <p class="auth-foot"><a routerLink="/login">Quay lại đăng nhập</a></p>
    </section>
  </main>`,
})
export class VerifyComponent {
  private readonly api = inject(AccountRecoveryApi);
  private readonly router = inject(Router);
  private readonly params = inject(ActivatedRoute).snapshot.queryParamMap;
  protected readonly countdown = createCountdown();
  protected readonly loading = signal(false);
  protected readonly sending = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(this.params.get('registered')
    ? 'Đăng ký đã được ghi nhận. Nếu thông tin hợp lệ, mã xác nhận đã được gửi tới bạn.' : null);
  protected readonly form = inject(FormBuilder).nonNullable.group({
    identifier: [this.params.get('identifier') ?? '', [Validators.required, Validators.maxLength(254)]],
    code: ['', [Validators.required, Validators.pattern(/^\s*\d{6}\s*$/)]],
  });

  constructor() { if (this.params.get('registered')) this.countdown.start(60); }

  err(name: 'identifier' | 'code'): string | null {
    return fieldError(this.form.controls[name], { required: 'Trường này là bắt buộc', maxlength: 'Giá trị quá dài', pattern: 'Mã xác nhận gồm 6 chữ số' });
  }

  confirm(): void {
    if (this.loading()) return;
    this.form.markAllAsTouched();
    if (this.form.invalid) return;
    this.loading.set(true);
    this.error.set(null);
    const { identifier, code } = this.form.getRawValue();
    this.api.confirmVerification(identifier.trim(), code.trim()).subscribe({
      next: () => void this.router.navigate(['/login'], { queryParams: { verified: 1 } }),
      error: (e: unknown) => { this.error.set(toApiError(e).message); this.form.controls.code.reset(''); this.loading.set(false); },
    });
  }

  resend(): void {
    const identifier = this.form.controls.identifier.value.trim();
    if (!identifier) { this.form.controls.identifier.markAsTouched(); return; }
    this.sending.set(true);
    this.error.set(null);
    this.api.sendVerification(identifier).subscribe({
      next: message => { this.notice.set(message); this.countdown.start(60); this.sending.set(false); },
      error: (e: unknown) => {
        const err = toApiError(e);
        if (err.status === 429) this.countdown.start(retryAfterSeconds(e));
        this.error.set(err.message);
        this.sending.set(false);
      },
    });
  }
}
