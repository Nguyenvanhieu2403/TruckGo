import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { toApiError } from '../../core/api.service';
import { InvoiceApi, InvoiceProfile } from '../../core/api/invoice.api';

/** Customer's invoicing details (individual or company), used for every e-invoice. */
@Component({
  selector: 'app-invoice-profile-panel',
  standalone: true,
  imports: [FormsModule],
  template: `
  <section class="card">
    <h2>Thông tin xuất hóa đơn</h2>
    <form (ngSubmit)="save()">
      <div class="segmented" role="radiogroup" aria-label="Loại người mua">
        <button type="button" [class.active]="p.buyerType === 'PERSONAL'" (click)="p.buyerType = 'PERSONAL'">Cá nhân</button>
        <button type="button" [class.active]="p.buyerType === 'COMPANY'" (click)="p.buyerType = 'COMPANY'">Doanh nghiệp</button>
      </div>
      <div class="field"><label for="inv-name">Họ tên người mua</label><input id="inv-name" name="buyerName" [(ngModel)]="p.buyerName" maxlength="150" /></div>
      @if (p.buyerType === 'COMPANY') {
        <div class="field"><label for="inv-company">Tên doanh nghiệp</label><input id="inv-company" name="companyName" [(ngModel)]="p.companyName" maxlength="250" required /></div>
        <div class="field"><label for="inv-tax">Mã số thuế</label><input id="inv-tax" name="taxCode" [(ngModel)]="p.taxCode" maxlength="20" required /></div>
      }
      <div class="field"><label for="inv-address">Địa chỉ</label><input id="inv-address" name="address" [(ngModel)]="p.address" maxlength="400" /></div>
      <div class="field"><label for="inv-email">Email nhận hóa đơn</label><input id="inv-email" name="email" type="email" [(ngModel)]="p.email" maxlength="255" /></div>
      <label class="check"><input type="checkbox" name="autoIssue" [(ngModel)]="p.autoIssue" /> Tự động xuất hóa đơn khi đơn được thanh toán</label>
      @if (message()) { <div class="alert" [class.alert-success]="ok()" [class.alert-error]="!ok()" role="status">{{ message() }}</div> }
      <button class="btn btn-primary" type="submit" [disabled]="busy()">Lưu thông tin hóa đơn</button>
    </form>
  </section>`,
  styles: [`.check{display:flex;gap:8px;align-items:center;margin:8px 0 12px}.segmented{margin-bottom:12px}`],
})
export class InvoiceProfilePanelComponent implements OnInit {
  private readonly api = inject(InvoiceApi);
  protected p: InvoiceProfile = { buyerType: 'PERSONAL', buyerName: '', companyName: '', taxCode: '', address: '', email: '', autoIssue: false };
  protected readonly busy = signal(false);
  protected readonly message = signal<string | null>(null);
  protected readonly ok = signal(false);

  ngOnInit(): void { this.api.profile().subscribe({ next: p => { if (p) this.p = { ...p }; }, error: () => undefined }); }

  save(): void {
    this.busy.set(true); this.message.set(null);
    this.api.saveProfile(this.p).subscribe({
      next: p => { this.busy.set(false); this.p = { ...p }; this.ok.set(true); this.message.set('Đã lưu thông tin xuất hóa đơn.'); },
      error: (e: unknown) => { this.busy.set(false); this.ok.set(false); this.message.set(toApiError(e).message); },
    });
  }
}
