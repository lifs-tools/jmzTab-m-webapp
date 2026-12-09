# HTML report in the webapp — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Browse, open and download the jmzTab-m HTML report of a finished validation: in LIFS styling, in a sandboxed iframe whose position the page URL follows.

**Architecture:**
- **Engine.** The engine of the file's line builds the report on request: `POST /engine/v1/reports/html`. It gets the stored upload and the stored messages, and passes the LIFS theme through `withExtraCss`. The shared engine sources reach `jmztabm-html` only through `HtmlReports`, with a real and a stub implementation in per-line source folders.
- **Webapp server.** It serves `GET /rest/v2/validations/{id}/report?format=html[&disposition=inline]` and adds `htmlReport` to each engine in app info.
- **Report page.** A new page fetches the report as a blob and shows it in an iframe without `allow-same-origin`. It follows the report's route messages into its own URL fragment.

**Tech Stack:** Java 25, Spring Boot 3.5 (MockMvc), Maven with build-helper; Angular 21 (signals, OnPush, standalone), Vitest, Playwright.

**Spec:** `/private/tmp/claude-501/s/050190210132/scratchpad/html-report/docs/superpowers/specs/2026-12-09-html-report-design.md`.

**Depends on:** `/private/tmp/claude-501/s/050190210132/scratchpad/html-report/docs/superpowers/plans/2026-12-09-jmztabm-html-embedding.md`, done through its Task 3 Step 3: `jmztabm-html` 2.1.0-SNAPSHOT with `withExtraCss` installed in `~/.m2`.

**Worktree:** `/private/tmp/claude-501/s/050190210132/scratchpad/html-report`, branch `feat/html-report`, from `origin/master`. Before Task 4, give `frontend/` its own `node_modules` with `npm ci` in that folder. Never symlink the main checkout's.

## Global Constraints

- **Headers.** New source files carry the Apache 2.0 header with "Copyright 2026 LIFS Tools Consortium.". The font files keep their OFL licence files next to them.
- **Commits** end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. No push or PR without the user's consent.
- **Iframe sandbox, exact, static in the template:** `allow-scripts allow-downloads allow-popups allow-popups-to-escape-sandbox`. Never `allow-same-origin`.
- **New-tab CSP, exact:**
  `sandbox allow-scripts allow-downloads allow-popups allow-popups-to-escape-sandbox; default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'; base-uri 'none'; form-action 'none'`.
- **Bridge acceptance, exact.** All must hold:
  - `event.source === iframe.contentWindow`;
  - `event.origin === "null"`;
  - `data.source === "mztab-m-report"`, `data.version === 1` and `data.type === "route"`;
  - `data.hash` matches `^#/(overview|messages|metadata|sml|smf|sme|mtd)(/[a-z_]+)?(/[1-9][0-9]*)?$`.
- **Server answers, exact text:**
  - 409 "The validation has not finished yet." for any status other than `FINISHED`;
  - 409 "The HTML report is not available for mzTab-M <line> on this server.";
  - engine code `html_report_unavailable` with HTTP 501.
- **Download file name:** `<file name>-report.html`.
- **Verification:**
  - `./mvnw -B -o -nsu verify -Dfrontend.skip=true` must end in BUILD SUCCESS. CI runs only `package`.
  - In `frontend/`: `npm test` passes, and `npx ng build webapp` succeeds.
  - Regenerate `frontend/openapi/mztab-m-api.json` with `-Dopenapi.update=true` (`OpenApiSpecExportTest`) whenever the REST surface changes.
- **Never accept a "pre-existing" failure without diagnosing it.** The 6 skips in engine 2.1 (`assumeTrue(servesTwoZero())`) are by design.

## Review Focus

1. **A file with structural errors** (no model). The engine must answer a messages-only report, not an error. Task 2 tests this.
2. **A JSON upload that does not read as mzTab-M.** The same messages-only report. Task 2 tests this.
3. **A record whose file declared no version** (`defaultVersionApplied`, `mzTabVersion` null). It must route to the default line like the validation did; the frontend must use the default line for the capability check. Tasks 3 and 4 test this.
4. **A route message from the iframe after the user has left the page.** The listener must be removed on destroy, and the blob URL revoked. Task 5 tests this.
5. **A non-ASCII file name** (`Lipid-ä.mztab`). The download must carry an RFC 6266 UTF-8 file name, like the other formats. Task 3 tests this.

