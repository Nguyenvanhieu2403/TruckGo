import { Component, OnInit, inject, input, signal } from '@angular/core';
import { DatePipe, DecimalPipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { map } from 'rxjs';
import { API_BASE, ApiResponse, toApiError } from '../../core/api.service';

interface DriverSide {
  mine: { id: string; stars: number; comment: string | null; createdAt: string } | null;
  canRate: boolean; rateUntil: string | null; customer: { count: number; average: number | null };
}

/** Driver rates the customer of a completed trip; also shows the customer's average from other drivers. */
@Component({
  selector: 'app-customer-rating-panel',
  standalone: true,
  imports: [DatePipe, DecimalPipe, FormsModule],
  template: `
  @if (data(); as d) {
    <section class="card" aria-labelledby="crate-title" data-testid="customer-rating">
      <h2 id="crate-title">Đánh giá khách hàng</h2>
      <p class="muted">Điểm khách hàng: @if (d.customer.count) { {{ d.customer.average | number: '1.1-1' }}★ ({{ d.customer.count }} đánh giá) } @else { chưa có đánh giá }</p>
      @if (d.mine; as m) { <p>Bạn đã đánh giá {{ m.stars }}★@if (m.comment) { – “{{ m.comment }}” } ({{ m.createdAt | date: 'dd/MM/yyyy' }}).</p> }
      @else if (d.canRate) {
        <div class="stars" role="radiogroup" aria-label="Số sao">
          @for (n of [1, 2, 3, 4, 5]; track n) { <button type="button" class="star" [class.on]="n <= stars" (click)="stars = n" [attr.aria-checked]="n === stars" role="radio">★</button> }
        </div>
        <div class="field"><label for="crate-comment">Nhận xét (không bắt buộc)</label><textarea id="crate-comment" rows="2" maxlength="500" [(ngModel)]="comment"></textarea></div>
        @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
        <button type="button" class="btn btn-primary" (click)="submit()" [disabled]="busy() || stars < 1">Gửi đánh giá</button>
        @if (d.rateUntil) { <p class="muted" style="font-size:12px">Đánh giá được đến {{ d.rateUntil | date: 'dd/MM/yyyy' }}.</p> }
      }
    </section>
  }`,
  styles: [`.stars{display:flex;gap:4px;margin:8px 0}.star{background:none;border:0;font-size:26px;color:#cfd6c8;cursor:pointer}.star.on{color:#e0a526}`],
})
export class CustomerRatingPanelComponent implements OnInit {
  readonly shipmentId = input.required<string>();
  private readonly http = inject(HttpClient);
  protected readonly data = signal<DriverSide | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected stars = 0;
  protected comment = '';

  private get url(): string { return `${API_BASE}/driver/trips/${encodeURIComponent(this.shipmentId())}/customer-rating`; }

  ngOnInit(): void { this.load(); }

  load(): void {
    this.http.get<ApiResponse<DriverSide>>(this.url).pipe(map(r => r.data)).subscribe({ next: d => this.data.set(d), error: () => this.data.set(null) });
  }

  submit(): void {
    this.busy.set(true);
    this.error.set(null);
    this.http.post<ApiResponse<unknown>>(this.url, { stars: this.stars, comment: this.comment.trim() || null }).subscribe({
      next: () => { this.busy.set(false); this.load(); },
      error: (e: unknown) => { this.busy.set(false); this.error.set(toApiError(e).message); },
    });
  }
}
