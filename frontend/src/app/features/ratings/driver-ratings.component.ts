import { Component, OnInit, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { DriverRatings, RatingApi } from '../../core/api/rating.api';
import { toApiError } from '../../core/api.service';

/** The signed-in driver's average and the ratings received, newest first. Customers stay anonymous. */
@Component({
  selector: 'app-driver-ratings',
  standalone: true,
  imports: [DatePipe],
  template: `
  <main class="container">
    <div class="page-head"><div><div class="kicker">Tài xế</div><h1>Đánh giá của tôi</h1></div></div>
    @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
    @if (data(); as d) {
      <section class="card">
        @if (d.average != null) {
          <p style="margin:0;font-size:28px;font-weight:700"><span class="rating-badge">★ {{ d.average }}</span><span class="muted" style="font-size:15px"> / 5</span></p>
          <p class="muted" style="margin:4px 0 0">Từ {{ d.count }} lượt đánh giá</p>
        } @else { <p class="muted" style="margin:0">Bạn chưa có đánh giá nào. Khách hàng có thể đánh giá sau khi xác nhận nhận hàng.</p> }
      </section>
      @if (d.items.length) {
        <section class="card">
          @for (r of d.items; track r.id) {
            <div style="padding:12px 0;border-bottom:1px solid var(--tg-line)">
              <span class="stars-static" [attr.aria-label]="r.stars + ' trên 5 sao'">{{ starText(r.stars) }}</span>
              <span class="muted"> · Đơn {{ r.shipmentCode || '—' }} · {{ r.createdAt | date: 'dd/MM/yyyy' }}</span>
              @if (r.comment) { <p style="margin:6px 0 0">“{{ r.comment }}”</p> }
            </div>
          }
          <div class="pager">
            <button class="btn btn-ghost" type="button" (click)="load(d.page - 1)" [disabled]="d.page === 0">‹ Trước</button>
            <span>Trang {{ d.page + 1 }} / {{ d.totalPages || 1 }}</span>
            <button class="btn btn-ghost" type="button" (click)="load(d.page + 1)" [disabled]="d.page + 1 >= d.totalPages">Sau ›</button>
          </div>
        </section>
      }
    } @else if (!error()) { <p class="muted">Đang tải…</p> }
  </main>`,
})
export class DriverRatingsComponent implements OnInit {
  private readonly api = inject(RatingApi);
  protected readonly data = signal<DriverRatings | null>(null);
  protected readonly error = signal<string | null>(null);

  ngOnInit(): void { this.load(0); }

  load(page: number): void {
    this.api.mine(Math.max(page, 0)).subscribe({
      next: d => this.data.set(d),
      error: (e: unknown) => this.error.set(toApiError(e).message),
    });
  }

  protected starText(n: number): string { return '★'.repeat(n) + '☆'.repeat(5 - n); }
}