---

### Task 1: Engine capability switch (`HtmlReports`, per-line sources, `htmlReport` in info)

**Files:**
- Create: `engine-core-src/src/main/java/org/lifstools/mztab/validator/engine/HtmlReports.java`.
- Create: `engine-core-src/src/no-html/java/org/lifstools/mztab/validator/engine/NoHtmlReports.java`, a `@Component`. `available()` is false; `write` throws `UnsupportedOperationException`.
- Create: `engine-core-src/src/html/java/org/lifstools/mztab/validator/engine/JmzTabHtmlReports.java`, a `@Component`.
  - `available()` is true.
  - `write` converts each contract message with the injected `ObjectMapper` (a copy with `FAIL_ON_UNKNOWN_PROPERTIES` off) to `org.lifstools.mztab2.model.ValidationMessage`.
  - It writes with `new MzTabHtmlWriter(HtmlReportOptions.defaults().withPlotly(PlotlyMode.INLINE).withSourceFileName(fileName))`. The theme is added in Task 2.
- Modify: `engine-parent/pom.xml`:
  - property `engine.html-sources` defaults to `no-html`;
  - `add-engine-core-sources` also adds `${engine.core.dir}/src/${engine.html-sources}/java`;
  - `add-engine-core-resources` also adds `${engine.core.dir}/src/${engine.html-sources}/resources` (no filtering, because fonts are binary);
  - a profile activated by `engine.html-sources=html` adds `org.lifs-tools:jmztabm-html:${engine.jmztabm-version}`.
  - Create `engine-core-src/src/no-html/resources/.gitkeep` and `engine-core-src/src/html/resources/.gitkeep`, so both folders exist.
- Modify: `engine-mztabm-2.1/pom.xml`: `<engine.html-sources>html</engine.html-sources>`.
- Modify: `engine-api/src/main/java/org/lifstools/mztab/validator/engine/api/EngineInfo.java`: new last component `boolean htmlReport`, with a javadoc `@param`.
- Modify: `engine-api/.../EngineErrorCode.java`: add `HTML_REPORT_UNAVAILABLE`, which serialises as `html_report_unavailable`.
- Modify: `engine-core-src/.../EngineController.java`: inject `HtmlReports`; `info()` passes `htmlReports.available()`.
- Modify: `server/src/test/java/org/lifstools/mztab/validator/webapp/imports/ImportServiceTest.java:85`: the new constructor argument, `false`.
- Test: `engine-core-src/src/test/java/org/lifstools/mztab/validator/engine/EngineControllerTest.java`.

**Interfaces:**
- Produces:
  ```java
  public interface HtmlReports {
      boolean available();
      void write(@Nullable MzTab mzTab, List<org.lifstools.mztab.validator.engine.api.ValidationMessage> messages,
          @Nullable String fileName, OutputStream out) throws IOException;
  }
  ```
- Produces: `EngineInfo.htmlReport()` and `EngineErrorCode.HTML_REPORT_UNAVAILABLE`.

- [ ] **Step 1: Write the failing test** `infoTellsWhetherTheEngineWritesHtmlReports` in `EngineControllerTest`:
  - `GET /engine/v1/info` gives `$.htmlReport`.
  - It is `true` when `${engine.line}` is `2.1`, and `false` when it is `2.0`. Inject the line with `@Value("${engine.line}")`.
- [ ] **Step 2: Run it, expect failure**
  - Run: `./mvnw -B -o -nsu package -Dfrontend.skip=true -pl engine-mztabm-2.0,engine-mztabm-2.1 -am -Dtest=EngineControllerTest -Dsurefire.failIfNoSpecifiedTests=false`.
  - Expected: FAIL (`htmlReport` missing).
