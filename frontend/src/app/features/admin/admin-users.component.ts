import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AdminApi } from '../../core/api/account.api';
import { PageResponse, toApiError } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { User, UserRole, UserStatus } from '../../core/auth/auth.models';
import { ToastService } from '../../shared/toast.service';

export const USER_STATUS_LABELS: Record<UserStatus, string> = {
  ACTIVE: 'Hoạt động', SUSPENDED: 'Tạm ngưng', LOCKED: 'Đã khóa', PENDING_VERIFICATION: 'Chờ xác minh',
};
const ROLE_LABELS: Record<UserRole, string> = { CUSTOMER: 'Khách hàng', DRIVER: 'Tài xế', ADMIN: 'Quản trị' };

interface PendingChange { user: User; status: UserStatus; }

/**
 * Lists users and lets an admin suspend, lock or reactivate a customer or driver. The backend refuses changes to the
 * admin's own account or to other admins, so those rows show no action; disabling an account signs it out everywhere.
 */
@Component({
  selector: 'app-admin-users',
  standalone: true,
  imports: [DatePipe, FormsModule],
  template: `
  <main class="container">
    <div class="page-head"><div><div class="kicker">Quản trị</div><h1>Người dùng</h1></div></div>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    <section class="card">
      <div class="grid-3">
        <div class="field"><label for="role">Vai trò</label>
          <select id="role" [(ngModel)]="role" (ngModelChange)="load(0)"><option value="">Tất cả</option><option value="CUSTOMER">Khách hàng</option><option value="DRIVER">Tài xế</option><option value="ADMIN">Quản trị</option></select></div>
        <div class="field"><label for="status">Trạng thái</label>
          <select id="status" [(ngModel)]="status" (ngModelChange)="load(0)"><option value="">Tất cả</option><option value="ACTIVE">Hoạt động</option><option value="SUSPENDED">Tạm ngưng</option><option value="LOCKED">Đã khóa</option></select></div>
      </div>
      @if (data(); as d) {
        @if (d.items.length === 0) { <div class="empty">Không có người dùng phù hợp.</div> }
        @else {
          <div class="table-wrap"><table class="table">
            <thead><tr><th>Họ tên</th><th>Liên hệ</th><th>Vai trò</th><th>Trạng thái</th><th>Tạo lúc</th><th>Thao tác</th></tr></thead>
            <tbody>@for (u of d.items; track u.id) {
              <tr>
                <td>{{ u.fullName }}</td>
                <td>{{ u.email || '—' }}<br><span class="muted">{{ u.phone || '' }}</span></td>
                <td>{{ roleLabel(u.role) }}</td>
                <td>{{ statusLabel(u.status) }}</td>
                <td>{{ u.createdAt | date: 'dd/MM/yyyy' }}</td>
                <td>
                  @if (canChange(u)) {
                    @if (pending()?.user?.id === u.id) {
                      <div class="confirm" role="dialog" aria-label="Xác nhận đổi trạng thái">
                        <p style="margin:0 0 8px">Chuyển <strong>{{ u.fullName }}</strong> sang <strong>{{ statusLabel(pending()!.status) }}</strong>?</p>
                        @if (pending()!.status !== 'ACTIVE') { <p class="muted" style="margin:0 0 8px">Người dùng sẽ bị đăng xuất khỏi mọi thiết bị.</p> }
                        <div class="field" style="margin-bottom:8px">
                          <label [for]="'reason-' + u.id">Lý do</label>
                          <textarea [id]="'reason-' + u.id" rows="2" maxlength="500" [(ngModel)]="reason"></textarea>
                          @if (reasonInvalid()) { <span class="error">Lý do dài 5–500 ký tự</span> }
                        </div>
                        <div class="actions-row">
                          <button class="btn" type="button" [class.btn-danger]="pending()!.status !== 'ACTIVE'" [class.btn-primary]="pending()!.status === 'ACTIVE'"
                                  (click)="confirm()" [disabled]="busy()">{{ busy() ? 'Đang xử lý…' : 'Xác nhận' }}</button>
                          <button class="btn btn-ghost" type="button" (click)="cancel()" [disabled]="busy()">Hủy</button>
                        </div>
                      </div>
                    } @else {
                      <div class="actions-row">
                        @for (target of targets(u); track target) {
                          <button class="btn btn-ghost" type="button" (click)="start(u, target)" [disabled]="busy()">{{ actionLabel(target) }}</button>
                        }
                      </div>
                    }
                  } @else { <span class="muted">—</span> }
                </td>
              </tr>
            }</tbody>
          </table></div>
          <div class="pager">
            <button class="btn btn-ghost" type="button" (click)="load(d.page - 1)" [disabled]="d.page === 0">‹ Trước</button>
            <span>Trang {{ d.page + 1 }} / {{ d.totalPages || 1 }}</span>
            <button class="btn btn-ghost" type="button" (click)="load(d.page + 1)" [disabled]="d.page + 1 >= d.totalPages">Sau ›</button>
          </div>
        }
      } @else { <p class="muted">Đang tải…</p> }
    </section>
  </main>`,
})
export class AdminUsersComponent implements OnInit {
  private readonly api = inject(AdminApi);
  private readonly auth = inject(AuthService);
  private readonly toast = inject(ToastService);
  protected readonly data = signal<PageResponse<User> | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly pending = signal<PendingChange | null>(null);
  protected readonly busy = signal(false);
  protected readonly reasonInvalid = signal(false);
  protected role: UserRole | '' = '';
  protected status: UserStatus | '' = '';
  protected reason = '';

  ngOnInit(): void { this.load(0); }

  load(page: number): void {
    this.api.users({ role: this.role || undefined, status: this.status || undefined, page: Math.max(page, 0) }).subscribe({
      next: data => this.data.set(data),
      error: (e: unknown) => this.error.set(toApiError(e).message),
    });
  }

  protected roleLabel(role: UserRole): string { return ROLE_LABELS[role] ?? role; }
  protected statusLabel(status: UserStatus): string { return USER_STATUS_LABELS[status] ?? status; }
  protected actionLabel(target: UserStatus): string {
    return target === 'ACTIVE' ? 'Mở khóa' : target === 'SUSPENDED' ? 'Tạm ngưng' : 'Khóa';
  }

  protected canChange(user: User): boolean { return user.role !== 'ADMIN' && user.id !== this.auth.user()?.id; }

  protected targets(user: User): UserStatus[] {
    return (['ACTIVE', 'SUSPENDED', 'LOCKED'] as UserStatus[]).filter(s => s !== user.status);
  }

  protected start(user: User, status: UserStatus): void {
    this.pending.set({ user, status });
    this.reason = '';
    this.reasonInvalid.set(false);
  }

  protected cancel(): void { this.pending.set(null); this.reason = ''; this.reasonInvalid.set(false); }

  protected confirm(): void {
    const change = this.pending();
    if (!change) return;
    const reason = this.reason.trim();
    if (reason.length < 5 || reason.length > 500) { this.reasonInvalid.set(true); return; }
    this.busy.set(true);
    this.error.set(null);
    this.api.changeUserStatus(change.user.id, change.status, reason).subscribe({
      next: updated => {
        this.busy.set(false);
        this.pending.set(null);
        this.data.update(d => d && { ...d, items: d.items.map(u => u.id === updated.id ? updated : u) });
        this.toast.success(`Đã chuyển ${updated.fullName} sang ${this.statusLabel(updated.status)}`);
      },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
