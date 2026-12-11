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
import { expect, test } from '@playwright/test';
import { readFileSync } from 'node:fs';
import { basename } from 'node:path';

import {
  MZTAB_20,
  MZTAB_21,
  NO_VERSION,
  awaitEnd,
  chooseFile,
  chooseNoProfile,
  submitAndAwaitResult,
} from './helpers';

/**
 * mzTab-M 2.0 and 2.1 side by side: both engines must be running (scripts/run-dev-stack.sh, or
 * the e2e job in .github/workflows/maven.yml).
 */

test('the landing page opens on the 2.1 tab and switches to 2.0', async ({ page }) => {
  await page.goto('');
  await expect(page.getByRole('tab', { name: 'mzTab-M 2.1' })).toHaveAttribute('aria-selected', 'true');
  const card = page.locator('app-examples-card');
  await expect(card).toContainText('manual_null_null_lipidomics_v2.1.mztab');
  await expect(card).toContainText('mzTab-M 2.1 default rules');

  await page.getByRole('tab', { name: 'mzTab-M 2.0' }).click();
  await expect(page.getByRole('tab', { name: 'mzTab-M 2.0' })).toHaveAttribute('aria-selected', 'true');
  await expect(card).toContainText('lipidomics-example.mzTab');
  await expect(card).toContainText('mzTab_2_0-M_mapping.xml');
  await expect(card).not.toContainText('manual_null_null_lipidomics_v2.1.mztab');
});

test('a 2.1 file is validated by the 2.1 engine', async ({ page, request }) => {
  await page.goto('');
  await chooseFile(page, MZTAB_21);
  await expect(page.getByTestId('version-badge')).toHaveText('mzTab-M 2.1');
  await expect(page.getByTestId('profile-select')).toContainText('mzTab-M 2.1 default rules');
  await expect(page.getByTestId('version-callout')).toHaveCount(0);
  await chooseNoProfile(page);
  const id = await submitAndAwaitResult(page);

  const badge = page.getByTestId('version-badge');
  await expect(badge).toHaveText('mzTab-M 2.1.0-M');
  await badge.hover();
  // MatTooltip has no tooltip role; screen readers get the label through aria-describedby
  await expect(page.locator('.mat-mdc-tooltip')).toContainText('jmzTab-m 2.1');
  await expect(page.getByTestId('default-version-badge')).toHaveCount(0);
  await request.delete(`rest/v2/validations/${id}`);
});

test('a 2.0 example and a 2.1 example validate', async ({ page, request }) => {
  await page.goto('examples');
  const filter = page.getByRole('radiogroup', { name: 'mzTab-M version' });
  await filter.getByRole('radio', { name: '2.1', exact: true }).click();
  const files = page.getByTestId('example-files');
  await expect(files.getByTestId('version').first()).toBeVisible();
  // retried until the filter has applied: reading the texts at once raced it under parallel load
  await expect(files.getByTestId('version').filter({ hasNotText: /^\s*mzTab-M 2\.1\.0-M\s*$/ })).toHaveCount(0);

  // Through the API with structural validation only, so no OLS lookups; the files come from GitHub.
  const examples = (await (await request.get('rest/v2/examples')).json()) as {
    id: string;
    name: string;
    section: string;
    mzTabVersion?: string;
  }[];
  const expected: [string, RegExp][] = [
    ['2.0.0-M', /jmzTab-m 1\.0/],
    ['2.1.0-M', /jmzTab-m 2\.1/],
  ];
  for (const [version, engine] of expected) {
    const example = examples.find((e) => e.section === 'example' && e.mzTabVersion === version);
    expect(example, `an example of mzTab-M ${version}`).toBeTruthy();
    const response = await request.post(`rest/v2/examples/${example!.id}/validations`, {
      data: { level: 'INFO', maxErrors: 100, validationProfile: null },
    });
    expect(response.status()).toBe(202);
    const record = await awaitEnd(request, (await response.json()).id);
    expect(record.status, `${example!.name}: ${record.failureReason ?? ''}`).toBe('FINISHED');
    expect(record.mzTabVersion).toBe(version);
    expect(record.engine).toMatch(engine);
    await request.delete(`rest/v2/validations/${record.id}`);
  }
});

test('a catalog profile of the other version is rejected', async ({ request }) => {
  const response = await request.post('rest/v2/validations', {
    multipart: {
      file: {
        name: 'profile-mf-2.1.mzTab',
        mimeType: 'text/plain',
        buffer: readFileSync(MZTAB_21),
      },
      level: 'INFO',
      validationProfile: 'mztab-m-2.0-default',
    },
  });
  expect(response.status()).toBe(400);
  expect((await response.json()).message).toMatch(
    /^The validation profile mztab-m-2\.0-default \S+ applies to mzTab-M 2\.0, but the file is validated as mzTab-M 2\.1\.$/,
  );
});

test('a file without version shows the default-version badge', async ({ page, request }) => {
  const info = (await (await request.get('rest/v2/app-info')).json()) as { defaultLine: string };
  await page.goto('');
  await chooseFile(page, NO_VERSION);
  await expect(page.getByTestId('version-badge')).toHaveText(
    `No version declared · validated as mzTab-M ${info.defaultLine}`,
  );
  await chooseNoProfile(page);
  const id = await submitAndAwaitResult(page);

  await expect(page.getByTestId('default-version-badge')).toHaveText('default version');
  await request.delete(`rest/v2/validations/${id}`);
});

