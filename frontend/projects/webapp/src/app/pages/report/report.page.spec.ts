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
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ReportPage } from './report.page';

const REPORT = 'rest/v2/validations/abc/report?format=html';

describe('ReportPage', () => {
  let fixture: ComponentFixture<ReportPage>;
  let http: HttpTestingController;
  let location: Location;
  let replaceState: ReturnType<typeof vi.spyOn>;
  let create: ReturnType<typeof vi.fn>;
  let revoke: ReturnType<typeof vi.fn>;
  const originalCreate = URL.createObjectURL;
  const originalRevoke = URL.revokeObjectURL;

  beforeEach(() => {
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
          useValue: { snapshot: { paramMap: convertToParamMap({ id: 'abc' }), fragment: '/smf/1' } },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    vi.spyOn(TestBed.inject(Router), 'url', 'get').mockReturnValue('/result/abc/report');
    location = TestBed.inject(Location);
    replaceState = vi.spyOn(location, 'replaceState').mockImplementation(() => undefined);
    fixture = TestBed.createComponent(ReportPage);
    fixture.detectChanges();
  });

  afterEach(() => {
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

  it('ignoresTheFrameLoadBeforeTheReportIsSet', async () => {
    expect(el().textContent).toContain('Building the report');
    frame()?.dispatchEvent(new Event('load'));
    fixture.detectChanges();
    expect(el().textContent).toContain('Building the report');
  });

  it.each([
    [404, null, 'This result has expired or does not exist.'],
    [409, { message: 'The validation has not finished yet.' }, 'The validation has not finished yet.'],
    [503, null, 'The validation engine is not available. Please try again later.'],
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
  });

  it('cleansUp', async () => {
    await loadReport();
    const source = frame()!.contentWindow;
    fixture.destroy();
    expect(revoke).toHaveBeenCalledWith('blob:x');
    post('#/sme/3', source);
    expect(replaceState).not.toHaveBeenCalled();
  });
});