- [ ] **Step 3: Implement** as listed under Files.
- [ ] **Step 4: Run it, expect PASS** in both engines. Then run `./mvnw -B -o -nsu verify -Dfrontend.skip=true`, expecting BUILD SUCCESS.
  - `EngineOpenApiContractTest` may pin the engine API. If it fails on `htmlReport`, update its expected contract the way that test documents.
- [ ] **Step 5: Commit**
  `Engine: HtmlReports, per-line report sources and htmlReport in /info`

### Task 2: Engine report endpoint and LIFS theme

**Files:**
- Modify: `engine-core-src/.../EngineController.java`. Add
  `@PostMapping(value = "/reports/html", consumes = MULTIPART_FORM_DATA_VALUE) public void htmlReport(@RequestPart("file") MultipartFile file, @RequestPart("messages") List<ValidationMessage> messages, @RequestParam(name = "fileName", required = false) @Nullable String fileName, HttpServletResponse response)`.
  - When `!htmlReports.available()`, throw `new EngineException(HttpStatus.NOT_IMPLEMENTED, EngineErrorCode.HTML_REPORT_UNAVAILABLE, "This engine has no HTML report.")`.
  - Otherwise, within `acquire()`:
    - spool the upload with the existing helpers and the same size cap as `/validations`;
    - `requireLine(declaredVersion(...))`;
    - JSON → `objectMapper.readValue`, with `JsonProcessingException` giving `null`;
    - tab separated → `validator.validate(upload, ValidationLevel.ERROR, 100, null).mzTab()`;
    - set the content type `text/html;charset=UTF-8`;
    - `htmlReports.write(model, messages, fileName, response.getOutputStream())`.
  - Clean up the temporary files.
  - OpenAPI annotations as on `/validations`: 200 `text/html`, 400, 413, 501, 503.
- Create: `engine-core-src/src/html/java/org/lifstools/mztab/validator/engine/LifsReportTheme.java`, with `static String css()`, memoised.
  - It reads `report-theme/lifs-report.css`.
  - It replaces every `url(font:<file>)` with `url(data:font/woff2;base64,<base64 of report-theme/fonts/<file>>)`.
  - A missing font is an `IllegalStateException` naming the file.
- Create: `engine-core-src/src/html/resources/report-theme/lifs-report.css`.
  - Override, in `:root` and in `@media (prefers-color-scheme: dark) { :root { … } }`, the variables and values of the spec's mapping table, with the hex values of `frontend/projects/webapp/src/styles/_lifs-tokens.scss`.
  - `color-scheme: light`.
  - `body` font `'IBM Plex Sans', 'Helvetica Neue', Helvetica, Arial, sans-serif`; `h1, h2, h3` `'Space Grotesk', …`; `code, .mono, .mtd-item h4` `'IBM Plex Mono', ui-monospace, Menlo, Consolas, monospace`.
  - Corners: radius 0, except for small badges, which get 2px.
  - Four `@font-face` rules, each with `src: url(font:<file>) format("woff2")`: IBM Plex Sans 400 and 600, IBM Plex Mono 400, Space Grotesk 600.
- Create: `engine-core-src/src/html/resources/report-theme/fonts/`. Copy from `frontend/node_modules/@fontsource/`:
  - `ibm-plex-sans/files/ibm-plex-sans-latin-400-normal.woff2`
  - `ibm-plex-sans/files/ibm-plex-sans-latin-600-normal.woff2`
  - `ibm-plex-mono/files/ibm-plex-mono-latin-400-normal.woff2`
  - `space-grotesk/files/space-grotesk-latin-600-normal.woff2`
  - Each package's `LICENSE`, as `OFL-ibm-plex.txt` (one for both Plex families, if the texts are identical; otherwise one each) and `OFL-space-grotesk.txt`.
- Modify: `JmzTabHtmlReports`: `.withExtraCss(LifsReportTheme.css())`.
- Test:
  - Create: `engine-core-src/src/test/java/org/lifstools/mztab/validator/engine/EngineHtmlReportEndpointTest.java` (shared; it branches on `${engine.line}` like `EngineMappingEndpointTest.servesTwoZero()`).
  - Create: `engine-mztabm-2.1/src/test/java/org/lifstools/mztab/validator/engine/LifsReportThemeTest.java`.

