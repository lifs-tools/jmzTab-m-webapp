import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ViewportScroller } from '@angular/common';
import { TestBed } from '@angular/core/testing';
import { provideRouter, Router } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';

import { LineCodes } from '../../api/models/line-codes';
import { CodesPage, templateParts } from './codes.page';

const LINES: LineCodes[] = [
  {
    line: '2.0',
    validator: 'jmzTab-m 1.0.x',
    codes: [
      {
        typeCode: 'Error-1012',
        code: 1012,
        level: 'Error',
        keyword: 'ParamList',
        category: 'Format',
        message: 'Invalid parameter "{0}" in "{1}".',
        cause: 'A parameter has four parts.',
        fix: 'Write "{1}" as [CV, accession, name, value].',
        problems: [{ id: 'empty-parameter', title: 'Empty parameter' }],
      },
      {
        typeCode: 'Error-2073',
        code: 2073,
        level: 'Error',
        keyword: 'MzTab21Content',
        category: 'Logical',
        message: 'The file declares mzTab-M {0}, but uses {1}.',
        cause: 'jmzTab-m 1.0.x validates mzTab-M 2.0.',
        fix: 'Declare 2.1.0-M.',
        problems: [],
      },
      {
        typeCode: 'Warn-1045',
        code: 1045,
        level: 'Warn',
        keyword: 'TrailingEmptyCells',
        category: 'Format',
        message: 'The line ends with {0} empty cell(s).',
        cause: 'Tabs after the last value.',
        fix: 'Remove the tabs.',
        problems: [],
      },
      {
        typeCode: 'Info-3000',
        code: 3000,
        level: 'Info',
        keyword: 'OnlyTwoZero',
        category: 'CrossCheck',
        message: 'Only on 2.0.',
        cause: 'Because.',
        fix: 'Nothing.',
        problems: [],
      },
    ],
  },
  {
    line: '2.1',
    validator: 'jmzTab-m 2.1.x',
    codes: [
      {
        typeCode: 'Error-1012',
        code: 1012,
        level: 'Error',
        keyword: 'ParamList',
        category: 'Format',
        message: 'Invalid parameter "{0}" in "{1}".',
        cause: 'A parameter has four parts.',
        fix: 'Write "{1}" as [CV, accession, name, value].',
        problems: [{ id: 'empty-parameter', title: 'Empty parameter' }],
      },
      {
        typeCode: 'Info-1045',
        code: 1045,
        level: 'Info',
        keyword: 'TrailingEmptyCells',
        category: 'Format',
        message: 'The line ends with {0} empty cell(s).',
        cause: 'Tabs after the last value.',
        fix: 'Remove the tabs.',
        problems: [],
      },
      {
        typeCode: 'Info-2073',
        code: 2073,
        level: 'Info',
        keyword: 'ProfileMSFDeclared',
        category: 'Logical',
        message: 'The profile "M+S+F" is discouraged.',
        cause: 'Permitted but discouraged.',
        fix: 'Declare M+S+F+E.',
        problems: [],
      },
    ],
  },
];

describe('templateParts', () => {
  it('splits a text at its placeholders, numbering them from 1', () => {
    expect(templateParts('Invalid "{0}" in "{1}".')).toEqual([
      { text: 'Invalid "' },
      { placeholder: 1 },
      { text: '" in "' },
      { placeholder: 2 },
      { text: '".' },
    ]);
  });

  it('keeps a text without placeholders whole', () => {
    expect(templateParts('Remove the tabs.')).toEqual([{ text: 'Remove the tabs.' }]);
  });
});

