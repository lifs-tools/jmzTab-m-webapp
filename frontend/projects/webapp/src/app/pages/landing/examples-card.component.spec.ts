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
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { ExampleDto } from '../../api/models/example-dto';
import { ValidationProfile } from '../../api/models/validation-profile';
import { ExamplesCardComponent } from './examples-card.component';

const EXAMPLES: ExampleDto[] = [
  {
    id: 'lip',
    name: 'lipidomics-example.mzTab',
    section: 'example',
    focus: 'Lipidomics',
    mzTabVersion: '2.0.0-M',
    uri: 'https://example.org/lip.mzTab',
  },
  {
    id: 'mf21',
    name: 'official-profile-mf.mztab',
    section: 'example',
    mzTabVersion: '2.1.0-M',
    uri: 'https://example.org/mf21.mztab',
  },
  {
    id: 'map',
    name: 'mapping.xml',
    section: 'mapping',
    description: 'A mapping',
    mzTabVersion: '2.0.0-M',
    uri: 'https://example.org/map.xml',
  },
];

const PROFILES: ValidationProfile[] = [
  { id: 'mztab-m-2.0-default', version: '1.1.0', title: '2.0 rules', mzTabVersions: ['2.0.0-M'] },
  { id: 'mztab-m-2.1-default', version: '1.0.0', title: '2.1 rules', mzTabVersions: ['2.1.0-M'] },
];

describe('ExamplesCardComponent', () => {
  async function render(line: string | null, examples: ExampleDto[] = EXAMPLES) {
    await TestBed.configureTestingModule({
      imports: [ExamplesCardComponent],
      providers: [provideRouter([])],
    }).compileComponents();
    const fixture = TestBed.createComponent(ExamplesCardComponent);
    fixture.componentRef.setInput('examples', examples);
    fixture.componentRef.setInput('profiles', PROFILES);
    fixture.componentRef.setInput('line', line);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  const texts = (el: HTMLElement, selector: string) =>
    Array.from(el.querySelectorAll(selector)).map((a) => a.textContent?.trim());
  const exampleLinks = (el: HTMLElement) => texts(el, 'ul.examples:first-of-type .example__text a');
  const mappingLinks = (el: HTMLElement) => texts(el, 'ul.mappings .example__text a');

  it('shows the example files of the line, at most 6', async () => {
    const many: ExampleDto[] = Array.from({ length: 8 }, (_, i) => ({
      id: `e${i}`,
      name: `file-${i}.mzTab`,
      section: 'example',
      mzTabVersion: '2.0.0-M',
      uri: `https://example.org/${i}`,
    }));
    const el = await render('2.0', [...many, ...EXAMPLES]);
    expect(exampleLinks(el)).toHaveLength(6);
    expect(exampleLinks(el)).not.toContain('official-profile-mf.mztab');
  });

  it('lists the catalog mapping file of the line before the external ones, both as downloads', async () => {
    const el = await render('2.0');
    expect(mappingLinks(el)).toEqual(['2.0 rules', 'mapping.xml']);
    const first = el.querySelector<HTMLAnchorElement>('ul.mappings a')!;
    expect(first.getAttribute('href')).toMatch(/rest\/v2\/validation-profiles\/mztab-m-2\.0-default\/1\.1\.0\/mapping$/);
    expect(first.hasAttribute('download')).toBe(true);
    expect(el.querySelectorAll('ul.mappings button')).toHaveLength(0);
  });

  it('lists only the 2.1 rules for 2.1', async () => {
    const el = await render('2.1');
    expect(mappingLinks(el)).toEqual(['2.1 rules']);
    expect(exampleLinks(el)).toEqual(['official-profile-mf.mztab']);
  });

  it('names the line in the title', async () => {
    expect((await render('2.1')).querySelector('#examples-title')?.textContent?.trim()).toBe(
      'Example files · mzTab-M 2.1',
    );
    TestBed.resetTestingModule();
    expect((await render(null)).querySelector('#examples-title')?.textContent?.trim()).toBe('Example files');
  });

  it('shows all lines while the line is unknown', async () => {
    const el = await render(null);
    expect(exampleLinks(el)).toEqual(['lipidomics-example.mzTab', 'official-profile-mf.mztab']);
  });
});
