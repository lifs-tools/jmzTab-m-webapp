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
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';

import { ValidationsService } from '../../api/services/validations.service';
import { quietRequest } from '../../core/http-error.interceptor';
import { routeFromMessage } from './report-bridge';

type View = 'loading' | 'ready' | 'error';

/** The HTML report of a validation in a sandboxed frame; the report's own route is mirrored into this page's URL. */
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
  private readonly frame = viewChild<ElementRef<HTMLIFrameElement>>('frame');

  protected readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id') ?? '';
  private readonly initialFragment = inject(ActivatedRoute).snapshot.fragment;

  protected readonly view = signal<View>('loading');
  protected readonly src = signal<SafeResourceUrl | null>(null);
  protected readonly fileName = signal('');
  protected readonly error = signal('');
  protected readonly notFound = signal(false);
  private readonly fragment = signal<string | null>(this.initialFragment);

  protected readonly reportUrl = `rest/v2/validations/${this.id}/report?format=html`;
  protected readonly newTabUrl = computed(() => {
    const f = this.fragment();
    return `${this.reportUrl}&disposition=inline${f ? '#' + f : ''}`;
  });

  private blobUrl: string | null = null;
  private destroyed = false;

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
      this.revoke();
    });

    this.api.getValidation({ id: this.id }, quietRequest()).subscribe({
      next: (record) => this.fileName.set(record.fileName ?? ''),
      error: () => undefined, // the bar just lacks the file name; the report request reports real failures
    });
    this.http.get(this.reportUrl, { responseType: 'blob', context: quietRequest() }).subscribe({
      next: (blob) => this.show(blob),
      error: (err: unknown) => void this.fail(err),
    });
  }

  /** The iframe's load event; the initial about:blank load (no src yet) does not end the loading state. */
  protected loaded(): void {
    if (this.src() === null || this.destroyed) return;
    this.view.set('ready');
  }

  private show(blob: Blob): void {
    if (this.destroyed) return;
    this.revoke();
    this.blobUrl = URL.createObjectURL(new Blob([blob], { type: 'text/html' }));
    const f = this.fragment();
    this.src.set(this.sanitizer.bypassSecurityTrustResourceUrl(this.blobUrl + (f ? '#' + f : '')));
  }

  private revoke(): void {
    if (this.blobUrl) URL.revokeObjectURL(this.blobUrl);
    this.blobUrl = null;
  }

  private async fail(err: unknown): Promise<void> {
    const status = err instanceof HttpErrorResponse ? err.status : 0;
    let text = 'The report could not be built.';
    if (status === 404) {
      this.notFound.set(true);
      text = 'This result has expired or does not exist.';
    } else if (status === 503) {
      text = 'The validation engine is not available. Please try again later.';
    } else if (status === 409) {
      text = (await serverMessage(err as HttpErrorResponse)) ?? text;
    }
    if (this.destroyed) return;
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