describe('CodesPage', () => {
  let scrolledTo: string[];

  async function open(url: string, answer: LineCodes[] | 'error' = LINES) {
    scrolledTo = [];
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: 'docs/codes', component: CodesPage }]),
      ],
    });
    vi.spyOn(TestBed.inject(ViewportScroller), 'scrollToAnchor').mockImplementation((a) => {
      scrolledTo.push(a);
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    const req = TestBed.inject(HttpTestingController).expectOne((r) =>
      r.url.endsWith('rest/v2/error-codes'),
    );
    if (answer === 'error') req.flush('boom', { status: 500, statusText: 'Server Error' });
    else req.flush(answer);
    harness.detectChanges();
    await harness.fixture.whenStable();
    harness.detectChanges();
    return { harness, el: harness.routeNativeElement as HTMLElement };
  }

  const ids = (el: HTMLElement) => Array.from(el.querySelectorAll('article[id]')).map((a) => a.id);

  it('lists the 2.0 codes by default, errors first, each with its anchor, texts and validator', async () => {
    const { el } = await open('/docs/codes');
    expect(ids(el)).toEqual(['Error-1012', 'Error-2073', 'Warn-1045', 'Info-3000']);
    expect(el.textContent).toContain('jmzTab-m 1.0.x');
    const article = el.querySelector('article#Error-2073') as HTMLElement;
    expect(article.querySelector('h3')?.textContent).toContain('Error-2073');
    expect(article.textContent).toContain('MzTab21Content');
    expect(article.textContent).toContain('Logical');
    expect(article.textContent).toContain('jmzTab-m 1.0.x validates mzTab-M 2.0.');
    expect(article.textContent).toContain('Declare 2.1.0-M.');
    const headings = Array.from(el.querySelectorAll('h2')).map((h) => h.textContent?.trim());
    expect(headings).toEqual(['Errors (2)', 'Warnings (1)', 'Information (1)']);
  });

  it('shows the placeholders of a message as values from the file', async () => {
    const { el } = await open('/docs/codes');
    const vars = el.querySelectorAll('article#Error-1012 .message var');
    expect(Array.from(vars).map((v) => v.textContent?.trim())).toEqual(['value 1', 'value 2']);
  });

  it('shows the line named in the address', async () => {
    const { el } = await open('/docs/codes?line=2.1');
    expect(ids(el)).toEqual(['Error-1012', 'Info-1045', 'Info-2073']);
    expect(el.textContent).toContain('jmzTab-m 2.1.x');
  });

  it('switches the line with the toggle and keeps it in the address', async () => {
    const { el, harness } = await open('/docs/codes');
    const toggle = Array.from(el.querySelectorAll('mat-button-toggle button')).find((b) =>
      b.textContent?.includes('2.1'),
    ) as HTMLButtonElement;
    toggle.click();
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(TestBed.inject(Router).url).toBe('/docs/codes?line=2.1');
    expect(ids(el)).toEqual(['Error-1012', 'Info-1045', 'Info-2073']);
  });

  it('links a code to the common problems that explain it', async () => {
    const { el } = await open('/docs/codes');
    const link = el.querySelector('article#Error-1012 a.problem') as HTMLAnchorElement;
    expect(link.textContent?.trim()).toBe('Empty parameter');
    expect(link.getAttribute('href')).toBe('/docs/problems#empty-parameter');
  });

  it('says where the other line differs: another meaning, another level, or no such code', async () => {
    const { el } = await open('/docs/codes');
    const other = (id: string) =>
      el.querySelector(`article#${id} .other-line`)?.textContent?.replace(/\s+/g, ' ');
    expect(other('Error-2073')).toContain(
      'In mzTab-M 2.1, code 2073 is ProfileMSFDeclared (Info-2073)',
    );
    expect(other('Warn-1045')).toContain('In mzTab-M 2.1, this is Info-1045');
    expect(other('Info-3000')).toContain('The mzTab-M 2.1 validator does not report code 3000');
    expect(other('Error-1012')).toBeUndefined();
  });

  it('narrows the list to the codes whose code, name or texts contain the search', async () => {
    const { el, harness } = await open('/docs/codes');
    const input = el.querySelector('input[type=search]') as HTMLInputElement;
    input.value = 'tabs';
    input.dispatchEvent(new Event('input'));
    harness.detectChanges();
    expect(ids(el)).toEqual(['Warn-1045']);
    input.value = '2073';
    input.dispatchEvent(new Event('input'));
    harness.detectChanges();
    expect(ids(el)).toEqual(['Error-2073']);
    input.value = 'nothing like this';
    input.dispatchEvent(new Event('input'));
    harness.detectChanges();
    expect(ids(el)).toEqual([]);
    expect(el.textContent).toContain('No code matches');
  });

  it('scrolls to the code named in the address once the list is there', async () => {
    await open('/docs/codes?line=2.0#Warn-1045');
    expect(scrolledTo).toContain('Warn-1045');
  });

  it('says so when the codes cannot be loaded', async () => {
    const { el } = await open('/docs/codes', 'error');
    expect(el.querySelector('[role=status]')?.textContent).toContain('could not be loaded');
  });
});
