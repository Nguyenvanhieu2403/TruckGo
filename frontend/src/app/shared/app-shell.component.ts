import { Component, HostListener, computed, inject, signal } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from '../core/auth/auth.service';
import { LocationSharingService } from '../core/geo/location-sharing.service';
import { ToastContainerComponent } from './toast-container.component';
import { NotificationBellComponent } from './notification-bell.component';

interface NavItem { path: string; label: string; exact?: boolean; }
interface NavGroup { label: string; children: NavItem[]; }
type NavEntry = NavItem | NavGroup;
const isGroup = (e: NavEntry): e is NavGroup => 'children' in e;

const NAV: Record<string, NavEntry[]> = {
  CUSTOMER: [{ path: '/customer', label: 'Tổng quan', exact: true }, { path: '/customer/shipments', label: 'Đơn vận chuyển' }, { path: '/profile', label: 'Hồ sơ' }],
  DRIVER: [{ path: '/driver/trips', label: 'Chuyến của tôi' }, { path: '/driver/marketplace', label: 'Tìm đơn' }, { path: '/driver/applications', label: 'Yêu cầu của tôi' }, { path: '/driver/wallet', label: 'Ví' }, { path: '/driver/ratings', label: 'Đánh giá' }, { path: '/driver/verification', label: 'Trạng thái duyệt' }, { path: '/driver/profile', label: 'Giấy phép' }, { path: '/driver/vehicles', label: 'Phương tiện' }, { path: '/profile', label: 'Tài khoản' }],
  ADMIN: [
    { label: 'Duyệt', children: [{ path: '/admin/drivers', label: 'Duyệt tài xế' }, { path: '/admin/vehicles', label: 'Duyệt phương tiện' }, { path: '/admin/quotes', label: 'Báo giá chờ xử lý' }] },
    { label: 'Vận hành', children: [{ path: '/admin/shipments', label: 'Đơn hàng' }, { path: '/admin/marketplace', label: 'Marketplace' }, { path: '/admin/incidents', label: 'Sự cố' }, { path: '/admin/disputes', label: 'Khiếu nại' }, { path: '/admin/ratings', label: 'Đánh giá' }] },
    { label: 'Giá & dịch vụ', children: [{ path: '/admin/pricing', label: 'Bảng giá' }, { path: '/admin/services', label: 'Dịch vụ' }, { path: '/admin/commission', label: 'Hoa hồng' }] },
    { label: 'Tài chính', children: [{ path: '/admin/finance', label: 'Tổng quan tài chính' }, { path: '/admin/bank-transfers', label: 'Đối soát chuyển khoản' }, { path: '/admin/invoices', label: 'Hóa đơn' }] },
    { path: '/admin/users', label: 'Người dùng' },
    { path: '/profile', label: 'Tài khoản' },
  ],
};

