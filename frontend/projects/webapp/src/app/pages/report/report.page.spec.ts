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
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MATERIAL_ANIMATIONS } from '@angular/material/core';
import { ActivatedRoute, Router, ParamMap, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ReportPage } from './report.page';

const REPORT = 'rest/v2/validations/abc/report?format=html';

describe('ReportPage', () => {
  let fixture: ComponentFixture<ReportPage>;
  let addSpy: MockInstance<typeof window.addEventListener>;
  let params: BehaviorSubject<ParamMap>;
  let http: HttpTestingController;
  let location: Location;
  let replaceState: MockInstance<Location['replaceState']>;
  let create: ReturnType<typeof vi.fn>;
  let revoke: ReturnType<typeof vi.fn>;
  const originalCreate = URL.createObjectURL;
  const originalRevoke = URL.revokeObjectURL;

  function setup(fragment: string | null = '/smf/1'): void {
    params = new BehaviorSubject(convertToParamMap({ id: 'abc' }));
    create = vi.fn(() => 'blob:x');
    revoke = vi.fn();
    URL.createObjectURL = create as unknown as typeof URL.createObjectURL;
    URL.revokeObjectURL = revoke as unknown as typeof URL.revokeObjectURL;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: MATERIAL_ANIMATIONS, useValue: { animationsDisabled: true } },
        {
          provide: ActivatedRoute,
          useValue: { paramMap: params, snapshot: { fragment } },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue('/result/abc/report');
    location = TestBed.inject(Location);
    replaceState = vi.spyOn(location, 'replaceState').mockImplementation(() => undefined);
    addSpy = vi.spyOn(window, 'addEventListener');
    fixture = TestBed.createComponent(ReportPage);
    fixture.detectChanges();
  }

  beforeEach(() => setup());

  afterEach(() => {
    vi.restoreAllMocks();
    URL.createObjectURL = originalCreate;
    URL.revokeObjectURL = originalRevoke;
  });

  const el = () => fixture.nativeElement as HTMLElement;
  const frame = () => el().querySelector('iframe');

  async function loadReport(): Promise<void> {
    http.expectOne((r) => r.url.endsWith('/validations/abc')).flush({ id: 'abc', fileName: 'my.mztab' });
    http.expectOne(REPORT).flush(new Blob(['<html></html>']));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function post(hash: string, source: unknown): void {
    window.dispatchEvent(
      new MessageEvent('message', {
        origin: 'null',
        source: source as MessageEventSource,
        data: { source: 'mztab-m-report', version: 1, type: 'route', hash },
      }),
    );
  }

  it('setsTheFrameToTheBlobAndFragment', async () => {
    await loadReport();
    const f = frame()!;
    expect(f.getAttribute('src')).toBe('blob:x#/smf/1');
    expect(f.getAttribute('sandbox')).toBe('allow-scripts allow-downloads allow-popups allow-popups-to-escape-sandbox');
    expect(f.getAttribute('title')).toBe('HTML report of my.mztab');
  });

  it('followsTheReportRoute', async () => {
    await loadReport();
    post('#/sme/3', frame()!.contentWindow);
    fixture.detectChanges();
    expect(replaceState).toHaveBeenCalledWith('/result/abc/report#/sme/3');
    const open = el().querySelector<HTMLAnchorElement>('[data-testid=open-report]')!;
    expect(open.getAttribute('href')).toMatch(/&disposition=inline#\/sme\/3$/);
    expect(el().querySelector<HTMLAnchorElement>('[data-testid=download-report]')!.getAttribute('href')).toBe(REPORT);
  });

  it('ignoresAForeignMessage', async () => {
    await loadReport();
    post('#/sme/3', window);
    expect(replaceState).not.toHaveBeenCalled();
  });

  it('leavesLoadingOnlyWhenTheReportFrameLoads', async () => {
    expect(frame()).toBeNull();
    expect(el().textContent).toContain('Building the report');
    expect(el().querySelector('mat-progress-bar')!.getAttribute('aria-label')).toBe('Building the report');
    await loadReport();
    expect(el().textContent).toContain('Building the report');
    frame()!.dispatchEvent(new Event('load'));
    fixture.detectChanges();
    expect(el().textContent).not.toContain('Building the report');
  });

  it('titlesTheFrameWithoutAFileNameAsPlainHtmlReport', async () => {
    http.expectOne((r) => r.url.endsWith('/validations/abc')).flush('x', { status: 500, statusText: 'x' });
    http.expectOne(REPORT).flush(new Blob(['<html></html>']));
    fixture.detectChanges();
    expect(frame()!.getAttribute('title')).toBe('HTML report');
  });

  it.each(['/x"onload=1', 'javascript:alert(1)'])('ignoresTheInvalidFragment %s', async (f) => {
    TestBed.resetTestingModule();
    setup(f);
    await loadReport();
    expect(frame()!.getAttribute('src')).toBe('blob:x');
    expect(el().querySelector('[data-testid=open-report]')!.getAttribute('href')).toBe(REPORT + '&disposition=inline');
  });

  it('cancelsTheRequestsOnDestroy', () => {
    const record = http.expectOne((r) => r.url.endsWith('/validations/abc'));
    const report = http.expectOne(REPORT);
    fixture.destroy();
    expect(record.cancelled).toBe(true);
    expect(report.cancelled).toBe(true);
    expect(create).not.toHaveBeenCalled();
  });

  it('followsTheRouteId', async () => {
    await loadReport();
    frame()!.dispatchEvent(new Event('load'));
    params.next(convertToParamMap({ id: 'def' }));
    fixture.detectChanges();
    expect(revoke).toHaveBeenCalledWith('blob:x');
    expect(frame()).toBeNull();
    expect(el().textContent).toContain('Building the report');
    http.expectOne((r) => r.url.endsWith('/validations/def')).flush({ id: 'def', fileName: 'other.mztab' });
    http.expectOne('rest/v2/validations/def/report?format=html').flush(new Blob(['<html></html>']));
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(frame()!.getAttribute('src')).toBe('blob:x'); // the fragment applied to the first load only
    expect(frame()!.getAttribute('title')).toBe('HTML report of other.mztab');
    expect(el().querySelector('[data-testid=download-report]')!.getAttribute('href')).toBe(
      'rest/v2/validations/def/report?format=html',
    );
  });

  it.each([
    [404, null, 'This result has expired or does not exist.'],
    [409, { message: 'The validation has not finished yet.' }, 'The validation has not finished yet.'],
    [503, null, 'The validation engine is not available. Please try again later.'],
    [503, { message: 'The validation engine is busy. Please try again shortly.' }, 'The validation engine is busy. Please try again shortly.'],
    [504, null, 'The report took too long to build.'],
    [504, { message: 'The report took too long to build.' }, 'The report took too long to build.'],
    [500, null, 'The report could not be built.'],
  ])('showsErrors %s', async (status, body, text) => {
    http.expectOne((r) => r.url.endsWith('/validations/abc')).flush({ id: 'abc', fileName: 'my.mztab' });
    http.expectOne(REPORT).flush(body ? new Blob([JSON.stringify(body)], { type: 'application/json' }) : new Blob([]), {
      status,
      statusText: 'x',
    });
    await fixture.whenStable();
    fixture.detectChanges();
    expect(el().textContent).toContain(text);
    expect(frame()).toBeNull();
    expect(el().querySelector('[data-testid=open-report]')).toBeNull();
    expect(el().querySelector('[data-testid=download-report]')).toBeNull();
    expect(el().querySelector('[data-testid=back-to-result]')).not.toBeNull();
    const home = el().querySelector('[data-testid=back-home]');
    if (status === 404) expect(home!.getAttribute('href')).toBe('/');
    else expect(home).toBeNull();
  });

  it('cleansUp', async () => {
    const remove = vi.spyOn(window, 'removeEventListener');
    await loadReport();
    const source = frame()!.contentWindow;
    fixture.destroy();
    const removed = remove.mock.calls.find((c: unknown[]) => c[0] === 'message');
    expect(removed).toBeDefined();
    const added = addSpy.mock.calls.find((c: unknown[]) => c[0] === 'message');
    expect(removed![1]).toBe(added![1]);
    expect(revoke).toHaveBeenCalledWith('blob:x');
    post('#/sme/3', source);
    expect(replaceState).not.toHaveBeenCalled();
  });
});
