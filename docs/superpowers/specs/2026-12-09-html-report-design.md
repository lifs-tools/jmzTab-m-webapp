# HTML report of a validated file — design

Date: 2026-12-09. Webapp branch `feat/html-report`; jmzTab-m branches `feat/html-embedding` (from `master`, 2.1) and
`feat/html-embedding-1.0.x` (from `1.0.x`).

## Intent

jmzTab-m writes a standalone, browsable HTML report of an mzTab-M file: metadata cards, the SML, SMF and SME tables
with detail panels, Plotly plots, 2D structures drawn from SMILES, and the validation messages. It lives in the module
`jmztabm-html` (`org.lifstools.mztab2.html.MzTabHtmlWriter`). The module is in 2.1.0-SNAPSHOT, which is published to
the LIFS snapshot repository on every push to jmzTab-m `master`. It is also in 1.0.9-SNAPSHOT, which is not released.
The module is identical on both lines; only the version in its POM differs.

People who validate a file in the webapp should be able to:
- browse that report inside the webapp, in LIFS styling, with links to any position in it;
- open it in a tab of its own;
- download it as one file that works offline, to archive next to the data or send to someone without a validator.

## Goals

- **Report page.** A webapp page `result/:id/report` shows the report of a finished validation in a sandboxed iframe,
  below the webapp's header. It has a bar with "Back to result", "Open in new tab" and "Download HTML report".
- **Navigation is part of the page.**
  - The page URL follows the report: `result/:id/report#/smf/12`.
  - Reloading, sharing or bookmarking that URL opens the report at the same place.
  - The browser's Back and Forward step through the report. This does not hold after a reload of the report page
    (known limitation; the follow-up changes the bridge contract).
- **External links work.** The report's links to OLS, identifiers and URIs open in a new, unsandboxed tab.
- **Entry points.** On the result page, "Download report" offers **HTML report**, and a **View HTML report** button
  opens the report page.
- **LIFS styling.** The report uses the LIFS colours, corners and fonts (IBM Plex Sans/Mono, Space Grotesk), in the
  report page, in the new tab and in the downloaded file.
- **Same messages.** The report shows this validation's messages, the ones on the result page.
- **Per version.**
  - It works for each mzTab-M version whose engine has the HTML module: 2.1 now; 2.0 after jmzTab-m 1.0.9.
  - Where the module is missing, the entry points are not shown, and the endpoint says why.

## Non-goals

- No HTML export from the editor (working copies). The engine endpoint allows it later.
- No report from the legacy `/validate` endpoints.
- No caching: the report is built per request.
- The webapp does not drive the report: the bridge has no `navigate` message (see below). The report page starts the
  report at a position through the iframe URL's fragment, which needs no bridge.
- No Angular port of the viewer.
- No 2.0 engine on a jmzTab-m snapshot. The 2.0 engine gets the report with the release of jmzTab-m 1.0.9, in a
  separate change.
- No LIFS header inside the report; the report page provides the webapp's own header.

## Anti-goals

- The report's scripts never run with the webapp's origin. The iframe has no `allow-same-origin`, and the new-tab
  response carries a `sandbox` CSP. A flaw in the viewer must not reach the webapp's session, cookies, storage or API.
- The browser's "Open frame in new tab" on the blob frame loads the report top-level without the sandbox (only the
  report's own meta CSP applies). Accepted: it needs a user action plus a flaw in the viewer.
- The report makes no network request. Plotly is inlined (`PlotlyMode.INLINE`), the fonts are embedded,
  `connect-src` stays `'none'`, and the bridge carries routes, never data.
- A downloaded report behaves exactly as today when it is not in a frame. The bridge does nothing outside a frame.

## Approaches considered (and picked)