/** Layout for signed-in areas. Menu items depend on role but every API call is still authorised server-side. */
@Component({
  selector: 'app-shell',
  standalone: true,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, ToastContainerComponent, NotificationBellComponent],
  template: `
  <div class="page">
    <header class="shell-bar">
      <a class="shell-brand" routerLink="/"><span class="mark">T</span>truck<span class="go">go</span></a>
      <button class="menu-toggle" type="button" (click)="open.set(!open())" [attr.aria-expanded]="open()" aria-controls="shell-nav">Menu</button>
      <nav id="shell-nav" [class.open]="open()" aria-label="Điều hướng tài khoản">
        @for (item of nav(); track item.label) {
          @if (isGroup(item)) {
            <div class="nav-group" routerLinkActive="active" [class.expanded]="openGroup() === item.label">
              <button type="button" class="nav-group-btn" [attr.aria-expanded]="openGroup() === item.label" (click)="toggleGroup(item.label, $event)">{{ item.label }} <span aria-hidden="true">▾</span></button>
              <div class="nav-menu">
                @for (child of item.children; track child.path) {
                  <a [routerLink]="child.path" routerLinkActive="active" (click)="closeMenus()">{{ child.label }}</a>
                }
              </div>
            </div>
          } @else {
            <a [routerLink]="item.path" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: item.exact ?? false }" (click)="closeMenus()">{{ item.label }}</a>
          }
        }
      </nav>
      <div class="shell-user">
        <app-notification-bell />
        <span class="who">{{ auth.user()?.fullName }}<small>{{ roleLabel() }}</small></span>
        <button class="btn btn-ghost" type="button" (click)="logout()" [disabled]="loggingOut()">Đăng xuất</button>
      </div>
    </header>
    <router-outlet />
    <app-toasts />
  </div>`,
  styles: [`.shell-bar{display:flex;align-items:center;gap:24px;padding:0 24px;min-height:68px;background:#fff;border-bottom:1px solid var(--tg-line);flex-wrap:wrap}
  .shell-brand{display:flex;align-items:center;gap:8px;font-weight:800;font-size:21px;letter-spacing:-1px;color:var(--tg-ink);text-decoration:none}.go{color:#78a648}
  .mark{display:grid;place-items:center;width:28px;height:28px;background:#8eb85a;border-radius:50% 50% 50% 8px;color:#fff;font-size:15px;font-family:Georgia,serif;font-style:italic}
  nav{display:flex;align-items:center;gap:4px;flex:1}nav a,.nav-group-btn{padding:8px 12px;border-radius:4px;color:#4c5a4f;text-decoration:none;font-size:13px;font-weight:600;white-space:nowrap}nav a.active,nav a:hover,.nav-group.active>.nav-group-btn,.nav-group-btn:hover{background:var(--tg-accent-soft);color:var(--tg-dark)}
  .nav-group{position:relative}.nav-group-btn{font-family:inherit;border:0;background:none;cursor:pointer}.nav-group-btn span{font-size:10px;margin-left:2px}
  .nav-menu{display:none;position:absolute;top:calc(100% + 6px);left:0;z-index:50;min-width:210px;padding:6px;background:#fff;border:1px solid var(--tg-line);border-radius:6px;box-shadow:0 8px 24px rgba(20,30,20,.12);flex-direction:column;gap:2px}.nav-group.expanded .nav-menu{display:flex}.nav-menu a{display:block}
  .shell-user{display:flex;align-items:center;gap:12px}.who{display:flex;flex-direction:column;font-size:13px;font-weight:600;text-align:right}.who small{font-size:11px;color:var(--tg-muted);font-weight:500}
  .menu-toggle{display:none;margin-left:auto;font:inherit;font-size:13px;padding:8px 12px;border:1px solid var(--tg-line);background:#fff;border-radius:4px}
  @media(max-width:820px){.menu-toggle{display:block}nav{display:none;flex-basis:100%;flex-direction:column;align-items:stretch;padding-bottom:10px}nav.open{display:flex}.nav-group-btn{display:none}.nav-menu{display:flex;position:static;box-shadow:none;border:0;padding:0;min-width:0}.shell-user{flex-basis:100%;justify-content:space-between;padding-bottom:12px}.who{text-align:left}}`],
})
export class AppShellComponent {
  protected readonly auth = inject(AuthService);
  private readonly sharing = inject(LocationSharingService);
  protected readonly open = signal(false);
  protected readonly openGroup = signal<string | null>(null);
  protected readonly isGroup = isGroup;
  protected readonly loggingOut = signal(false);
  protected readonly nav = computed(() => NAV[this.auth.role() ?? ''] ?? []);
  protected readonly roleLabel = computed(() => ({ CUSTOMER: 'Khách hàng', DRIVER: 'Tài xế', ADMIN: 'Quản trị viên' } as Record<string, string>)[this.auth.role() ?? ''] ?? '');

  toggleGroup(label: string, event: Event): void {
    event.stopPropagation();
    this.openGroup.set(this.openGroup() === label ? null : label);
  }

  closeMenus(): void {
    this.openGroup.set(null);
    this.open.set(false);
  }

  @HostListener('document:click')
  @HostListener('document:keydown.escape')
  protected closeGroup(): void { this.openGroup.set(null); }

  logout(): void {
    this.sharing.stop();   // never keep sending a position after sign-out
    this.loggingOut.set(true);
    this.auth.logout().subscribe({ complete: () => this.loggingOut.set(false) });
  }
}