test('the HTML report of a 2.1 file opens in a frame and follows its navigation @report', async ({ page, request }) => {
  await page.goto('');
  await chooseFile(page, MZTAB_21);
  await chooseNoProfile(page);
  const id = await submitAndAwaitResult(page);

  await page.getByTestId('view-html-report').click();
  await expect(page).toHaveURL(new RegExp(`/mztabvalidator/result/${id}/report$`));
  const report = page.frameLocator('iframe');
  await expect(report.getByRole('tab', { name: 'Overview' })).toHaveAttribute('aria-selected', 'true');

  // a link of the overview navigates in the frame, and the page URL follows (WebKit and Firefox did not let a
  // report at a blob URL change its own fragment, so such links did nothing there)
  const link = report.locator('a[href^="#/mtd/"]').first();
  const target = (await link.getAttribute('href'))!;
  await link.click();
  await expect(page).toHaveURL(new RegExp(`/report${target.replaceAll('/', '\\/')}$`));
  await expect(report.getByRole('tab', { name: 'Metadata' })).toHaveAttribute('aria-selected', 'true');

  // a row of the features table opens its detail; the report's route follows into the page URL
  const features = report.getByRole('tab', { name: /^Features/ });
  await features.click();
  await expect(features).toHaveAttribute('aria-selected', 'true');
  await report.locator('tbody tr').first().click();
  await expect(page).toHaveURL(/\/report#\/smf\/\d+$/);
  const smf = /#\/smf\/(\d+)$/.exec(page.url())![1];
  await expect(report.getByRole('heading', { name: `SMF ${smf}` })).toBeVisible();

  // the browser's back button leaves the detail, forward returns to it
  await page.goBack({ waitUntil: 'commit' });
  await expect(report.getByRole('heading', { name: `SMF ${smf}` })).toHaveCount(0);
  await expect(page).not.toHaveURL(/\/report#\/smf\/\d+$/);
  await page.goForward({ waitUntil: 'commit' });
  await expect(report.getByRole('heading', { name: `SMF ${smf}` })).toBeVisible();

  // a reload restores the same detail from the fragment
  await page.reload();
  await expect(page).toHaveURL(new RegExp(`/report#/smf/${smf}$`));
  await expect(report.getByRole('heading', { name: `SMF ${smf}` })).toBeVisible();

  const response = await request.get(`rest/v2/validations/${id}/report?format=html`);
  expect(response.status()).toBe(200);
  expect(response.headers()['content-type']).toMatch(/^text\/html/);
  expect(await response.text()).toContain(basename(MZTAB_21));

  // a CV term link of the overview opens OLS in a new tab
  await report.getByRole('tab', { name: 'Overview' }).click();
  const popupOpened = page.waitForEvent('popup');
  const external = report.locator('a[target=_blank]').first();
  await expect(external).toHaveAttribute('href', /ols/);
  await external.click();
  const popup = await popupOpened;
  await popup.close();

  await request.delete(`rest/v2/validations/${id}`);
});

test('the HTML report of a 2.0 file opens in a frame @report', async ({ page, request }) => {
  await page.goto('');
  await chooseFile(page, MZTAB_20);
  await chooseNoProfile(page);
  const id = await submitAndAwaitResult(page);

  await page.getByTestId('view-html-report').click();
  await expect(page).toHaveURL(new RegExp(`/mztabvalidator/result/${id}/report$`));
  const report = page.frameLocator('iframe');
  await expect(report.getByRole('tab', { name: 'Overview' })).toHaveAttribute('aria-selected', 'true');
  await expect(report.getByRole('tab', { name: /^Features/ })).toBeVisible();

  const response = await request.get(`rest/v2/validations/${id}/report?format=html`);
  expect(response.status()).toBe(200);
  expect(response.headers()['content-type']).toMatch(/^text\/html/);
  expect(await response.text()).toContain(basename(MZTAB_20));

  await request.delete(`rest/v2/validations/${id}`);
});

// Known defect: in-frame fragment navigations add joint-history entries owned by an iframe instance
// that a reload replaces, so Back after a reload does not leave the detail at once.
test.fixme('Back after a reload of the report page leaves the detail', async ({ page, request }) => {
  await page.goto('');
  await chooseFile(page, MZTAB_21);
  await chooseNoProfile(page);
  const id = await submitAndAwaitResult(page);
  await page.getByTestId('view-html-report').click();
  const report = page.frameLocator('iframe');
  await report.getByRole('tab', { name: /^Features/ }).click();
  await report.locator('tbody tr').first().click();
  await expect(page).toHaveURL(/\/report#\/smf\/\d+$/);
  const smf = /#\/smf\/(\d+)$/.exec(page.url())![1];
  await page.reload();
  await expect(report.getByRole('heading', { name: `SMF ${smf}` })).toBeVisible();
  await page.goBack({ waitUntil: 'commit' });
  await expect(report.getByRole('heading', { name: `SMF ${smf}` })).toHaveCount(0);
  await request.delete(`rest/v2/validations/${id}`);
});
