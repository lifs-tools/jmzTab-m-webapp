# Landing Page Version Tabs Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** One mzTab-M version tab on the landing page (newest line first, selected by default) that switches the example files, the mapping files and, with no file chosen, the rules the validator form offers.

**Architecture:** The landing page owns the selected line and renders a Material tab nav bar (one shared panel) above the form and the Example files card. The form takes the selected line as its line when no file is chosen and reports the line a chosen file is validated as, which moves the tab. The card shows one line's example files and mapping files (catalog profiles of the line, then external mapping XMLs). Frontend only.

**Tech Stack:** Angular 21 (standalone components, signals, OnPush), Angular Material (`MatTabsModule`), Vitest via `ng test`, Playwright e2e.

**Spec:** `docs/superpowers/specs/2026-12-07-landing-version-tabs-design.md`

## Global Constraints

- Frontend only: no server, API or OpenAPI change.
- Tabs list only lines with an available engine (`AppInfoDto.engines[].available`), newest first; **fewer than two lines: no tab bar**, and the page behaves as today (form and card use `defaultLine`; card shows all examples while app info is unknown).
- Default tab: the newest available line.
- Switching the tab never loses the chosen file, level, max. messages or custom mapping file.
- A file without a declared version is still validated as `defaultLine`; the tab moves to `defaultLine`.
- The Examples page keeps its own All / 2.0 / 2.1 filter (only its line helpers move to `core`).
- Tab bar accessible name: `mzTab-M version`. Tab labels: `mzTab-M 2.1`, `mzTab-M 2.0`. Card title: `Example files · mzTab-M <line>` when a line is shown, else `Example files`.
- Catalog mapping download URL, relative to `<base href>`: `rest/v2/validation-profiles/{id}/{version}/mapping` (as `ExamplesPage.mappingUrl`).
- New files: header "Copyright 2026 LIFS Tools Consortium." with the Apache 2.0 block (see `frontend/e2e/engine-down.spec.ts`).
- Tests: `cd frontend && npx ng test webapp --no-watch --include <spec>`; whole suite `cd frontend && npm test` (it runs `generate:api` first); build `cd frontend && npx ng build webapp`.

## Review Focus

- **App info not loaded or failed:** no tab bar; the card shows all examples, the form uses its current fallback. (Task 4 test "no tab bar without app info engines".)
- **A chosen file of a line without a tab** (2.1 engine down, a 1.x or 2.2 file): the tab stays where it is; the form's existing callout still shows. (Task 4 test "a file of a line without a tab leaves the tab".)
- **Switching the tab with a file chosen:** the file and its line's rules stay in the form; only the card changes. (Task 4 test "switching with a file chosen keeps the file and its rules".)
- **A custom mapping file chosen, then the tab switched:** the mapping file stays and the profile select stays on "Custom mapping file". (Task 2 test "a custom mapping file survives a change of line".)
- **Accessibility of the tab bar:** no serious axe violation on the landing page with both engines (existing e2e `validator.spec.ts` "landing, result, about and examples pages have no serious accessibility violations" runs with the tab bar in Task 5).

---

### Task 1: Line helpers in `core`

**Files:**
- Modify: `frontend/projects/webapp/src/app/core/mztab-version.ts`
- Modify: `frontend/projects/webapp/src/app/pages/examples/examples.page.ts:23-28,61-66`
- Test: `frontend/projects/webapp/src/app/core/mztab-version.spec.ts`

**Interfaces:**
- Produces: `compareLinesNewestFirst(a: string, b: string): number` (moved unchanged from `examples.page.ts`) and `availableLines(engines: AppInfoDto['engines'] | undefined): string[]` in `core/mztab-version.ts`.

- [ ] **Step 1: Write the failing tests** in `mztab-version.spec.ts`:

