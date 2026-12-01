import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AccountRecoveryApi } from '../../core/api/account-recovery.api';
import { toApiError } from '../../core/api.service';
import { applyServerErrors, fieldError, matchFields, passwordPolicy } from '../../shared/form-utils';
import { createCountdown, retryAfterSeconds } from './code-countdown';

/** Two steps: request a reset code, then enter it with a new password. */
@Component({
  selector: 'app-forgot-password',
  standalone: true,
  imports: [ReactiveFormsModule, RouterLink],
  template: `
  <main class="auth-page">
    <section class="auth-card">
      <a routerLink="/" class="kicker">← TruckGo</a>
      <h1>Quên mật khẩu</h1>
      @if (notice()) { <div class="alert alert-info" role="status">{{ notice() }}</div> }
      @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
      @if (step() === 'request') {
        <p class="sub">Nhập email hoặc số điện thoại của tài khoản. Chúng tôi sẽ gửi mã đặt lại mật khẩu.</p>
        <form [formGroup]="requestForm" (ngSubmit)="request()" novalidate>
          <div class="field" [class.invalid]="rerr()">
            <label for="identifier">Email hoặc số điện thoại</label>
            <input id="identifier" formControlName="identifier" autocomplete="username" />
            @if (rerr(); as e) { <span class="error">{{ e }}</span> }
          </div>
          <button class="btn btn-primary btn-block" type="submit" [disabled]="loading()">{{ loading() ? 'Đang gửi…' : 'Gửi mã' }}</button>
        </form>
        <p class="auth-foot"><button type="button" class="btn-link" (click)="haveCode()">Tôi đã có mã</button></p>
      } @else {
        <p class="sub">Nhập mã 6 số và mật khẩu mới cho <strong>{{ identifier() }}</strong>.</p>
        <form [formGroup]="resetForm" (ngSubmit)="reset()" novalidate>
          @if (!identifier()) {
            <div class="field">
              <label for="identifier2">Email hoặc số điện thoại</label>
              <input id="identifier2" [value]="identifier()" (input)="identifier.set($any($event.target).value)" autocomplete="username" />
            </div>
          }
          <div class="field" [class.invalid]="err('code')">
            <label for="code">Mã xác nhận</label>
            <input id="code" formControlName="code" inputmode="numeric" autocomplete="one-time-code" maxlength="6" />
            @if (err('code'); as e) { <span class="error">{{ e }}</span> }
          </div>
          <div class="field" [class.invalid]="err('newPassword')">
            <label for="newPassword">Mật khẩu mới</label>
            <input id="newPassword" type="password" formControlName="newPassword" autocomplete="new-password" />
            @if (err('newPassword'); as e) { <span class="error">{{ e }}</span> } @else { <span class="hint">8–72 ký tự, gồm chữ và số</span> }
          </div>
          <div class="field" [class.invalid]="err('confirmNewPassword') || mismatch()">
            <label for="confirmNewPassword">Xác nhận mật khẩu mới</label>
            <input id="confirmNewPassword" type="password" formControlName="confirmNewPassword" autocomplete="new-password" />
            @if (err('confirmNewPassword'); as e) { <span class="error">{{ e }}</span> } @else if (mismatch()) { <span class="error">Mật khẩu xác nhận không khớp</span> }
          </div>
          <button class="btn btn-primary btn-block" type="submit" [disabled]="loading()">{{ loading() ? 'Đang đặt lại…' : 'Đặt lại mật khẩu' }}</button>
        </form>
        <p class="auth-foot">
          <button type="button" class="btn-link" (click)="resend()" [disabled]="loading() || countdown.remaining() > 0">
            {{ countdown.remaining() > 0 ? 'Gửi lại mã sau ' + countdown.remaining() + 's' : 'Gửi lại mã' }}
          </button>
        </p>
      }
      <p class="auth-foot"><a routerLink="/login">Quay lại đăng nhập</a></p>
    </section>
  </main>`,
})
export class ForgotPasswordComponent {
  private readonly api = inject(AccountRecoveryApi);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly countdown = createCountdown();
  protected readonly step = signal<'request' | 'reset'>('request');
  protected readonly identifier = signal(inject(ActivatedRoute).snapshot.queryParamMap.get('identifier') ?? '');
  protected readonly loading = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly requestForm = this.fb.group({ identifier: [this.identifier(), [Validators.required, Validators.maxLength(254)]] });
  protected readonly resetForm = this.fb.group({
    code: ['', [Validators.required, Validators.pattern(/^\s*\d{6}\s*$/)]],
    newPassword: ['', [Validators.required, passwordPolicy]],
    confirmNewPassword: ['', Validators.required],
  }, { validators: matchFields('newPassword', 'confirmNewPassword') });

  rerr(): string | null { return fieldError(this.requestForm.controls.identifier, { required: 'Vui lòng nhập email hoặc số điện thoại', maxlength: 'Giá trị quá dài' }); }
  err(name: 'code' | 'newPassword' | 'confirmNewPassword'): string | null {
    return fieldError(this.resetForm.controls[name], { required: 'Trường này là bắt buộc', pattern: 'Mã xác nhận gồm 6 chữ số', passwordPolicy: 'Mật khẩu phải dài 8–72 ký tự và chứa cả chữ lẫn số' });
  }
  mismatch(): boolean { return this.resetForm.hasError('mismatch') && this.resetForm.controls.confirmNewPassword.touched; }

  haveCode(): void { this.identifier.set(this.requestForm.controls.identifier.value.trim()); this.step.set('reset'); }

  request(): void {
    if (this.loading()) return;
    this.requestForm.markAllAsTouched();
    if (this.requestForm.invalid) return;
    this.send(this.requestForm.controls.identifier.value.trim());
  }

  resend(): void { if (this.identifier()) this.send(this.identifier()); }

  private send(identifier: string): void {
    this.loading.set(true);
    this.error.set(null);
    this.api.forgotPassword(identifier).subscribe({
      next: message => { this.identifier.set(identifier); this.notice.set(message); this.step.set('reset'); this.countdown.start(60); this.loading.set(false); },
      error: (e: unknown) => {
        const err = toApiError(e);
        if (err.status === 429) { this.countdown.start(retryAfterSeconds(e)); this.identifier.set(identifier); this.step.set('reset'); }
        this.error.set(err.message);
        this.loading.set(false);
      },
    });
  }

  reset(): void {
    if (this.loading()) return;
    this.resetForm.markAllAsTouched();
    if (this.resetForm.invalid || !this.identifier()) return;
    this.loading.set(true);
    this.error.set(null);
    const v = this.resetForm.getRawValue();
    this.api.resetPassword({ identifier: this.identifier().trim(), code: v.code.trim(), newPassword: v.newPassword, confirmNewPassword: v.confirmNewPassword }).subscribe({
      next: () => void this.router.navigate(['/login'], { queryParams: { reset: 1 } }),
      error: (e: unknown) => {
        const err = toApiError(e);
        const unmatched = applyServerErrors(this.resetForm, err.fieldErrors);
        this.error.set(unmatched.join(' ') || err.message);
        this.resetForm.controls.code.reset('');
        this.loading.set(false);
      },
    });
  }
}
