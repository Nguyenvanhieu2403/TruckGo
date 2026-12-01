import { Component, computed, input } from '@angular/core';
import { SecureImageComponent } from './secure-image.component';

/** Profile photo, or the person's initials when there is none. */
@Component({
  selector: 'app-avatar',
  standalone: true,
  imports: [SecureImageComponent],
  template: `@if (userId() && version()) {
      <app-secure-img [src]="src()" [alt]="name() || 'Ảnh đại diện'" [imgClass]="'avatar ' + (small() ? 'avatar-sm' : '')" />
    } @else { <span class="avatar" [class.avatar-sm]="small()" aria-hidden="true">{{ initials() }}</span> }`,
})
export class AvatarComponent {
  readonly userId = input<string | null | undefined>(null);
  readonly version = input<number | null | undefined>(null);
  readonly name = input<string | null | undefined>('');
  readonly small = input(false);
  protected readonly src = computed(() => `/api/v1/users/${encodeURIComponent(this.userId() ?? '')}/avatar?v=${this.version()}`);
  protected readonly initials = computed(() => {
    const parts = (this.name() ?? '').trim().split(/\s+/).filter(Boolean);
    return parts.length === 0 ? '?' : parts.length === 1 ? parts[0][0].toUpperCase() : (parts[0][0] + parts[parts.length - 1][0]).toUpperCase();
  });
}
