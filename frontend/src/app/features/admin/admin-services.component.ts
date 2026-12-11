import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { map } from 'rxjs';
import { API_BASE, ApiResponse, toApiError } from '../../core/api.service';

interface AdminService { code: string; name: string; group: string; valueType: string; active: boolean; appliesTo: 'ORDER' | 'STOP' | 'BOTH'; stopTypes: 'PICKUP' | 'DELIVERY' | 'ANY' | null; sortOrder: number; }

const APPLIES: Record<AdminService['appliesTo'], string> = { ORDER: 'Cả đơn', STOP: 'Từng điểm dừng', BOTH: 'Cả đơn hoặc từng điểm' };
const STOPS: Record<NonNullable<AdminService['stopTypes']>, string> = { PICKUP: 'Điểm lấy hàng', DELIVERY: 'Điểm giao hàng', ANY: 'Mọi điểm' };

/** Shipment services catalog: turn services on/off and choose whether they apply to the whole order or to stops. */
@Component({
  selector: 'app-admin-services',
  standalone: true,
  imports: [FormsModule],
  template: `
  <main class="container">
    <div class="page-head"><div><div class="kicker">Quản trị</div><h1>Dịch vụ vận chuyển</h1></div></div>
    <p class="muted">Dịch vụ theo điểm dừng (ví dụ bốc xếp tại một điểm giao) xuất hiện ở bước điểm dừng khi tạo đơn. Giá được cấu hình ở mục Bảng giá → Phí dịch vụ.</p>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (saved()) { <div class="alert alert-success" role="status">{{ saved() }}</div> }
    <div class="card table-card"><table class="table">
      <thead><tr><th>Dịch vụ</th><th>Nhóm</th><th>Phạm vi</th><th>Điểm áp dụng</th><th>Bật</th><th></th></tr></thead>
      <tbody>
        @for (s of services(); track s.code) {
          <tr>
            <td><strong>{{ s.name }}</strong><div class="muted small">{{ s.code }}</div></td>
            <td>{{ s.group }}</td>
            <td><select [(ngModel)]="s.appliesTo" [attr.aria-label]="'Phạm vi ' + s.name">@for (a of appliesKeys; track a) { <option [value]="a">{{ applies[a] }}</option> }</select></td>
            <td>@if (s.appliesTo !== 'ORDER') {
              <select [(ngModel)]="s.stopTypes" [attr.aria-label]="'Điểm áp dụng ' + s.name">@for (k of stopKeys; track k) { <option [value]="k">{{ stops[k] }}</option> }</select>
            } @else { — }</td>
            <td><input type="checkbox" [checked]="s.active" (change)="toggle(s, $any($event.target).checked)" [attr.aria-label]="'Bật ' + s.name" /></td>
            <td><button type="button" class="btn btn-ghost" (click)="saveScope(s)" [disabled]="busy()">Lưu phạm vi</button></td>
          </tr>
        }
      </tbody>
    </table></div>
  </main>`,
  styles: [`.small{font-size:12px}`],
})
export class AdminServicesComponent implements OnInit {
  private readonly http = inject(HttpClient);
  protected readonly services = signal<AdminService[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly saved = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly applies = APPLIES;
  protected readonly stops = STOPS;
  protected readonly appliesKeys = Object.keys(APPLIES) as AdminService['appliesTo'][];
  protected readonly stopKeys = Object.keys(STOPS) as NonNullable<AdminService['stopTypes']>[];

  ngOnInit(): void { this.load(); }

  load(): void {
    this.http.get<ApiResponse<AdminService[]>>(`${API_BASE}/admin/catalogs/shipment-services`).pipe(map(r => r.data))
      .subscribe({ next: list => this.services.set(list), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  saveScope(s: AdminService): void {
    const stopTypes = s.appliesTo === 'ORDER' ? null : (s.stopTypes ?? 'ANY');
    this.run(this.http.patch(`${API_BASE}/admin/catalogs/shipment-services/${s.code}/scope`, { appliesTo: s.appliesTo, stopTypes }), `Đã lưu phạm vi “${s.name}”.`);
  }

  toggle(s: AdminService, active: boolean): void {
    this.run(this.http.patch(`${API_BASE}/admin/catalogs/shipment-services/${s.code}`, { active }), `${active ? 'Đã bật' : 'Đã tắt'} “${s.name}”.`);
  }

  private run(request: ReturnType<HttpClient['patch']>, message: string): void {
    this.busy.set(true);
    this.error.set(null);
    this.saved.set(null);
    request.subscribe({
      next: () => { this.busy.set(false); this.saved.set(message); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); this.load(); },
    });
  }
}
