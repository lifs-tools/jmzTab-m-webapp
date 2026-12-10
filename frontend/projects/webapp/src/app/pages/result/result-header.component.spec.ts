import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatTooltip } from '@angular/material/tooltip';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { signal } from '@angular/core';

import { AppInfoDto } from '../../api/models/app-info-dto';
import { AppInfoStore } from '../../core/app-info.store';

import { ValidationRecord } from '../../api/models/validation-record';
import { ResultHeaderComponent } from './result-header.component';

const ENGINE = 'mzTab-M 2.1 · jmzTab-m 2.1.0 (build 2026-10-30T12:00:00Z)';
const RECORD: ValidationRecord = {
  id: 'abc',
  fileName: 'profile-mf.mzTab',
  status: 'FINISHED',
  outcome: 'PASSED',
  level: 'INFO',
  maxErrors: 100,
  mzTabVersion: '2.1.0-M',
  engine: ENGINE,
  defaultVersionApplied: false,
  validationProfile: { kind: 'CATALOG', id: 'mztab-m-2.1-default', version: '1.0.0' },
};

describe('ResultHeaderComponent', () => {
  let fixture: ComponentFixture<ResultHeaderComponent>;

  const HTML_INFO = { defaultLine: '2.1', engines: [{ line: '2.1', available: true, htmlReport: true }] } as unknown as AppInfoDto;

  async function render(record: ValidationRecord, info?: AppInfoDto) {
    await TestBed.configureTestingModule({
      imports: [ResultHeaderComponent],
      providers: [provideRouter([]), { provide: AppInfoStore, useValue: { info: signal(info) } }],
    }).compileComponents();
    fixture = TestBed.createComponent(ResultHeaderComponent);
    fixture.componentRef.setInput('record', record);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  const badges = (el: HTMLElement) =>
    Array.from(el.querySelectorAll('.lifs-badge')).map((b) => b.textContent?.trim());
  const tooltipOf = (testid: string) =>
    fixture.debugElement.query(By.css(`[data-testid=${testid}]`))?.injector.get(MatTooltip).message;

  it('shows the engine label as tooltip and the default-version badge', async () => {
    const el = await render({ ...RECORD, defaultVersionApplied: true, mzTabVersion: '2.0.0-M' });
    expect(badges(el)).toEqual([
      'mzTab-M 2.0.0-M',
      'default version',
      'mztab-m-2.1-default · v1.0.0',
      'level Info · max 100',
    ]);
    expect(tooltipOf('version-badge')).toBe(ENGINE);
    const badge = el.querySelector<HTMLElement>('[data-testid=version-badge]')!;
    expect(badge.getAttribute('tabindex')).toBe('0');
  });

  it('shows no default-version badge when the file declares its version', async () => {
    const el = await render(RECORD);
    expect(badges(el)).not.toContain('default version');
    expect(tooltipOf('version-badge')).toBe(ENGINE);
  });

  it('puts the engine label on the default-version badge when no version is known', async () => {
    const el = await render({ ...RECORD, mzTabVersion: undefined, defaultVersionApplied: true });
    expect(el.querySelector('[data-testid=version-badge]')).toBeNull();
    expect(badges(el)[0]).toBe('default version');
    expect(tooltipOf('default-version-badge')).toBe(ENGINE);
  });

  it('has no tooltip for records without an engine', async () => {
    const el = await render({ ...RECORD, engine: null });
    expect(tooltipOf('version-badge')).toBe('');
    expect(el.querySelector('[data-testid=version-badge]')!.hasAttribute('tabindex')).toBe(false);
  });

  it('links the resolution report download', async () => {
    const el = await render(RECORD);
    const link = el.querySelector<HTMLAnchorElement>('[data-testid=resolution-report]')!;
    expect(link.textContent).toContain('Download resolution report');
    expect(link.getAttribute('href')).toBe('rest/v2/validations/abc/report?format=md');
  });

  it('offers no resolution report while the validation is running', async () => {
    const el = await render({ ...RECORD, status: 'RUNNING' });
    expect(el.querySelector('[data-testid=resolution-report]')).toBeNull();
  });

  it('offers Fix this file once the result is final', async () => {
    const el = await render(RECORD);
    const fix = el.querySelector<HTMLAnchorElement>('[data-testid=fix-this-file]')!;
    expect(fix.textContent?.trim()).toBe('Fix this file');
    expect(fix.getAttribute('href')).toBe('/edit/abc');
  });

  it('offers Fix this file for a failed run only when it has messages', async () => {
    const failed = { ...RECORD, status: 'FAILED' as const };
    expect((await render({ ...failed, messages: [] })).querySelector('[data-testid=fix-this-file]')).toBeNull();
    TestBed.resetTestingModule();
    const el = await render({ ...failed, messages: [{ category: 'format', code: 'x', message: 'y' }] });
    expect(el.querySelector('[data-testid=fix-this-file]')).toBeTruthy();
    TestBed.resetTestingModule();
    expect((await render({ ...RECORD, status: 'RUNNING' })).querySelector('[data-testid=fix-this-file]')).toBeNull();
  });

  it('offers the HTML report in the menu and as a view link when the engine supports it', async () => {
    const el = await render(RECORD, HTML_INFO);
    const view = el.querySelector<HTMLAnchorElement>('[data-testid=view-html-report]')!;
    expect(view.getAttribute('href')).toBe('/result/abc/report');
    el.querySelector<HTMLButtonElement>('button[aria-haspopup=menu]')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    const item = Array.from(document.querySelectorAll<HTMLAnchorElement>('a[mat-menu-item]')).find(
      (a) => a.textContent?.trim() === 'HTML report',
    )!;
    expect(item.getAttribute('href')).toBe('rest/v2/validations/abc/report?format=html');
  });

  it('offers no HTML report without the capability', async () => {
    const el = await render(RECORD);
    expect(el.querySelector('[data-testid=view-html-report]')).toBeNull();
    el.querySelector<HTMLButtonElement>('button[aria-haspopup=menu]')!.click();
    fixture.detectChanges();
    await fixture.whenStable();
    const texts = Array.from(document.querySelectorAll('a[mat-menu-item]')).map((a) => a.textContent?.trim());
    expect(texts).toEqual(['CSV', 'JSON']);
  });
});