```ts
describe('availableLines', () => {
  it('lists the lines with an available engine, newest first, once each', () => {
    expect(availableLines([
      { line: '2.0', available: true }, { line: '2.10', available: true },
      { line: '2.1', available: true }, { line: '2.1', available: true },
    ])).toEqual(['2.10', '2.1', '2.0']);
  });
  it('leaves out unavailable engines and engines without a line', () => {
    expect(availableLines([{ line: '2.0', available: true }, { line: '2.1', available: false }, { available: true }]))
      .toEqual(['2.0']);
  });
  it('is empty without engines', () => {
    expect(availableLines(undefined)).toEqual([]);
  });
});
```

- [ ] **Step 2: Run** `npx ng test webapp --no-watch --include projects/webapp/src/app/core/mztab-version.spec.ts`. Expected: FAIL, `availableLines` is not exported.
- [ ] **Step 3: Implement** `availableLines` and move `compareLinesNewestFirst` into `core/mztab-version.ts`; `ExamplesPage.lines` becomes `computed(() => availableLines(this.info()?.engines))` and imports the helper from `core`.
- [ ] **Step 4: Run** the spec above and `--include projects/webapp/src/app/pages/examples/examples.page.spec.ts`. Expected: PASS.
- [ ] **Step 5: Commit** `git commit -m "core: available mzTab-M lines, newest first, shared by the examples page"`

### Task 2: Validator form takes a line and reports a file's line

**Files:**
- Create: `frontend/projects/webapp/src/app/core/validation-profiles.store.ts`
- Modify: `frontend/projects/webapp/src/app/pages/landing/validator-form.component.ts`
- Test: `frontend/projects/webapp/src/app/pages/landing/validator-form.component.spec.ts`

**Interfaces:**
- Produces: `ValidationProfilesStore` (`providedIn: 'root'`) with `readonly profiles: Signal<ValidationProfile[]>`, loaded once from `listValidationProfiles()` with `catchError(() => of([]))`, as the form loads them today. The form reads its profiles from it, so the page and the form share one request.
- Produces on `ValidatorFormComponent`:
  - `readonly line = input<string | null>(null)`: the line with no file chosen; null means `defaultLine`.
  - `readonly fileLine = output<string>()`: emitted once a chosen file's version has been read, with the line it is validated as (`lineOf(version) ?? defaultLine`); not emitted when no line is known (no `defaultLine`) or when the file is removed.
  - `activeLine`: with a file chosen, as today (`lineOf(fileVersion) ?? defaultLine`); with none, `line() ?? defaultLine`.

- [ ] **Step 1: Write the failing tests** in the `mzTab-M versions` describe. Set the input with `fixture.componentRef.setInput('line', '2.1')`; collect outputs with `fixture.componentInstance.fileLine.subscribe(...)`.
  - `it('with no file, offers the profiles of the given line and preselects its default')`: `line` = `2.1` and no file chosen; the profile select's options are `mzTab-M 2.1 default` and `None — structural validation only`; `validationProfile()` is `mztab-m-2.1-default`.
  - `it('a chosen file wins over the given line')`: `line` = `2.1`, choose `mzTab()` (2.0); submit sends `validationProfile: 'mztab-m-2.0-default'`.
  - `it('reports the line of a chosen file, and the default line for a file without version')`: choose a 2.1 file → emitted `['2.1']`; choose a file with no version → emitted `['2.1', '2.0']`; remove the file → nothing more emitted.
  - `it('a custom mapping file survives a change of line')`: no file, `line` = `2.0`, upload a mapping XML, set `line` to `2.1`; the profile select still shows `Custom mapping file` and `mappingFile()` is the uploaded file.
  - `it('loads the profiles once for the page')`: render, then `TestBed.inject(ValidationProfilesStore).profiles()` has 3 entries and `http.match(validation-profiles)` is empty after the first flush.
- [ ] **Step 2: Run** `npx ng test webapp --no-watch --include projects/webapp/src/app/pages/landing/validator-form.component.spec.ts`. Expected: the five new tests FAIL (no `line` input, no `fileLine` output, no store).
- [ ] **Step 3: Implement** the store, the `line` input, the `fileLine` output (emit in `detectVersion` after the version is set, for the current run only) and the new `activeLine` rule. `removing the file … returns to the default line` keeps passing because `line()` is null in that test.
- [ ] **Step 4: Run** the spec again. Expected: PASS, including all existing tests.
- [ ] **Step 5: Commit** `git commit -m "Validator form: a line for no file chosen, and the line of a chosen file"`