**Interfaces:**
- Consumes: `HtmlReports` (Task 1) and the `withExtraCss` of jmzTab-m.
- Produces: the engine endpoint. Its multipart part names are `file` and `messages` (JSON array, `application/json`); its parameter is `fileName`.

- [ ] **Step 1: Write the failing tests**
  - In `EngineHtmlReportEndpointTest`, on the 2.1 engine (`assumeTrue("2.1".equals(line))`):
    - `writesTheReportWithTheGivenMessages`. Multipart `file` = `Fixtures.ofThisLine(Fixtures.LIPIDOMICS)`; `messages` = `[{"code":"x","category":"logical","message_type":"warn","message":"Marker 4711","line_number":3}]`; `fileName=lipidomics.mztab`.
      - Expect 200, content type `text/html;charset=UTF-8`.
      - The body contains `id="mztab-data"`, `Marker 4711`, `lipidomics.mztab`, `font-src data:` and `data:font/woff2;base64,`.
    - `aFileWithoutModelGivesAMessagesOnlyReport`. The file is `MTD\tmzTab-version\t2.1.0-M\nMTD\tbroken\n`, plus the same message.
      - Expect 200; the body contains `Marker 4711`.
      - In the embedded JSON, `"mztab":null`. Assert on the JSON block between `id="mztab-data">` and `</script>`.
    - `aJsonUploadThatIsNoMzTabGivesAMessagesOnlyReport`. The file is `{"nope":true}`.
      - Expect 200 and `"mztab":null`, or 400 `unsupported_version` if `requireLine` refuses first. Assert whichever the engine's declared-version rule gives, and write that rule into the test name.
    - `aTooLargeFileIs413`: a file above the cap. Follow how `EngineControllerTest` tests the cap.
  - In `EngineHtmlReportEndpointTest`, on the 2.0 engine: `theReportIsNotImplemented`. Expect 501 and `$.code` `html_report_unavailable`.
  - In `LifsReportThemeTest`:
    - `everyColourIsALifsToken`. Every `#[0-9A-Fa-f]{6}` in `report-theme/lifs-report.css` appears, case-insensitive, in `../frontend/projects/webapp/src/styles/_lifs-tokens.scss`. Resolve that path from `System.getProperty("basedir")`. Exempt only the heat-ramp values, which the spec leaves to the builder, marked in the CSS with `/* ramp */`.
    - `fontsAreInlined`. `LifsReportTheme.css()` contains no `url(font:`, and contains exactly 4 `data:font/woff2;base64,`.
    - `noClosingStyleTag`. `css()` has no `</style` (case-insensitive).
- [ ] **Step 2: Run them, expect failure**
  - Run: `./mvnw -B -o -nsu package -Dfrontend.skip=true -pl engine-mztabm-2.0,engine-mztabm-2.1 -am -Dtest='EngineHtmlReportEndpointTest,LifsReportThemeTest' -Dsurefire.failIfNoSpecifiedTests=false`.
  - Expected: FAIL (404 from the endpoint; theme class missing).
- [ ] **Step 3: Implement** as listed under Files.
- [ ] **Step 4: Run them, expect PASS**, then the full `verify`.
- [ ] **Step 5: Commit**
  `Engine: POST /reports/html writes the jmzTab-m report in the LIFS theme`

### Task 3: Webapp server — client, `format=html`, app info, compression

**Files:**
- Modify: `server/src/main/java/org/lifstools/mztab/validator/webapp/engine/EngineClient.java`.
  - Add `public Path htmlReport(Path file, List<ValidationMessage> messages, @Nullable String fileName, Path target)`. It posts the multipart to `/engine/v1/reports/html`: part `file` as a file resource; part `messages` as JSON with content type `application/json`; `fileName` as a query parameter. It uses the job timeout, like `tsvToJson`, through `convert(...)`.
  - In `mapError`, add `case 501:`, which returns `new HtmlReportUnavailableException(line)`.
