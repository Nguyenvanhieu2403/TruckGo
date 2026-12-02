import { Component, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpClient } from '@angular/common/http';
import { map } from 'rxjs';
import { API_BASE, ApiResponse, toApiError } from '../../core/api.service';
import { AdminTripApi, FailureDecision } from '../../core/api/trip.api';
import { ShipmentStatus } from '../../core/api/shipment.api';

interface Candidate { driverId: string; driverName: string; phone: string | null; vehicles: { vehicleId: string; plateNumber: string; vehicleType: string; maxPayloadKg: number | null }[]; }

const IN_PROGRESS: ShipmentStatus[] = ['DRIVER_ARRIVED', 'PICKED_UP', 'IN_TRANSIT', 'DELIVERY_FAILED', 'RETURNING'];

/** Admin tools for an order already assigned: decide after a failed delivery, cancel, or hand the trip to another driver. */
@Component({
  selector: 'app-admin-trip-actions',
  standalone: true,
  imports: [FormsModule],
  template: `
  @if (visible()) {
    <section class="card" aria-labelledby="admin-trip-title" data-testid="admin-trip-actions">
      <h2 id="admin-trip-title">Xử lý chuyến (quản trị)</h2>
      @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
      @if (status() === 'DELIVERY_FAILED') {
        <p>Giao không thành công – chọn thay khách hàng:</p>
        <div class="actions-row">
          <button type="button" class="btn btn-primary" (click)="decide('RETRY')" [disabled]="busy()">Giao lại</button>
          <button type="button" class="btn btn-ghost" (click)="decide('RETURN')" [disabled]="busy()">Hoàn hàng</button>
        </div>
      }
      @if (inProgress()) {
        <h3>Chuyển tài xế</h3>
        @if (!candidates()) { <button type="button" class="btn btn-ghost" (click)="loadCandidates()" [disabled]="busy()">Chọn tài xế thay thế</button> }
        @else {
          <div class="field"><label for="ho-driver">Tài xế</label>
            <select id="ho-driver" [(ngModel)]="driverId" (ngModelChange)="vehicleId = ''">
              <option value="">— Chọn —</option>
              @for (c of candidates(); track c.driverId) { <option [value]="c.driverId">{{ c.driverName }}@if (c.phone) { · {{ c.phone }} }</option> }
            </select></div>
          <div class="field"><label for="ho-vehicle">Xe</label>
            <select id="ho-vehicle" [(ngModel)]="vehicleId">
              <option value="">— Chọn —</option>
              @for (v of vehiclesOf(driverId); track v.vehicleId) { <option [value]="v.vehicleId">{{ v.plateNumber }} ({{ v.vehicleType }}@if (v.maxPayloadKg) {, {{ v.maxPayloadKg }} kg })</option> }
            </select></div>
          <div class="field"><label for="ho-reason">Lý do</label><input id="ho-reason" maxlength="500" [(ngModel)]="handoverReason" placeholder="VD: xe hỏng giữa đường" /></div>
          <button type="button" class="btn btn-primary" (click)="handover()" [disabled]="busy() || !driverId || !vehicleId || !handoverReason.trim()">Chuyển chuyến</button>
        }
      }
      <h3>Hủy đơn</h3>
      <div class="field"><label for="cancel-reason">Lý do hủy</label><input id="cancel-reason" maxlength="500" [(ngModel)]="cancelReason" /></div>
      <button type="button" class="btn btn-danger" (click)="cancel()" [disabled]="busy() || !cancelReason.trim()">Hủy đơn</button>
    </section>
  }`,
})
export class AdminTripActionsComponent {
  readonly shipmentId = input.required<string>();
  readonly status = input.required<ShipmentStatus>();
  readonly changed = output<void>();
  private readonly api = inject(AdminTripApi);
  private readonly http = inject(HttpClient);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly candidates = signal<Candidate[] | null>(null);
  protected readonly inProgress = computed(() => IN_PROGRESS.includes(this.status()));
  protected readonly visible = computed(() => this.status() === 'ASSIGNED' || this.inProgress());
  protected driverId = '';
  protected vehicleId = '';
  protected handoverReason = '';
  protected cancelReason = '';

  vehiclesOf(driverId: string) { return this.candidates()?.find(c => c.driverId === driverId)?.vehicles ?? []; }

  loadCandidates(): void {
    this.busy.set(true);
    this.http.get<ApiResponse<Candidate[]>>(`${API_BASE}/admin/trips/${encodeURIComponent(this.shipmentId())}/handover-candidates`).pipe(map(r => r.data)).subscribe({
      next: list => { this.candidates.set(list); this.busy.set(false); },
      error: (e: unknown) => { this.error.set(toApiError(e).message); this.busy.set(false); },
    });
  }

  decide(decision: FailureDecision): void { this.run(this.api.decide(this.shipmentId(), decision, null)); }
  handover(): void { this.run(this.api.handover(this.shipmentId(), { driverId: this.driverId, vehicleId: this.vehicleId, reason: this.handoverReason.trim() })); }
  cancel(): void {
    if (!confirm('Hủy đơn này? Tài xế sẽ được gỡ và theo dõi vị trí dừng lại.')) return;
    this.run(this.api.cancel(this.shipmentId(), this.cancelReason.trim()));
  }

  private run(request: ReturnType<AdminTripApi['cancel']>): void {
    this.busy.set(true);
    this.error.set(null);
    request.subscribe({
      next: () => { this.busy.set(false); this.candidates.set(null); this.handoverReason = ''; this.cancelReason = ''; this.changed.emit(); },
      error: (e: unknown) => { this.error.set(toApiError(e).message); this.busy.set(false); },
    });
  }
}
