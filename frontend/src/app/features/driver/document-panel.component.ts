import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { DatePipe } from '@angular/common';
import { DRIVER_SLOTS, DocumentApi, DocumentScope, DocumentSlot, DocumentType, DriverDocument, VEHICLE_SLOTS } from '../../core/api/document.api';
import { toApiError } from '../../core/api.service';
import { SecureImageComponent } from '../../shared/secure-image.component';

/**
 * Document slots (licence, ID card, registration…) with upload/replace/delete for the owner, read-only for admins.
 * Required slots are marked; the backend refuses review until they are filled.
 */
@Component({
  selector: 'app-document-panel',
  standalone: true,
  imports: [DatePipe, SecureImageComponent],
  template: `
  @if (error()) { <div class="alert alert-error" role="alert">{{ error() }}</div> }
  @if (editable() && missing().length) {
    <div class="alert alert-warn">Còn thiếu: {{ missing().join(', ') }}. Cần đủ giấy tờ bắt buộc trước khi gửi duyệt.</div>
  }
  <div class="doc-grid">
    @for (slot of slots(); track slot.type) {
      <div class="doc-card" [attr.data-doc]="slot.type">
        <strong>{{ slot.label }} @if (slot.required) { <span class="muted" title="Bắt buộc">*</span> }</strong>
        @if (docs()[slot.type]; as d) {
          <app-secure-img [src]="api.contentUrl(scope(), d)" [alt]="slot.label" [zoom]="true" />
          <span class="muted" style="font-size:12px">Tải lên {{ d.uploadedAt | date: 'dd/MM/yyyy HH:mm' }}</span>
        } @else { <div class="empty" style="padding:30px 8px">Chưa có ảnh</div> }
        @if (editable()) {
          <div class="actions-row">
            <label class="btn btn-ghost" [class.disabled]="busy() === slot.type">
              {{ busy() === slot.type ? 'Đang tải…' : docs()[slot.type] ? 'Thay ảnh' : 'Tải ảnh' }}
              <input type="file" accept="image/jpeg,image/png,image/webp" class="sr-only" [attr.aria-label]="'Tải ' + slot.label"
                     (change)="upload(slot, $event)" [disabled]="busy() !== null" />
            </label>
            @if (docs()[slot.type] && allowDelete()) {
              <button type="button" class="btn-link" (click)="remove(slot)" [disabled]="busy() !== null">Xóa</button>
            }
          </div>
        }
      </div>
    }
  </div>`,
})
export class DocumentPanelComponent {
  readonly scope = input.required<DocumentScope>();
  readonly editable = input(false);
  /** Deleting is only allowed before submission or after rejection; replacing is always allowed when editable. */
  readonly allowDelete = input(true);
  /** Emitted after a change (an approved profile/vehicle goes back to review when a document is replaced). */
  readonly changed = output<void>();
  protected readonly api = inject(DocumentApi);
  protected readonly docs = signal<Partial<Record<DocumentType, DriverDocument>>>({});
  protected readonly busy = signal<DocumentType | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly slots = computed<DocumentSlot[]>(() => {
    const kind = this.scope().kind;
    return kind === 'driver' || kind === 'admin-driver' ? DRIVER_SLOTS : VEHICLE_SLOTS;
  });
  protected readonly missing = computed(() => this.slots().filter(s => s.required && !this.docs()[s.type]).map(s => s.label));

  constructor() {
    effect(() => { const scope = this.scope(); untracked(() => this.load(scope)); });
  }

  private load(scope: DocumentScope): void {
    this.api.list(scope).subscribe({
      next: list => this.docs.set(Object.fromEntries(list.map(d => [d.type, d]))),
      error: (e: unknown) => this.error.set(toApiError(e).message),
    });
  }

  upload(slot: DocumentSlot, event: Event): void {
    const inputEl = event.target as HTMLInputElement;
    const file = inputEl.files?.[0];
    inputEl.value = '';
    if (!file) return;
    if (file.size > 5 * 1024 * 1024) { this.error.set('Ảnh tối đa 5 MB'); return; }
    this.busy.set(slot.type);
    this.error.set(null);
    this.api.upload(this.scope(), slot.type, file).subscribe({
      next: doc => { this.docs.update(m => ({ ...m, [slot.type]: doc })); this.busy.set(null); this.changed.emit(); },
      error: (e: unknown) => { const err = toApiError(e); this.error.set(err.fieldErrors['file'] ?? err.message); this.busy.set(null); },
    });
  }

  remove(slot: DocumentSlot): void {
    this.busy.set(slot.type);
    this.error.set(null);
    this.api.remove(this.scope(), slot.type).subscribe({
      next: () => { this.docs.update(m => { const n = { ...m }; delete n[slot.type]; return n; }); this.busy.set(null); this.changed.emit(); },
      error: (e: unknown) => { this.error.set(toApiError(e).message); this.busy.set(null); },
    });
  }
}