### Task 3: Example files card for one line, with its catalog mapping files

**Files:**
- Modify: `frontend/projects/webapp/src/app/pages/landing/examples-card.component.ts`, `examples-card.component.html`
- Create: `frontend/projects/webapp/src/app/pages/landing/examples-card.component.spec.ts`

**Interfaces:**
- Consumes: `ValidationProfile` from `api/models`.
- Produces on `ExamplesCardComponent`: `line = input<string | null | undefined>(null)` (replaces `defaultLine`; null or undefined shows all lines, as today) and `profiles = input<readonly ValidationProfile[]>([])`. `validate` output unchanged.

- [ ] **Step 1: Write the failing tests** (render the card alone with `setInput`; examples and profiles as in `landing.page.spec.ts`):
  - `it('shows the example files of the line, at most 6')`.
  - `it('lists the catalog mapping file of the line before the external ones, both as downloads')`: `line` = `2.0` → the mapping list is `['2.0 rules', 'mapping.xml']`; the first link's `href` ends with `rest/v2/validation-profiles/mztab-m-2.0-default/1.1.0/mapping` and has `download`; no list item in the mapping list has a button.
  - `it('lists only the 2.1 rules for 2.1')`: `line` = `2.1` → mapping list `['2.1 rules']`, examples `['official-profile-mf.mztab']`.
  - `it('names the line in the title')`: `line` = `2.1` → `#examples-title` text `Example files · mzTab-M 2.1`; `line` null → `Example files`.
  - `it('shows all lines while the line is unknown')`: `line` null → both example files listed.
- [ ] **Step 2: Run** `npx ng test webapp --no-watch --include projects/webapp/src/app/pages/landing/examples-card.component.spec.ts`. Expected: FAIL.
- [ ] **Step 3: Implement** the inputs, `catalogMappings = computed(...)` (profiles whose `mzTabVersions` has the line, or all when the line is unknown), the template's mapping list (catalog entries first, then `mappings()`), `mappingUrl(p)` as on the Examples page, and the title.
- [ ] **Step 4: Run** the card spec. Expected: PASS.
- [ ] **Step 5: Commit** `git commit -m "Example files card: one line's files, and its catalog mapping files"`

### Task 4: Landing page tab bar

**Files:**
- Modify: `frontend/projects/webapp/src/app/pages/landing/landing.page.ts`, `landing.page.html`, `landing.page.scss`
- Test: `frontend/projects/webapp/src/app/pages/landing/landing.page.spec.ts`

**Interfaces:**
- Consumes: `availableLines` (Task 1); `ValidationProfilesStore`, form `line` input and `fileLine` output (Task 2); card `line` and `profiles` inputs (Task 3).
- Produces in `LandingPage`: `lines = computed(() => availableLines(info()?.engines))`; `showTabs = computed(() => lines().length >= 2)`; `selected = linkedSignal(() => lines()[0] ?? null)`; `shownLine = computed(() => showTabs() ? selected() : defaultLine())`. The form gets `[line]="showTabs() ? selected() : null"`, the card `[line]="shownLine()"` and `[profiles]`. `(fileLine)` sets `selected` only when the line is in `lines()`.
- Template: `<nav mat-tab-nav-bar [tabPanel]="versionPanel" aria-label="mzTab-M version">` with one `mat-tab-link` per line (`[active]="line === selected()"`, `(click)="selected.set(line)"`, label `mzTab-M {{ line }}`), rendered only when `showTabs()`; the two columns sit inside `<mat-tab-nav-panel #versionPanel>`. When there is no tab bar, render the columns without the panel wrapper, or keep the panel; either is fine if the existing tests pass.

