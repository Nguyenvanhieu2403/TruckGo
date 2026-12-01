import { Component, OnDestroy, effect, inject, input, signal, untracked } from '@angular/core';
import { HttpClient } from '@angular/common/http';

/** An image from a private API URL: fetched with the user's token (interceptor) and shown from an object URL. */
@Component({
  selector: 'app-secure-img',
  standalone: true,
  template: `@if (url(); as u) { <img [src]="u" [alt]="alt()" [class]="imgClass()" (click)="open()" [style.cursor]="zoom() ? 'zoom-in' : null" /> }
    @else if (failed()) { <span class="muted" [class]="imgClass()">Không tải được ảnh</span> }
    @else { <span [class]="imgClass()" aria-busy="true" style="display:block;background:#eef1ea"></span> }`,
})
export class SecureImageComponent implements OnDestroy {
  readonly src = input.required<string>();
  readonly alt = input('');
  readonly imgClass = input('');
  /** Clicking opens the full image in a new tab. */
  readonly zoom = input(false);
  private readonly http = inject(HttpClient);
  protected readonly url = signal<string | null>(null);
  protected readonly failed = signal(false);

  constructor() {
    effect(() => {
      const src = this.src();
      untracked(() => this.load(src));
    });
  }

  private load(src: string): void {
    this.revoke();
    this.failed.set(false);
    if (!src) return;
    this.http.get(src, { responseType: 'blob' }).subscribe({
      next: blob => this.url.set(URL.createObjectURL(blob)),
      error: () => this.failed.set(true),
    });
  }

  open(): void { const u = this.url(); if (this.zoom() && u) window.open(u, '_blank', 'noopener'); }

  private revoke(): void { const u = this.url(); if (u) URL.revokeObjectURL(u); this.url.set(null); }

  ngOnDestroy(): void { this.revoke(); }
}