- Create: `server/src/main/java/org/lifstools/mztab/validator/webapp/engine/HtmlReportUnavailableException.java`, a `RuntimeException` with `String line()`.
- Create: `server/src/main/java/org/lifstools/mztab/validator/webapp/session/HtmlReportService.java`, a `@Service` with
  `public Path build(ValidationRecord record) throws IOException`. It returns a temporary file, which the caller deletes. It:
  1. reads the stored upload with `ValidationRunner.toTempFile(storage.read(record.id(), SLOT.MZTABFILE, ValidationSessionService.UPLOAD)…, ".mztab")`;
  2. routes it with `registry.route(declaredVersion(upload))`, the same declared-version reading as `ValidationRunner`. Reuse that method; make it package-visible if needed;
  3. if the decision is not `Routed`, throws `HtmlReportUnavailableException` for the declared or default line;
  4. calls `routed.engine().htmlReport(upload, record.messages(), record.fileName(), target)`;
  5. always deletes the upload copy.
- Modify: `server/src/main/java/org/lifstools/mztab2/server/api/validation/ValidationsApiController.java`, `getValidationReport`:
  - accept `html`, and a new `@RequestParam(value = "disposition", defaultValue = "attachment") String disposition`, either `attachment` or `inline`; anything else is 400 "disposition must be attachment or inline.";
  - `format must be csv, json, md or html.`;
  - for `html`:
    - anything but `FINISHED` gives 409 "The validation has not finished yet.";
    - `HtmlReportUnavailableException` gives `ResponseStatusException(CONFLICT, "The HTML report is not available for mzTab-M " + line + " on this server.")`;
    - otherwise return the file as `ResponseEntity<Resource>`, deleting the temporary file after the body is written. A `StreamingResponseBody` that copies and then deletes is fine.
  - **Headers for html:**
    - content type `text/html;charset=UTF-8`;
    - `X-Content-Type-Options: nosniff`;
    - `Cache-Control: no-store`;
    - attachment: `Content-Disposition` with file name `record.fileName() + "-report.html"`, by the existing ASCII/UTF-8 rule;
    - inline: `Content-Disposition: inline` plus the exact new-tab CSP from Global Constraints.
- Modify: `server/src/main/java/org/lifstools/mztab2/server/api/validation/AppInfoApiController.java`: `EngineDto` gets a last component `boolean htmlReport`, which is `info.map(EngineInfo::htmlReport).orElse(false)`.
- Modify: `server/src/main/resources/application.properties`:
  - `server.compression.enabled=true`
  - `server.compression.mime-types=text/html,text/css,application/javascript,application/json`
  - `server.compression.min-response-size=2048`
- Modify: `frontend/openapi/mztab-m-api.json`, regenerated.
- Test:
  - Create `server/src/test/java/org/lifstools/mztab2/server/api/validation/ValidationsHtmlReportTest.java`, with a mocked `HtmlReportService` (`@MockitoBean`) and records stored through the existing test support.
  - Extend the existing `AppInfoApiController` test.

**Interfaces:**
- Consumes: the engine endpoint (Task 2).
- Produces:
  - the REST `GET /rest/v2/validations/{id}/report?format=html&disposition=attachment|inline`;
  - app info `engines[].htmlReport: boolean`.

- [ ] **Step 1: Write the failing tests** in `ValidationsHtmlReportTest`:
  - `downloadsTheReport`. Use a FINISHED record with file name `lipidomics.mztab`; the service returns a temporary file holding `<html>ok</html>`. Expect:
    - 200, content type `text/html;charset=UTF-8`, body `<html>ok</html>`;
    - `Content-Disposition` `attachment; filename="lipidomics.mztab-report.html"`;
    - `X-Content-Type-Options: nosniff`, `Cache-Control: no-store`;
    - the temporary file no longer exists afterwards.
  - `opensTheReportSandboxed`. With `disposition=inline`, `Content-Disposition` is `inline`, and `Content-Security-Policy` equals the exact new-tab CSP.
  - `aNonAsciiNameGetsAUtf8FileName`. With `Lipid-ä.mztab`, `Content-Disposition` contains `filename*=UTF-8''Lipid-%C3%A4.mztab-report.html`.
  - `anUnfinishedValidationIs409`. With RUNNING and with FAILED: 409, `$.message` "The validation has not finished yet.", and the service is never called.
  - `aLineWithoutReportIs409`. The service throws `new HtmlReportUnavailableException("2.0")`. Expect 409 with "The HTML report is not available for mzTab-M 2.0 on this server.".
  - `anUnknownIdIs404`.
  - `anUnknownDispositionIs400`.
  - In the app info test, `engineCarriesHtmlReport`: an engine whose `EngineInfo` has `htmlReport=true` shows `$.engines[?(@.line=='2.1')].htmlReport` true; an unavailable engine shows false.
  - In a `HtmlReportService` unit test, `aFileWithoutVersionRoutesToTheDefaultLine`. With an upload without `mzTab-version`, the default line's client is called.