- [ ] **Step 1: Write the failing tests.** Extend `render(examples, defaultLine, engines?)` to put `engines` into the app-info flush; `BOTH = [{ line: '2.0', available: true }, { line: '2.1', available: true }]`.
  - `it('shows a tab per available line, newest first, the newest selected')`: tabs `['mzTab-M 2.1', 'mzTab-M 2.0']`; the 2.1 tab is active (`aria-selected="true"` or `.mdc-tab--active`); the card lists `official-profile-mf.mztab`, not `lipidomics-example.mzTab`; the tab bar has `aria-label="mzTab-M version"`.
  - `it('switching to 2.0 shows its examples and mapping files')`: click the 2.0 tab → `lipidomics-example.mzTab`, `2.0 rules` and `mapping.xml` are listed; `official-profile-mf.mztab` is not.
  - `it('with no file, the form offers the rules of the selected tab')`: 2.1 selected → profile select shows `2.1 rules`; switch to 2.0 → `2.0 rules`.
  - `it('a chosen file moves the tab to its line')`: 2.1 selected, choose a 2.0 file in the form → 2.0 tab active.
  - `it('switching with a file chosen keeps the file and its rules')`: choose a 2.0 file, click the 2.1 tab → the file name is still shown and the profile select still shows `2.0 rules`; the card shows 2.1.
  - `it('a file of a line without a tab leaves the tab')`: engines 2.0 and 2.1 available, choose a file declaring `2.2.0-M` → the 2.1 tab stays active.
  - `it('no tab bar with one available line')`: engines `[{ line: '2.0', available: true }, { line: '2.1', available: false }]` → no `nav[mat-tab-nav-bar]`.
  - `it('no tab bar without app info engines')`: the existing `render()` (no engines) → no tab bar; existing tests unchanged.
  - Update the existing `caps 7 examples at 6 …` test: the card now also lists the 2.0 catalog mapping, so `items.length` is `9`.
- [ ] **Step 2: Run** `npx ng test webapp --no-watch --include projects/webapp/src/app/pages/landing/landing.page.spec.ts`. Expected: the new tests FAIL.
- [ ] **Step 3: Implement** the page as in Interfaces; import `MatTabsModule`. Space the tab bar like the Examples page's filter row.
- [ ] **Step 4: Run** the landing, form and card specs. Expected: PASS.
- [ ] **Step 5: Run** `cd frontend && npm test` and `npx ng build webapp`. Expected: all pass, build succeeds.
- [ ] **Step 6: Commit** `git commit -m "Landing page: an mzTab-M version tab for the form and the example files, newest first"`

### Task 5: End to end and release notes

**Files:**
- Modify: `frontend/e2e/versions.spec.ts`, `frontend/e2e/engine-down.spec.ts`
- Modify: `docs/release-notes/2.0.0.md`

- [ ] **Step 1: Write the e2e tests.**
  - `versions.spec.ts`: `test('the landing page opens on the 2.1 tab and switches to 2.0')`: `page.goto('')`; `getByRole('tab', { name: 'mzTab-M 2.1' })` has `aria-selected="true"`; the card lists `official-profile-m.mztab` and the `mzTab-M 2.1 default rules` mapping; click `mzTab-M 2.0` → the card lists `lipidomics-example.mzTab` and `mzTab_2_0-M_mapping.xml`.
  - `engine-down.spec.ts`, in the existing `@engine-down` test after app info shows 2.1 unavailable: `page.goto('')` → `getByRole('tablist', { name: 'mzTab-M version' })` has count 0.
- [ ] **Step 2: Run** against the dev stack: `scripts/run-dev-stack.sh`, then `npm --prefix frontend run e2e`; then stop the 2.1 engine (`kill "$(cat target/dev-stack/engine-2.1.pid)"`) and run `E2E_ENGINE_DOWN=true npm --prefix frontend run e2e -- --grep @engine-down`. Expected: all pass, including the accessibility test on the landing page.
- [ ] **Step 3: Release notes:** add to `docs/release-notes/2.0.0.md`, under the validator's changes: "**The landing page has a tab per mzTab-M version.** It opens on the newest version the server validates (2.1 where it is offered) and switches the example files, the mapping files and, until a file is chosen, the rules offered. A chosen file moves the tab to its own version. With one version, as on the public validator, there is no tab."
- [ ] **Step 4: Commit** `git commit -m "e2e and release notes: the landing page's version tab"`