| Question | Picked | Rejected, and why |
|---|---|---|
| When the report is built | On request, by the engine of the file's version, from the stored upload and the stored messages | During every validation: every run would pay the time and storage for a page few open |
| Where it is shown | Report page with a sandboxed iframe, plus "Open in new tab" | New tab only: leaves the webapp. Mounting the viewer in Angular: runs it with the webapp's origin, couples the builds |
| How the iframe gets the report | The page fetches it and shows it as a blob URL | Iframe `src` pointing at the endpoint: error answers would show as raw text in the frame, and the framing headers (`X-Frame-Options: DENY` from Spring Security, and possibly from the gateway) would have to be relaxed |
| How the URL follows the report | Bridge in jmzTab-m's viewer: posts its route to the parent page | Starting fragment only: reload and sharing lose the position |
| Styling | `HtmlReportOptions.withExtraCss` in jmzTab-m, plus `font-src data:` in its CSP | Injecting a `<style>` into the finished report: depends on the template's layout. A webapp template: forks the viewer |

A spike (Chromium, real 2.1 report, blob iframe with `sandbox="allow-scripts allow-downloads"`) confirmed:
- the starting fragment is honoured;
- in-report links and Back work;
- the report's `sessionStorage` and `history.replaceState` calls fail and are caught, without console errors;
- `postMessage` to the parent arrives with origin `"null"`;
- external links are blocked without `allow-popups`, and open with `allow-popups allow-popups-to-escape-sandbox`.

## Design: jmzTab-m (`html` module, both lines)

The changes are made on `master` and cherry-picked to `1.0.x`.

### `HtmlReportOptions.withExtraCss(String css)`

- A new record component, `extraCss` (nullable).
- When set, the writer writes a second `<style>` element right after the viewer's own, so its rules win.
- The writer refuses CSS that contains `</style` (case-insensitive), using its existing closing-tag check.
- `defaults()` has no extra CSS. Every existing `with…` method carries the new component over.

### Fonts

- The report CSP gains `font-src data:`, so CSS from `withExtraCss` can embed fonts as `data:` URLs.
- Nothing else in the policy changes.

### Route bridge (`html/src/main/ts/embed.ts`, called from `ui/shell.ts`)

- **When it is active.** Only when the report runs in a frame (`window.parent !== window`). Outside a frame it does
  nothing.
- **When it posts.**
  - After every route the shell applies: navigation, a hash change, and the initial render.
  - It posts the hash the shell settled on: the normalised one, not the requested one.
- **What it posts.**
  `window.parent.postMessage({ source: "mztab-m-report", version: 1, type: "route", hash }, "*")`.
  - `hash` is exactly the output of `formatHash`, for example `#/smf/12` or `#/mtd/ms_run/1`.
  - The target origin is `"*"`, because the report cannot know its parent's origin. That is acceptable because the
    message holds the route only.
- **What it doesn't do.** It doesn't listen for messages.
- A thrown `postMessage` (for example, a detached parent) is caught.

### Tests and docs

**Java (`MzTabHtmlWriterTest`):**
- the extra CSS appears after the viewer CSS;
- `</style` in the extra CSS is refused;
- the CSP contains `font-src data:`;
- without extra CSS, the output is unchanged apart from the CSP.

**Vitest:**
- framed: a route message after mount, and after a hash change, with the normalised hash;
- not framed: no message;
- the message shape is exact.

**Docs:** the module's README section and the release notes (CHANGELOG) of each line describe:
- `withExtraCss` and `font-src data:`;
- the bridge's message, as a contract with `version: 1`.

## Design: webapp

### Engine (`engine-core-src`, built once per jmzTab-m line)

**Endpoint.** `POST /engine/v1/reports/html`, multipart:

- `file`: the mzTab-M file, tab separated or JSON, at most the upload limit.
- `messages`: a JSON array of the engine contract's `ValidationMessage`, as the webapp stores them.
- `fileName`: request parameter, optional. It becomes the report's source file name.

The response is `text/html;charset=UTF-8`. The endpoint runs under the same job limiter and job timeout as validations.

