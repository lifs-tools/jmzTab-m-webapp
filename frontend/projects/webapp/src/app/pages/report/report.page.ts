/*
 * Copyright 2026 LIFS Tools Consortium.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
import { Location } from '@angular/common';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { EMPTY, Observable, catchError, distinctUntilChanged, from, map, merge, switchMap, tap } from 'rxjs';

import { ValidationsService } from '../../api/services/validations.service';
import { quietRequest } from '../../core/http-error.interceptor';
import { ROUTE_HASH, routeFromMessage } from './report-bridge';

type View = 'loading' | 'ready' | 'error';

/**
 * The HTML report of a validation in a sandboxed frame; the report's own route is mirrored into this page's URL.
 * The frame loads the report from its server URL, not from a blob URL: a sandboxed document at a blob URL cannot
 * change its own fragment in WebKit and Firefox, so none of the report's links would navigate there.
 */
@Component({
  selector: 'app-report-page',
  imports: [MatButtonModule, MatProgressBarModule, RouterLink],
  templateUrl: './report.page.html',
  styleUrl: './report.page.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReportPage {
  private readonly http = inject(HttpClient);
  private readonly api = inject(ValidationsService);
  private readonly router = inject(Router);
  private readonly location = inject(Location);
  private readonly sanitizer = inject(DomSanitizer);
  private readonly route = inject(ActivatedRoute);
  private readonly frame = viewChild<ElementRef<HTMLIFrameElement>>('frame');

  protected readonly id = signal('');
  protected readonly view = signal<View>('loading');
  protected readonly src = signal<SafeResourceUrl | null>(null);
  protected readonly fileName = signal('');
  protected readonly error = signal('');
  protected readonly notFound = signal(false);
  private readonly fragment = signal<string | null>(null);

  protected readonly reportUrl = computed(() => `rest/v2/validations/${this.id()}/report?format=html`);
  protected readonly newTabUrl = computed(() => {
    const f = this.fragment();
    return `${this.reportUrl()}&disposition=inline${f ? '#' + f : ''}`;
  });

  private destroyed = false;
  private first = true;

  constructor() {
    // Before the frame has a src, so the report's initial-render post is not missed.
    const onMessage = (event: MessageEvent): void => {
      if (this.destroyed) return;
      const hash = routeFromMessage(event, this.frame()?.nativeElement.contentWindow ?? null);
      if (hash === null) return;
      this.fragment.set(hash.slice(1));
      this.location.replaceState(this.router.url.split('#')[0] + hash);
    };
    window.addEventListener('message', onMessage);
    inject(DestroyRef).onDestroy(() => {
      this.destroyed = true;
      window.removeEventListener('message', onMessage);
    });

    // Angular reuses this component between /result/a/report and /result/b/report; switchMap cancels the old requests.
    this.route.paramMap
      .pipe(
        map((p) => p.get('id') ?? ''),
        distinctUntilChanged(),
        switchMap((id) => this.load(id)),
        takeUntilDestroyed(),
      )
      .subscribe();
  }

  /** The iframe's load event; the initial about:blank load (no src yet) does not end the loading state. */
  protected loaded(): void {
    if (this.src() === null || this.destroyed) return;
    this.view.set('ready');
  }

  private load(id: string): Observable<unknown> {
    this.id.set(id);
    this.view.set('loading');
    this.src.set(null);
    this.fileName.set('');
    this.error.set('');
    this.notFound.set(false);
    // The fragment of the address applies to the first load only, and only when it is a route of the report.
    const initial = this.first ? this.route.snapshot.fragment : null;
    this.first = false;
    this.fragment.set(initial !== null && ROUTE_HASH.test('#' + initial) ? initial : null);

    const record$ = this.api.getValidation({ id }, quietRequest()).pipe(
      tap((record) => this.fileName.set(record.fileName ?? '')),
      catchError(() => EMPTY), // the bar just lacks the file name; the report request reports real failures
    );
    // The server builds the report once and keeps it, so the frame's own request for it is served from the store;
    // this one tells the page whether there is a report, or which error to show instead of the frame.
    const report$ = this.http
      .get(`rest/v2/validations/${id}/report?format=html`, { responseType: 'blob', context: quietRequest() })
      .pipe(
        tap(() => this.show(id)),
        catchError((err: unknown) => from(this.fail(id, err))),
      );
    return merge(record$, report$);
  }

  private show(id: string): void {
    if (this.destroyed) return;
    const f = this.fragment();
    const url = `rest/v2/validations/${id}/report?format=html&disposition=inline${f ? '#' + f : ''}`;
    this.src.set(this.sanitizer.bypassSecurityTrustResourceUrl(url));
  }

  private async fail(id: string, err: unknown): Promise<void> {
    const status = err instanceof HttpErrorResponse ? err.status : 0;
    let text = 'The report could not be built.';
    let missing = false;
    if (status === 404) {
      missing = true;
      text = 'This result has expired or does not exist.';
    } else if (status === 503 || status === 504) {
      // the server says which: busy, not available, or too slow for this file
      text =
        (await serverMessage(err as HttpErrorResponse)) ??
        (status === 503
          ? 'The validation engine is not available. Please try again later.'
          : 'The report took too long to build.');
    } else if (status === 409) {
      text = (await serverMessage(err as HttpErrorResponse)) ?? text;
    }
    if (this.destroyed || this.id() !== id) return;
    this.notFound.set(missing);
    this.error.set(text);
    this.view.set('error');
  }
}

/** The `message` of the server's JSON error body, which arrives as a Blob for a blob request. */
async function serverMessage(err: HttpErrorResponse): Promise<string | null> {
  try {
    const body: unknown = err.error instanceof Blob ? JSON.parse(await err.error.text()) : err.error;
    const m = (body as { message?: unknown } | null)?.message;
    return typeof m === 'string' && m ? m : null;
  } catch {
    return null;
  }
}