- [ ] **Step 2: Run them, expect failure**
  - Run: `./mvnw -B -o -nsu package -Dfrontend.skip=true -pl server -am -Dtest='ValidationsHtmlReportTest,AppInfo*Test,HtmlReportService*Test' -Dsurefire.failIfNoSpecifiedTests=false`.
  - Expected: FAIL.
- [ ] **Step 3: Implement** as listed under Files, and regenerate the OpenAPI spec with `-Dtest=OpenApiSpecExportTest -Dopenapi.update=true`.
- [ ] **Step 4: Run them, expect PASS**, then the full `verify`, expecting BUILD SUCCESS.
- [ ] **Step 5: Commit**
  `Webapp: the HTML report of a validation (download and sandboxed view), htmlReport in app info`

### Task 4: Frontend — entry points on the result page

**Files:**
- Create: `frontend/projects/webapp/src/app/core/html-report.ts`.
- Modify: `frontend/projects/webapp/src/app/pages/result/result-header.component.ts` and `.html`:
  - inject `AppInfoStore`;
  - `protected readonly htmlReport = computed(() => htmlReportAvailable(this.record(), this.appInfo.info()))`;
  - in `reportMenu`, after JSON: `<a mat-menu-item [attr.href]="reportBase() + '?format=html'">HTML report</a>`, when `htmlReport()`;
  - next to "Download report": `<a mat-stroked-button data-testid="view-html-report" [routerLink]="['/result', record().id, 'report']">View HTML report</a>`, when `htmlReport()`.
- Modify: `frontend/projects/webapp/src/app/app.routes.ts`: `{ path: 'result/:id/report', title: pageTitle('/result/:id/report'), loadComponent: () => import('./pages/report/report.page').then((m) => m.ReportPage) }`, placed before `result/:id`.
- Modify: `frontend/projects/webapp/src/app/core/page-titles.ts`: `'/result/:id/report': 'HTML report'`.
- Test: create `frontend/projects/webapp/src/app/core/html-report.spec.ts`; extend `result-header.component.spec.ts`.

**Interfaces:**
- Produces: `export function htmlReportAvailable(record: ValidationRecord, info: AppInfoDto | undefined): boolean`.
  - It is true when `record.status === 'FINISHED'`, and the engine entry for `lineOf(record.mzTabVersion) ?? info.defaultLine` has `available && htmlReport`.
- Produces: the route path `result/:id/report`, which Task 5's page implements.

- [ ] **Step 1: Write the failing tests**
  - `html-report.spec.ts`:
    - true for FINISHED `2.1.0-M` with engine `{line:'2.1', available:true, htmlReport:true}`;
    - false for RUNNING;
    - false when `htmlReport:false`;
    - false when the engine is unavailable;
    - false with `info` undefined;
    - true for FINISHED with `mzTabVersion` null and `defaultLine:'2.1'`.
  - `result-header.component.spec.ts`:
    - with the capability, the menu holds `HTML report` with href `rest/v2/validations/<id>/report?format=html`, and `[data-testid=view-html-report]` has href `/result/<id>/report`;
    - without it, neither is present.
- [ ] **Step 2: Run them, expect failure**
  - Run: `cd frontend && npx vitest run projects/webapp/src/app/core/html-report.spec.ts projects/webapp/src/app/pages/result/result-header.component.spec.ts`. Use the project's test command if it wraps Vitest (`npm test -- <files>`).
  - Expected: FAIL.