**Model.**
- A JSON upload is read into the model the way `/validations` reads it: `objectMapper.readValue(in, MzTab.class)`.
  A `JsonProcessingException` gives no model.
- A tab-separated upload is parsed with `EngineValidator.validate(file, ERROR, maxErrors, null)`: structural only, no
  mapping.
- If either gives no model, the report is written with `mzTab = null`, which is a messages-only report.

Accepted consequence: a file with structural errors gets a messages-only report. That matches the result page, which
shows no tables for such a file either; the docs say so. The model is the same one the validation built; semantic
validation does not change the model.

**Messages.**
- Each contract `ValidationMessage` is converted to `org.lifstools.mztab2.model.ValidationMessage` with the engine's
  Jackson mapper (`convertValue`), ignoring unknown properties. This is the reverse of `EngineValidator.converted`.
- Only `cause` is dropped; the model has `ruleId` and the viewer shows it.
- The messages are as capped as on the result page; there is no "omitted" banner.

**Options.**
`HtmlReportOptions.defaults().withPlotly(INLINE).withSourceFileName(fileName).withExtraCss(LIFS_THEME)`. The title
comes from the file's metadata.

**LIFS theme.** A CSS resource of the engine, `report-theme/lifs-report.css`:
- It overrides the report's colour variables with the LIFS tokens of
  `frontend/projects/webapp/src/styles/_lifs-tokens.scss`, in both the light and the dark block, because the webapp
  has no dark mode. It sets `color-scheme: light`.

  | Report variable | LIFS token |
  |---|---|
  | `--accent` | `--lifs-primary` |
  | `--fg` | `--lifs-ink` |
  | `--fg-muted` | `--lifs-slate` |
  | `--border` | `--lifs-line` |
  | `--bg` | `--lifs-paper` |
  | `--bg-alt` | `--lifs-mist` |
  | `--row-hover` | `--lifs-tint` |
  | `--row-selected` | `--lifs-tint` with the primary as border |
  | `--error`, `--error-bg` | `--lifs-error`, `--lifs-error-bg` |
  | `--warn`, `--warn-bg` | `--lifs-warn`, `--lifs-warn-bg` |
  | `--info` | `--lifs-info` |
  | `--heat-*` | a LIFS blue ramp from `--lifs-mist` to `--lifs-ink` |

  The categorical plot palette (Okabe–Ito) stays.
- It sets body text to IBM Plex Sans, headings to Space Grotesk, and codes to IBM Plex Mono, with the LIFS fallbacks,
  and the LIFS corner radii.
- It embeds the fonts with `@font-face` and `data:font/woff2;base64,…`: IBM Plex Sans 400 and 600, IBM Plex Mono 400,
  Space Grotesk 600, latin subset, about 100 KB in base64.
  - The `.woff2` files are copied from the frontend's `@fontsource` packages into the engine's resources, with their
    OFL licence files.
  - The CSS is assembled once at startup (template plus base64 fonts).
- A test compares every hex value of the theme with `_lifs-tokens.scss`, so the two cannot drift apart.

**Only where the module exists.** The 2.0 engine compiles `engine-core-src` against jmzTab-m 1.0.8, which has no
`jmztabm-html`. So the shared sources reach the report only through an interface:

```java
public interface HtmlReports {
    boolean available();
    void write(@Nullable MzTab mzTab, List<ValidationMessage> messages, @Nullable String fileName, OutputStream out)
        throws IOException;
}
```

- `engine-core-src/src/html/java` (with `src/html/resources`, which holds the theme and the fonts) has the real
  implementation.
- `engine-core-src/src/no-html/java` has one where `available()` is false and `write` throws.
- Each engine module selects one with the property `engine.html-sources` (`html` or `no-html`); the existing
  `build-helper` execution adds it.
- The engine POM adds the `jmztabm-html` dependency only with `html`. 2.1 uses `html`, 2.0 `no-html`.

