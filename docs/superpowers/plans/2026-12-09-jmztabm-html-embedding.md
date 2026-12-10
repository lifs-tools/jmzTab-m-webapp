# jmzTab-m HTML report: theme CSS, embedded fonts, route bridge — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let a host style the jmzTab-m HTML report (extra CSS, fonts as `data:` URLs) and follow its navigation when the report is framed, on jmzTab-m `master` (2.1) and `1.0.x`.

**Architecture:**
- `HtmlReportOptions` gains a nullable `extraCss`, which `MzTabHtmlWriter` writes as a second `<style>` after the viewer's.
- The report CSP gains `font-src data:`.
- A new viewer module, `embed.ts`, posts the shell's settled route to `window.parent`, only when framed.
- The changes are made on `master`, then cherry-picked to `1.0.x`. The release notes are written per line.

**Tech Stack:** Java (Maven, JUnit 5), TypeScript (esbuild, Vitest with jsdom), in module `html`.

**Spec:** `/private/tmp/claude-501/s/050190210132/scratchpad/html-report/docs/superpowers/specs/2026-12-09-html-report-design.md`, section "Design: jmzTab-m".

**Worktrees:**
- `master`: `/Users/nilshoffmann/Projects/github.com/lifs-tools/jmzTab-m-worktrees/html-embedding`, branch `feat/html-embedding`, from `origin/master`.
- `1.0.x`: Task 4 creates `/Users/nilshoffmann/Projects/github.com/lifs-tools/jmzTab-m-worktrees/html-embedding-1.0.x`, branch `feat/html-embedding-1.0.x`, from `origin/1.0.x`.

## Global Constraints

- **Headers.** A new file carries the Apache 2.0 header with "Copyright 2026 LIFS Tools Consortium.". Copy it from `html/src/main/ts/style.css`, or from any `html` Java file for Java.
- **Commits** end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- **Message contract, exact:**
  `{ source: "mztab-m-report", version: 1, type: "route", hash }`.
  - `hash` is the output of `formatHash` for the route the shell applied.
  - The target origin is `"*"`.
- **The bridge is silent unless framed** (`window.parent !== window`). It never listens for messages and never sends data other than the route.
- **CSP after this change, exact:**
  `default-src 'none'; script-src 'unsafe-inline'[ https://cdn.plot.ly]; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'; base-uri 'none'; form-action 'none'`.
- **No push, no PR** without the user's consent.
- **Verification.** CI runs only `package`. Run locally, in the worktree:
  - `./mvnw -B -pl html -am verify`, which also runs npm ci, build, typecheck and test through `frontend-maven-plugin`;
  - in `html/`: `npm test` and `npm run typecheck` while iterating.

## Review Focus

1. **Extra CSS with `</STYLE` in any case.** It must be refused like `</style` (case-insensitive), before anything is written. Task 1 tests this.
2. **A route normalised by the shell.** For example, `#/sml/999` for a missing row settles on `#/sml`. The bridge must post the settled hash, not the requested one. Task 2 tests this.
3. **A parent that throws on `postMessage`** (detached or cross-origin edge cases). Rendering must continue. Task 2 tests this.
4. **The unframed report** (downloaded file opened directly). Not one message, no error. Task 2 tests this.
5. **The `with…` copy methods.** Each must carry `extraCss` over; a forgotten one silently drops the theme. Task 1 tests every one.

---

### Task 1: `withExtraCss` and `font-src data:`

**Files:**
- Modify: `html/src/main/java/org/lifstools/mztab2/html/HtmlReportOptions.java`: new last component `String extraCss`, and `withExtraCss`; every `with…` copies `extraCss`; `defaults()` passes `null`.
- Modify: `html/src/main/java/org/lifstools/mztab2/html/MzTabHtmlWriter.java`:
  - `CSP_BASE` gains `font-src data:` after `img-src data: blob:;`.
  - `write(...)`: after `w.write("</style>")` of the viewer CSS, when `options.extraCss() != null`, write `<style>` + extraCss + `</style>`.
  - The extra CSS is checked with `requireNoBreakout(css, "</style", "extra CSS")` before anything is written, next to the resource resolution.
