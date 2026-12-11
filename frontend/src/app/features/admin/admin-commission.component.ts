import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { Observable, map } from 'rxjs';
import { API_BASE, ApiResponse, toApiError } from '../../core/api.service';
import { CatalogApi, CatalogVehicleType } from '../../core/api/catalog.api';

interface Rule { id: string; vehicleTypeCode: string | null; province: string | null; rate: number; active: boolean; note: string | null; }
interface RulesView { defaultRate: number; splitMode: 'EQUAL' | 'PAYLOAD'; rules: Rule[]; }
interface Draft { vehicleTypeCode: string; province: string; percent: number | null; note: string; }

/** Commission by vehicle type and pickup province. The most specific active rule wins; otherwise the default rate applies. */
@Component({
  selector: 'app-admin-commission',
  standalone: true,
  imports: [FormsModule],
  template: `
  <main class="container">
    <div class="page-head"><div><div class="kicker">Quản trị</div><h1>Hoa hồng theo loại xe / khu vực</h1></div></div>
    @if (view(); as v) {
      <p class="muted">Mặc định: <strong>{{ pct(v.defaultRate) }}</strong> (biến COMMISSION_RATE). Đơn nhiều xe chia thu nhập
        {{ v.splitMode === 'PAYLOAD' ? 'theo tải trọng từng xe' : 'đều cho mỗi xe' }} (EARNING_SPLIT_MODE).
        Quy tắc cụ thể nhất được dùng: loại xe + tỉnh → tỉnh → loại xe → quy tắc chung. Tỉnh tính theo điểm lấy hàng đầu tiên.
        Sửa quy tắc chỉ ảnh hưởng thanh toán mở sau đó.</p>
    }
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (saved()) { <div class="alert alert-success" role="status">{{ saved() }}</div> }

    <form class="card form-row" (ngSubmit)="create()">
      <label>Loại xe
        <select name="type" [(ngModel)]="draft.vehicleTypeCode"><option value="">Tất cả</option>
          @for (t of types(); track t.code) { <option [value]="t.code">{{ t.name }}</option> }</select></label>
      <label>Tỉnh/thành (điểm lấy) <input name="province" [(ngModel)]="draft.province" placeholder="Để trống = mọi tỉnh" /></label>
      <label>Hoa hồng (%) <input name="percent" type="number" min="0" max="100" step="0.1" [(ngModel)]="draft.percent" required /></label>
      <label>Ghi chú <input name="note" [(ngModel)]="draft.note" /></label>
      <button class="btn btn-primary" type="submit" [disabled]="busy() || draft.percent === null">Thêm quy tắc</button>
    </form>

    <div class="card table-card"><table class="table">
      <thead><tr><th>Loại xe</th><th>Tỉnh</th><th>Hoa hồng</th><th>Ghi chú</th><th>Bật</th></tr></thead>
      <tbody>
        @for (r of view()?.rules ?? []; track r.id) {
          <tr [class.muted]="!r.active">
            <td>{{ typeName(r.vehicleTypeCode) }}</td>
            <td>{{ r.province ?? 'Mọi tỉnh' }}</td>
            <td>{{ pct(r.rate) }}</td>
            <td>{{ r.note ?? '' }}</td>
            <td><input type="checkbox" [checked]="r.active" (change)="toggle(r, $any($event.target).checked)" [attr.aria-label]="'Bật quy tắc'" /></td>
          </tr>
        } @empty { <tr><td colspan="5" class="muted">Chưa có quy tắc — mọi đơn dùng tỉ lệ mặc định.</td></tr> }
      </tbody>
    </table></div>
  </main>`,
  styles: [`.form-row{display:flex;flex-wrap:wrap;gap:12px;align-items:flex-end;margin-bottom:16px}.form-row label{display:flex;flex-direction:column;gap:4px;font-size:13px}`],
})
export class AdminCommissionComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly catalog = inject(CatalogApi);
  private readonly base = `${API_BASE}/admin/finance/commission-rules`;
  protected readonly view = signal<RulesView | null>(null);
  protected readonly types = signal<CatalogVehicleType[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly saved = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected draft: Draft = { vehicleTypeCode: '', province: '', percent: null, note: '' };

  ngOnInit(): void {
    this.catalog.vehicleTypes().subscribe({ next: t => this.types.set(t), error: () => undefined });
    this.load();
  }

  load(): void {
    this.http.get<ApiResponse<RulesView>>(this.base).pipe(map(r => r.data))
      .subscribe({ next: v => this.view.set(v), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  pct(rate: number): string { return `${Math.round(rate * 10000) / 100}%`; }

  typeName(code: string | null): string {
    if (!code) return 'Mọi loại xe';
    return this.types().find(t => t.code === code)?.name ?? code;
  }

  create(): void {
    if (this.draft.percent === null) return;
    const body = { vehicleTypeCode: this.draft.vehicleTypeCode || null, province: this.draft.province || null,
      rate: Math.round(this.draft.percent * 100) / 10000, note: this.draft.note || null, active: true };
    this.run(this.http.post(this.base, body), 'Đã thêm quy tắc.', () => { this.draft = { vehicleTypeCode: '', province: '', percent: null, note: '' }; });
  }

  toggle(r: Rule, active: boolean): void {
    this.run(this.http.put(`${this.base}/${r.id}`, { ...r, active }), active ? 'Đã bật quy tắc.' : 'Đã tắt quy tắc.');
  }

  private run(request: Observable<unknown>, message: string, after?: () => void): void {
    this.busy.set(true); this.error.set(null); this.saved.set(null);
    request.subscribe({
      next: () => { this.busy.set(false); this.saved.set(message); after?.(); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); this.load(); },
    });
  }
}