**Capability.**
- `EngineInfo` gets `boolean htmlReport`, from `HtmlReports.available()`.
- Without the module, `POST /reports/html` answers 501 with an `EngineError`, code `html_report_unavailable`.

### Webapp server

**Engine client.** `EngineClient.htmlReport(Path file, List<ValidationMessage> messages, String fileName, Path target)`
writes the answer to a temporary file. It follows `tsvToJson`, with the same error mapping (unavailable, busy).

**App info.**
- `AppInfoApiController.EngineDto` gets `boolean htmlReport`, read through the registry.
- An engine without the field counts as false.

**Endpoint.** `GET /rest/v2/validations/{id}/report?format=html[&disposition=inline]` extends the existing report
endpoint:

| Case | Answer |
|---|---|
| unknown or expired id | 404, as today |
| not `FINISHED` (`FAILED` included) | 409 "The validation has not finished yet." |
| the engine of the record's line has no HTML report | 409 "The HTML report is not available for mzTab-M <line> on this server." |
| engine down or busy | the existing 503 mappings |
| otherwise | 200 `text/html;charset=UTF-8`; the temporary file is streamed, then deleted |

**Response headers:**
- **Download** (default): `Content-Disposition: attachment`, file name `<file name>-report.html`. It follows the rule
  of the other formats, with a UTF-8 file name when the name is not ASCII.
- **New tab** (`disposition=inline`): `Content-Disposition: inline` and
  `Content-Security-Policy: sandbox allow-scripts allow-downloads allow-popups allow-popups-to-escape-sandbox; default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'; base-uri 'none'; form-action 'none'`.
- **Both:** `X-Content-Type-Options: nosniff` and `Cache-Control: no-store`. The report page fetches the default
  (download) form; the `Content-Disposition` does not matter to `fetch`.

**Upload source.** The stored `upload.mztab` of the session, read the way the runner reads it. The messages come from
`record.messages()`, and the file name from `record.fileName()`.

**Compression.** `server.compression` is enabled for `text/html`, with a minimum size.

### Frontend

**Report page `ReportPage`** (route `result/:id/report`, lazy):
- **Loading.**
  - It fetches `rest/v2/validations/{id}/report?format=html` as a blob.
  - It shows "Building the report…" with a progress indicator until the iframe's `load` event.
  - It then makes a blob URL from the blob, typed `text/html`.
- **The iframe.**
  - It is set to that URL plus the page's own fragment.
  - It is declared statically as
    `<iframe sandbox="allow-scripts allow-downloads allow-popups allow-popups-to-escape-sandbox" title="HTML report of <file name>">`.
  - It fills the viewport below the header and the bar; the report scrolls inside it.
  - The blob URL is revoked when the page is destroyed.