- [ ] **Step 3: Implement.** The `report.page.ts` import must resolve; Task 5 creates the page. For this task, create a minimal `ReportPage` stub: standalone, empty template.
- [ ] **Step 4: Run them, expect PASS**, then `npm test`.
- [ ] **Step 5: Commit**
  `Result page: HTML report download and view entry`

### Task 5: Frontend — the report page

**Files:**
- Create: `frontend/projects/webapp/src/app/pages/report/report.page.ts`, `.html` and `.scss`. They replace the stub.
- Create: `frontend/projects/webapp/src/app/pages/report/report-bridge.ts`.
- Test: `report.page.spec.ts` and `report-bridge.spec.ts` in the same folder.

**Interfaces:**
- Produces (`report-bridge.ts`):
  - `export const ROUTE_HASH = /^#\/(overview|messages|metadata|sml|smf|sme|mtd)(\/[a-z_]+)?(\/[1-9][0-9]*)?$/;`
  - `export function routeFromMessage(event: MessageEvent, frame: Window | null): string | null`. It returns `data.hash` only when every acceptance rule of Global Constraints holds; otherwise null.

**Page behaviour:**
- **Data.** From the route's `id` and its fragment (`ActivatedRoute.fragment`, read once at start):
  1. Load the record with `ValidationsService.getValidation`, for the file name and the bar.
  2. `HttpClient.get('rest/v2/validations/' + id + '/report?format=html', { responseType: 'blob' })`.
  3. `URL.createObjectURL(new Blob([blob], { type: 'text/html' }))`.
  4. Set the iframe `src` with `DomSanitizer.bypassSecurityTrustResourceUrl(url + (fragment ? '#' + fragment : ''))`.
- **States:**
  - `loading`: the text "Building the report…" with `mat-progress-bar`, shown until the iframe's `load` event;
  - `ready`;
  - `error`, with these texts:
    - 404: "This result has expired or does not exist." and a link to `/`;
    - 409: the server's `message`;
    - 503: "The validation engine is not available. Please try again later.";
    - otherwise: "The report could not be built.".
- **Template.**
  - The iframe is static: `<iframe #frame sandbox="allow-scripts allow-downloads allow-popups allow-popups-to-escape-sandbox" [title]="'HTML report of ' + fileName()" [src]="src()" (load)="loaded()">`. It fills the viewport below the bar: `height: calc(100vh - <header> - <bar>)`; use the app's existing header height variable `--lifs-nav-height`.
  - The bar:
    - "Back to result" `routerLink="/result/<id>"`;
    - "Open in new tab": `href` `rest/v2/validations/<id>/report?format=html&disposition=inline` + current fragment, `target="_blank"`, `rel="noopener"`;
    - "Download HTML report": `href` `rest/v2/validations/<id>/report?format=html`.
- **Bridge.**
  - A `window` `message` listener, added in the constructor and removed with `DestroyRef`.
  - For each accepted hash: `location.replaceState(router.url.split('#')[0] + hash)`, using `Location` from `@angular/common`. Also keep the current fragment for "Open in new tab".
- **Cleanup.** `URL.revokeObjectURL` on destroy.

- [ ] **Step 1: Write the failing tests**
  - `report-bridge.spec.ts`, with `frame = {} as Window` and `new MessageEvent('message', { data, origin, source })`:
    - accepts `{source:'mztab-m-report', version:1, type:'route', hash:'#/smf/12'}` from `frame` with origin `'null'`, giving `'#/smf/12'`;
    - accepts `#/mtd/ms_run/1`, `#/overview`, `#/sml`;
    - rejects: another source window; origin `'http://evil.example'`; `source:'x'`; `version:2`; `type:'navigate'`; hashes `'#/smf/0'`, `'#/smf/1/2/3'`, `'#/x'`, `'javascript:alert(1)'` and `42`.
  - `report.page.spec.ts`, with `provideHttpClient()`, `provideHttpClientTesting()`, `provideRouter([])` and the route `id=abc`, fragment `/smf/1`:
    - `setsTheFrameToTheBlobAndFragment`. Flush the record and then a `Blob(['<html></html>'])`. Stub `URL.createObjectURL` to return `blob:x`. The iframe `src` is `blob:x#/smf/1`. Its `sandbox` attribute is exactly `allow-scripts allow-downloads allow-popups allow-popups-to-escape-sandbox`. Its `title` is `HTML report of <fileName>`.
    - `followsTheReportRoute`. Dispatch an accepted message whose `source` is the iframe's `contentWindow`. `Location.replaceState` was called with `/result/abc/report#/sme/3`, and the "Open in new tab" href ends with `&disposition=inline#/sme/3`.
    - `ignoresAForeignMessage`. With `source` `window`, `replaceState` is not called.
    - `showsErrors`. 404, 409 (body `{message:'The validation has not finished yet.'}`) and 503 each show their text, and no iframe.
    - `cleansUp`. On destroy, `URL.revokeObjectURL('blob:x')` is called, and a later accepted message does not call `replaceState`.