- Test: `html/src/test/java/org/lifstools/mztab2/html/MzTabHtmlWriterTest.java`
- Docs: `README.adoc`, section "Viewing an mzTab-M file as HTML", Java subsection: one paragraph on `withExtraCss` (a second stylesheet after the viewer's, so it can override the CSS variables; may embed fonts as `data:` URLs).

**Interfaces:**
- Produces: `HtmlReportOptions withExtraCss(String css)` and `String extraCss()`.

- [ ] **Step 1: Write the failing tests** in `MzTabHtmlWriterTest`, using the existing `render(HtmlReportOptions, MzTab, List)` and `cspOf(String)` helpers:
  - `extraCssFollowsViewerCss`
    - `render(defaults().withPlotly(NONE).withExtraCss(":root{--accent:#16628F}"), null, List.of())` contains `<style>:root{--accent:#16628F}</style>`.
    - That occurrence's index is greater than the index of the first `</style>`.
  - `extraCssWithClosingTagIsRefused`
    - For `"a{}</style><script>x</script>"` and `"a{}</STYLE >"`, `render` throws `IllegalStateException`.
  - `noExtraCssWritesOneStyleElement`
    - `render(defaults().withPlotly(NONE), null, List.of())` has exactly one `<style>` occurrence.
  - `cspAllowsDataFonts`
    - `cspOf(render(defaults().withPlotly(NONE), null, List.of()))` equals
      `default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'; base-uri 'none'; form-action 'none'`.
    - With `withPlotly(CDN)` it equals the same string with `script-src 'unsafe-inline' https://cdn.plot.ly`.
  - `everyWithMethodKeepsExtraCss`
    - Start from `defaults().withExtraCss("x{}")`.
    - Apply each of `withPlotly(CDN)`, `withTitle("t")`, `withSourceFileName("f")` and `withClock(Clock.systemUTC())` to that base.
    - Each result's `extraCss()` is `"x{}"`.
  - Update any existing test that pins the whole CSP string to the new value.
- [ ] **Step 2: Run them, expect failure**
  - Run: `./mvnw -B -pl html -am test -Dskip.npm -Dskip.installnodenpm -Dtest=MzTabHtmlWriterTest -Dsurefire.failIfNoSpecifiedTests=false`.
  - Expected: compilation errors (`withExtraCss` is missing). After a stub, the assertions fail.
  - If the viewer resources are missing, build once without the skip flags.
- [ ] **Step 3: Implement** as listed under Files.
- [ ] **Step 4: Run the tests, expect PASS** with the same command, then `./mvnw -B -pl html -am verify`, which should end in BUILD SUCCESS.
- [ ] **Step 5: Commit**
  `feat(html): extra CSS after the viewer's stylesheet, fonts as data: URLs`

### Task 2: Route bridge for a framed report

**Files:**
- Create: `html/src/main/ts/embed.ts`.
- Modify: `html/src/main/ts/ui/shell.ts`. In `apply(r, origin)`, after `lastHash = formatHash(route)`, call `postRoute(lastHash)`. Every applied route posts, including the initial render through `applyLocation()`.
- Test: create `html/src/test/ts/embed.test.ts`; extend `html/src/test/ts/ui/shell.test.ts`.
- Docs: `README.adoc`, same section, a paragraph "Embedding the report":
  - In a frame, the report posts `{source: "mztab-m-report", version: 1, type: "route", hash}` to its parent after every view change.
  - A host may follow the hash in its own URL, and open the report at a view by putting the hash into the frame URL.
  - Outside a frame nothing is sent.
  - The report never reads messages.

**Interfaces:**
- Produces (`embed.ts`):
  - `export const ROUTE_MESSAGE_SOURCE = "mztab-m-report";`
  - `export interface RouteMessage { source: "mztab-m-report"; version: 1; type: "route"; hash: string }`
  - `export function postRoute(hash: string, win: Window = window): void`. When `win.parent === win` it does nothing. Otherwise it calls `win.parent.postMessage(message, "*")` inside a try/catch that swallows errors.

- [ ] **Step 1: Write the failing tests**
  - `embed.test.ts`, with a fake window `{ parent: { postMessage: vi.fn() } }` cast to `Window`:
    - `postsTheRouteToAFramingParent`: `postRoute("#/smf/12", fake)` is called with exactly `({ source: "mztab-m-report", version: 1, type: "route", hash: "#/smf/12" }, "*")`.
    - `isSilentWhenNotFramed`: with a self-parented fake (`w.parent = w`), `postMessage` is not called.
    - `swallowsAThrowingParent`: `postMessage` throws, and `postRoute` does not throw.
  - `shell.test.ts`, in a `describe("route bridge")`:
    - Set up with `const post = vi.fn(); Object.defineProperty(window, "parent", { value: { postMessage: post }, configurable: true })`. Restore in `afterEach` with `Object.defineProperty(window, "parent", { value: window, configurable: true })`.
    - `postsTheInitialRoute`: `mount(loadFixture("lipidomics-2.1.json"), "#/smf/1")`. Then `post` was last called with `({ source: "mztab-m-report", version: 1, type: "route", hash: "#/smf/1" }, "*")`.
    - `postsAfterAHashChange`: after `go("#/sme/1")`, the last call's `hash` is `"#/sme/1"`.
    - `postsTheNormalisedHash`: `mount(data, "#/smf/999999")`. The posted `hash` is the value of `location.hash` after mount, and not `"#/smf/999999"`.
    - `postsNothingUnframed`: no parent override. `mount(data, "#/smf/1")` and `go("#/sme/1")` do not call a spy on `window.postMessage`.
- [ ] **Step 2: Run them, expect failure**
  - Run: `cd html && npx vitest run src/test/ts/embed.test.ts src/test/ts/ui/shell.test.ts`.
  - Expected: FAIL (`embed.ts` missing; no calls).
- [ ] **Step 3: Implement** `embed.ts` and the one-line hook in `apply`.
- [ ] **Step 4: Run the tests, expect PASS**
  - `cd html && npm test && npm run typecheck`.
  - Then `./mvnw -B -pl html -am verify`, which should end in BUILD SUCCESS.
- [ ] **Step 5: Commit**
  `feat(html): a framed report posts its route to the parent`

### Task 3: Release note (2.1) and full verification

**Files:**
- Modify: `RELEASES.adoc`, under `=== 2.1.0 (unreleased)`. Add one item after the `jmztabm-html` item:
  - `HtmlReportOptions.withExtraCss` adds a stylesheet after the viewer's;
  - the report CSP allows `font-src data:`;
  - a framed report posts `{source: "mztab-m-report", version: 1, type: "route", hash}` to its parent after every view change (see "Embedding the report" in the README).

- [ ] **Step 1: Write the release note.**
- [ ] **Step 2: Verify the whole build**
  - Run: `./mvnw -B verify` in the worktree.
  - Expected: BUILD SUCCESS, with no test failures. Inspect any failure; never accept "pre-existing" without diagnosing it.
- [ ] **Step 3: Install the snapshot locally**, so the webapp can build against it offline.
  - Run: `./mvnw -B -pl html -am install -DskipTests`.
  - Expected: `~/.m2/repository/org/lifs-tools/jmztabm-html/2.1.0-SNAPSHOT/jmztabm-html-2.1.0-SNAPSHOT.jar` has a fresh timestamp.
- [ ] **Step 4: Commit**
  `docs: release note for the report theme CSS, data: fonts and route bridge`

### Task 4: Port to `1.0.x`

**Files:** the same files as Tasks 1 and 2, in the `1.0.x` worktree. `RELEASES.adoc` gets its note under `=== 1.0.9 (unreleased)`.

- [ ] **Step 1: Create the worktree**
  - Run: `git -C /Users/nilshoffmann/Projects/github.com/lifs-tools/jmzTab-m worktree add -b feat/html-embedding-1.0.x /Users/nilshoffmann/Projects/github.com/lifs-tools/jmzTab-m-worktrees/html-embedding-1.0.x origin/1.0.x`.
- [ ] **Step 2: Cherry-pick the code commits**
  - `git cherry-pick <Task 1 commit> <Task 2 commit>`.
  - Resolve conflicts in favour of the change. `README.adoc` may differ between the lines; keep 1.0.x's surrounding text.
- [ ] **Step 3: Write the 1.0.9 release note**, with the same content as Task 3, under `=== 1.0.9 (unreleased)`.
- [ ] **Step 4: Verify**
  - Run: `./mvnw -B verify` in the 1.0.x worktree.
  - Expected: BUILD SUCCESS.
- [ ] **Step 5: Commit**
  `docs: release note for the report theme CSS, data: fonts and route bridge (1.0.x)`

Stop here. Pushing both branches and opening the two PRs need the user's consent.