- **Errors**, shown in place of the frame, in the webapp's own message style:
  - 404: the result has expired or does not exist, with a link to the start page;
  - 409: not finished, or no report for this version (the server's message);
  - 503: the engine is not available;
  - anything else: a generic failure.
- **Bridge listener.**
  - It accepts a `message` event only when all of these hold:
    - `event.source === iframe.contentWindow`;
    - `event.origin === "null"`;
    - `data.source === "mztab-m-report"`, `data.version === 1` and `data.type === "route"`;
    - `data.hash` matches `^#/(overview|messages|metadata|sml|smf|sme|mtd)(/[a-z_]+)?(/[1-9][0-9]*)?$`.
  - It then sets the page URL's fragment with `Location.replaceState`: no new history entry, because the iframe's own
    entries already make Back and Forward work.
  - Everything else is ignored.
- **The bar.**
  - "Back to result" goes to `/result/:id`.
  - "Open in new tab" links `…/report?format=html&disposition=inline` plus the current fragment, with
    `target="_blank"` and `rel="noopener"`.
  - "Download HTML report" links `…/report?format=html`.

**Result page (`result-header.component`):**
- **HTML report** in the "Download report" menu, after CSV and JSON.
- A **View HTML report** button, linking `/result/:id/report`.
- Both are shown only for `FINISHED` records of a line whose app info entry has `htmlReport: true`.

**Generated client and spec.** `frontend/openapi/mztab-m-api.json` and the generated client are regenerated.

### Docs

- Release notes (`docs/release-notes/2.0.0.md`): the report page, the new tab, the download, LIFS styling, 2.1 only
  until 1.0.9.
- REST API section: `format=html` and `disposition`.
- The user docs page on validating (`/docs/validating`) describes the report and that a file with structural errors
  gets a messages-only report.

## Tests

- **jmzTab-m:** as listed above.
- **Engine 2.1.**
  - The endpoint returns HTML. It contains the `mztab-data` block, the file name, a message text from the request,
    the theme and `font-src data:`.
  - An unparsable file gives a messages-only report.
  - The upload cap applies.
  - `/info` says `htmlReport: true`.
- **Theme:** every hex value matches `_lifs-tokens.scss`, and every `@font-face` is a `data:` URL.
- **Engine 2.0.** `/info` says `htmlReport: false`, and the endpoint gives 501 `html_report_unavailable`.
- **Webapp server.**
  - Download headers, new-tab headers (the exact CSP), 409 for unfinished and for no report, 404 for unknown.
  - The temporary file is deleted.
  - App info carries `htmlReport`.
- **Frontend (Vitest).**
  - The entry points' visibility and hrefs.
  - The report page sets the iframe to blob URL plus fragment.
  - The `sandbox` and `title` attributes are exact.
  - Error states for 404, 409 and 503.
  - The bridge listener updates the URL with `replaceState` for a valid message, and ignores a message with:
    - another source window;
    - an origin other than `"null"`;
    - a wrong `source`, `version` or `type`;
    - a hash outside the pattern.
  - The blob URL is revoked on destroy.
- **e2e** (`versions.spec.ts`, needs the stack):
  - Validate a 2.1 example and open its report page; the report shows its overview.
  - Click into a row; the page URL gets its fragment.
  - Reload; the report opens at that row.
  - Back returns to the previous view.
  - An external link opens a popup.
  - Downloading gives an HTML file with the file name in it.
- **Browsers.** The e2e report test runs in Chromium. A manual check runs the same steps in Firefox and WebKit, after
  `npx playwright install firefox webkit`.

## Order of work

1. **jmzTab-m `feat/html-embedding` on `master`:** `withExtraCss`, `font-src data:`, the bridge. Then cherry-pick to
   `feat/html-embedding-1.0.x`. Pushing and opening PRs need the user's consent.
2. **Webapp `feat/html-report`.**
   - Locally it builds against jmzTab-m `feat/html-embedding` installed into `~/.m2` (2.1.0-SNAPSHOT).
   - Its CI needs that change merged to jmzTab-m `master`, which publishes the snapshot.

## Constraints

- New files carry "Copyright 2026 LIFS Tools Consortium." (Apache 2.0 header). The font files keep their OFL notices.
- **Webapp checks.**
  - The webapp's CI runs only `package`. Run `./mvnw -B -o -nsu verify -Dfrontend.skip=true` and the frontend tests
    locally.
  - The OpenAPI export test pins `frontend/openapi/mztab-m-api.json`; regenerate it with `-Dopenapi.update=true`.
- **jmzTab-m checks.**
  - jmzTab-m's CI also runs only `package`. Run its `verify` and the `html` module's `npm test` and `npm run typecheck`
    locally.

## Left to the builder

- How the engine POM switches the source folder, the resources and the dependency (a property plus a profile, or two
  executions).
- The `maxErrors` the engine uses for the structural parse, within the existing limits.
- The exact heat ramp values, inside the LIFS blues.
