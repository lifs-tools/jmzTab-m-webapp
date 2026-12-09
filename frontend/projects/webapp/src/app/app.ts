import { ChangeDetectionStrategy, Component, DOCUMENT, effect, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import {
  ActivatedRouteSnapshot,
  NavigationCancel,
  NavigationEnd,
  NavigationError,
  Router,
  RouterOutlet,
} from '@angular/router';
import { filter, map } from 'rxjs';

import { AppInfoStore } from './core/app-info.store';
import { MatomoService } from './core/matomo.service';
import { AppBarComponent } from './shell/app-bar.component';
import { SiteFooterComponent } from './shell/site-footer.component';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, AppBarComponent, SiteFooterComponent],
  templateUrl: './app.html',
  styleUrl: './app.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class App {
  private readonly document = inject(DOCUMENT);
  private readonly router = inject(Router);
  /**
   * The deepest active route's `hideFooter` data (full-viewport pages such as the HTML report). The
   * footer stays out until the first NavigationEnd, so that a cold load of such a page does not flash it.
   */
  protected readonly hideFooter = toSignal(
    this.router.events.pipe(
      filter(
        (e) =>
          e instanceof NavigationEnd ||
          e instanceof NavigationCancel ||
          e instanceof NavigationError,
      ),
      // a failed or cancelled navigation settles too: the footer shows unless the current route hides it
      map(() => {
        let r: ActivatedRouteSnapshot = this.router.routerState.snapshot.root;
        while (r.firstChild) r = r.firstChild;
        return r.data['hideFooter'] === true;
      }),
    ),
    { initialValue: true },
  );

  constructor() {
    const appInfo = inject(AppInfoStore);
    const matomo = inject(MatomoService);
    effect(() => {
      const info = appInfo.info();
      if (info) {
        matomo.init(info.analytics ?? null);
      }
    });
  }

  protected skipToMain(event: Event): void {
    event.preventDefault();
    this.document.getElementById('main')?.focus();
  }
}
