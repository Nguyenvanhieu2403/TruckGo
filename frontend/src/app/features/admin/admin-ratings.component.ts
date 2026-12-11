import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { map } from 'rxjs';
import { API_BASE, ApiResponse, PageResponse, toApiError } from '../../core/api.service';
import { toParams } from '../../core/api/marketplace.api';

interface AdminRating {
  id: string; shipmentCode: string | null; driverId: string; driverName: string | null; customerName: string | null; stars: number; comment: string | null;
  hidden: boolean; hiddenReason: string | null; createdAt: string;
}

/** Moderate driver reviews: hidden reviews are invisible to drivers and customers and do not count in averages. */
@Component({
  selector: 'app-admin-ratings',
  standalone: true,
  imports: [DatePipe, FormsModule],
  template: `
  <main class="container">
    <div class="page-head"><div><div class="kicker">Quản trị</div><h1>Kiểm duyệt đánh giá</h1></div></div>
    <label class="checkbox"><input type="checkbox" [(ngModel)]="low" (ngModelChange)="load(0)" /> Chỉ đánh giá 1–2 sao</label>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (data(); as d) {
      <div class="card table-card"><table class="table">
        <thead><tr><th>Đơn</th><th>Tài xế</th><th>Khách hàng</th><th>Sao</th><th>Nhận xét</th><th>Ngày</th><th></th></tr></thead>
        <tbody>
          @for (r of d.items; track r.id) {
            <tr [class.muted]="r.hidden">
              <td>{{ r.shipmentCode }}</td><td>{{ r.driverName }}</td><td>{{ r.customerName }}</td><td>{{ r.stars }}★</td>
              <td>{{ r.comment || '—' }}@if (r.hidden) { <div class="small">Đã ẩn: {{ r.hiddenReason }}</div> }</td>
              <td>{{ r.createdAt | date: 'dd/MM/yyyy' }}</td>
              <td>
                @if (r.hidden) { <button type="button" class="btn btn-ghost" (click)="unhide(r)" [disabled]="busy()">Hiện lại</button> }
                @else if (hiding() === r.id) {
                  <input aria-label="Lý do ẩn" placeholder="Lý do" maxlength="500" [(ngModel)]="reason" />
                  <button type="button" class="btn btn-danger" (click)="hide(r)" [disabled]="busy() || !reason.trim()">Ẩn</button>
                } @else { <button type="button" class="btn btn-ghost" (click)="hiding.set(r.id); reason = ''">Ẩn</button> }
              </td>
            </tr>
          } @empty { <tr><td colspan="7" class="empty">Không có đánh giá.</td></tr> }
        </tbody>
      </table></div>
      @if (d.totalPages > 1) {
        <div class="actions-row"><button class="btn btn-ghost" [disabled]="d.page === 0" (click)="load(d.page - 1)">Trước</button>
          <span>Trang {{ d.page + 1 }}/{{ d.totalPages }}</span><button class="btn btn-ghost" [disabled]="d.page + 1 >= d.totalPages" (click)="load(d.page + 1)">Sau</button></div>
      }
    }
  </main>`,
  styles: [`.small{font-size:12px}`],
})
export class AdminRatingsComponent implements OnInit {
  private readonly http = inject(HttpClient);
  protected readonly data = signal<PageResponse<AdminRating> | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly hiding = signal<string | null>(null);
  protected low = false;
  protected reason = '';

  ngOnInit(): void { this.load(0); }

  load(page: number): void {
    this.http.get<ApiResponse<PageResponse<AdminRating>>>(`${API_BASE}/admin/ratings`, { params: toParams({ low: this.low, page, size: 20 }) })
      .pipe(map(r => r.data)).subscribe({ next: d => this.data.set(d), error: (e: unknown) => this.error.set(toApiError(e).message) });
  }

  hide(r: AdminRating): void { this.post(`${API_BASE}/admin/ratings/${r.id}/hide`, { reason: this.reason.trim() }); }
  unhide(r: AdminRating): void { this.post(`${API_BASE}/admin/ratings/${r.id}/unhide`, null); }

  private post(url: string, body: unknown): void {
    this.busy.set(true);
    this.http.post(url, body).subscribe({
      next: () => { this.busy.set(false); this.hiding.set(null); this.load(this.data()?.page ?? 0); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