- [ ] **Step 2: Run them, expect failure**
  - Run: `cd frontend && npx vitest run projects/webapp/src/app/pages/report`.
  - Expected: FAIL.
- [ ] **Step 3: Implement** as described.
- [ ] **Step 4: Run them, expect PASS**, then `npm test` and `npx ng build webapp`.
- [ ] **Step 5: Commit**
  `Report page: the HTML report in a sandboxed frame, its route in the page URL`

### Task 6: e2e, docs, full verification, browser check

**Files:**
- Modify: `frontend/e2e/versions.spec.ts`. Add `test('the HTML report of a 2.1 example opens in a frame and follows its navigation', …)`:
  1. Validate the 2.1 example `manual_null_null_lipidomics_v2.1.mztab` from the landing page, as the existing 2.1 example test does, or the 2.1 fixture `MZTAB_21`.
  2. Click `[data-testid=view-html-report]`; expect the URL `/result/<id>/report`.
  3. In `page.frameLocator('iframe')`, expect the overview tab to be selected.
  4. Navigate to the features tab and click the first row. The page URL gets a fragment matching `#/smf/\d+`.
  5. `page.reload()`. The frame shows the same SMF detail (its heading `SMF <n>`).
  6. `page.goBack()` with `waitUntil: 'commit'`, or `history.back()` evaluated. The frame leaves the row view.
  7. A `request.get` of `…/report?format=html` gives 200 with `text/html` and the file name in the body.
  8. Go to the overview, then click the first external link in the frame (`a[target=_blank]`, a CV term link to OLS). `page.waitForEvent('popup')` resolves. Close the popup without waiting for it to load.
- Modify: `docs/release-notes/2.0.0.md`:
  - in "Versions and validation rules", or a new item near the landing-tabs item: **The HTML report** (the report page with the route in the URL, "Open in new tab", the download, LIFS styling, 2.1 only until jmzTab-m 1.0.9, a messages-only report for a file with structural errors);
  - in the "REST API" section: `format=html` and `disposition=attachment|inline`, and `engines[].htmlReport` in app info.
- Modify: the user docs page `frontend/projects/webapp/src/app/pages/docs/validating.page.html`. Add a short paragraph on the HTML report and its messages-only case, and update its spec if it pins text.

- [ ] **Step 1: Write the e2e test**, then run the full local checks:
  - `./mvnw -B -o -nsu verify -Dfrontend.skip=true`: BUILD SUCCESS;
  - `cd frontend && npm test`: all pass;
  - `npx ng build webapp`: succeeds.
- [ ] **Step 2: Run the e2e test against the dev stack** (`scripts/run-dev-stack.sh`, as the e2e header says), if it can be started. Otherwise record in the report that it was not run, and why.
- [ ] **Step 3: Browser check**
  - `npx playwright install firefox webkit` (a browser download).
  - Run the new e2e test with `--project` for Firefox and WebKit, if the Playwright config defines them. Otherwise run the throwaway spike `/private/tmp/claude-501/s/050190210132/scratchpad/spike/spike.cjs` adapted to all three engines.
  - Record the results.
- [ ] **Step 4: Commit**
  `HTML report: e2e, release notes and docs`
