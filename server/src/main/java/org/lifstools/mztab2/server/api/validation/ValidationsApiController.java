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
package org.lifstools.mztab2.server.api.validation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import org.lifstools.mztab.validator.webapp.domain.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.UUID;
import org.lifstools.mztab.validator.engine.api.MzTabVersions;
import org.lifstools.mztab.validator.engine.api.ValidationLevel;
import org.lifstools.mztab.validator.engine.api.ValidationLocation;
import org.lifstools.mztab.validator.engine.api.ValidationMessage;
import org.lifstools.mztab.validator.webapp.engine.HtmlReportUnavailableException;
import org.lifstools.mztab.validator.webapp.guidance.Guidance;
import org.lifstools.mztab.validator.webapp.guidance.GuidanceResolver;
import org.lifstools.mztab.validator.webapp.guidance.ResolutionReport;
import org.lifstools.mztab.validator.webapp.guidance.UploadLines;
import org.lifstools.mztab.validator.webapp.sections.MetadataGroup;
import org.lifstools.mztab.validator.webapp.sections.MetadataPage;
import org.lifstools.mztab.validator.webapp.sections.Section;
import org.lifstools.mztab.validator.webapp.sections.SectionReader;
import org.lifstools.mztab.validator.webapp.sections.TablePage;
import org.lifstools.mztab.validator.webapp.sections.TableQuery;
import org.lifstools.mztab.validator.webapp.session.HtmlReportService;
import org.lifstools.mztab.validator.webapp.session.ValidationOptions;
import org.lifstools.mztab.validator.webapp.session.ValidationRecord;
import org.lifstools.mztab.validator.webapp.session.ValidationSessionService;
import org.lifstools.mztab.validator.webapp.session.ValidationStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/rest/v2")
@Tag(name = "validations")
public class ValidationsApiController {

    private static final int MAX_ERRORS_LIMIT = 500;

    private final ValidationSessionService sessions;
    private final SectionReader sections;
    private final GuidanceResolver guidance;
    private final UploadLines uploads;
    private final boolean customMappingsEnabled;

    /**
     * The report is a document with its own scripts: open in a new tab or in the result page's frame it runs
     * sandboxed and cut off from the network. Only the validator's own pages may frame it.
     */
    private static final String NEW_TAB_CSP = "sandbox allow-scripts allow-downloads allow-popups "
        + "allow-popups-to-escape-sandbox; default-src 'none'; script-src 'unsafe-inline'; "
        + "style-src 'unsafe-inline'; img-src data: blob:; font-src data:; connect-src 'none'; base-uri 'none'; "
        + "form-action 'none'; frame-ancestors 'self'";

    /** Guidance of ended validations, which do not change any more; not persisted. */
    private static final int GUIDANCE_CACHE_SIZE = 256;
    private final Map<UUID, List<Guidance>> guidanceCache = new LinkedHashMap<>(16, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, List<Guidance>> eldest) {
            return size() > GUIDANCE_CACHE_SIZE;
        }
    };

    private final HtmlReportService htmlReports;

    public ValidationsApiController(ValidationSessionService sessions, SectionReader sections,
        GuidanceResolver guidance, UploadLines uploads, HtmlReportService htmlReports,
        @Value("${validation.custom-mappings.enabled:true}") boolean customMappingsEnabled) {
        this.sessions = sessions;
        this.sections = sections;
        this.guidance = guidance;
        this.uploads = uploads;
        this.htmlReports = htmlReports;
        this.customMappingsEnabled = customMappingsEnabled;
    }

    @Operation(operationId = "createValidation", summary = "Starts a validation of an uploaded mzTab-M file")
    @PostMapping(value = "/validations", consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ValidationRecord> createValidation(
        @RequestPart("file") MultipartFile file,
        @RequestParam(value = "level", defaultValue = "INFO") ValidationLevel level,
        @RequestParam(value = "maxErrors", defaultValue = "100") int maxErrors,
        @RequestParam(value = "validationProfile", required = false) @Nullable String validationProfile,
        @RequestParam(value = "validationProfileVersion", required = false) @Nullable String validationProfileVersion,
        @RequestPart(value = "mappingFile", required = false) @Nullable MultipartFile mappingFile) throws IOException {
        if (maxErrors < 1 || maxErrors > MAX_ERRORS_LIMIT) {
            throw new IllegalArgumentException("maxErrors must be between 1 and " + MAX_ERRORS_LIMIT + ".");
        }
        boolean hasMapping = mappingFile != null && !mappingFile.isEmpty();
        if (hasMapping && !customMappingsEnabled) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Custom mapping files are disabled.");
        }
        ValidationOptions options = new ValidationOptions(level, maxErrors, blankToNull(validationProfile),
            blankToNull(validationProfileVersion));
        ValidationRecord record;
        try (InputStream content = file.getInputStream()) {
            if (hasMapping) {
                try (InputStream mapping = mappingFile.getInputStream()) {
                    record = sessions.submit(baseName(file.getOriginalFilename()), content, options, mapping);
                }
            } else {
                record = sessions.submit(baseName(file.getOriginalFilename()), content, options, null);
            }
        }
        URI location = org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentRequestUri()
            .path("/{id}").buildAndExpand(record.id()).toUri();
        return ResponseEntity.accepted().location(location).body(record);
    }

    @Operation(operationId = "getValidation", summary = "Returns the state and result of a validation")
    @GetMapping(value = "/validations/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ValidationRecord getValidation(@PathVariable("id") String id) {
        ValidationRecord record = record(id);
        return record.withGuidance(guidanceOf(record));
    }

    /** Computed on every read, never stored; null while the validation has not ended. */
    @Nullable
    private List<Guidance> guidanceOf(ValidationRecord record) {
        if (record.status() != ValidationStatus.FINISHED && record.status() != ValidationStatus.FAILED) {
            return null;
        }
        if (record.messages().isEmpty()) {
            return List.of();
        }
        synchronized (guidanceCache) {
            List<Guidance> cached = guidanceCache.get(record.id());
            if (cached != null) {
                return cached;
            }
        }
        String line = MzTabVersions.lineOf(record.mzTabVersion()).orElse(null);
        List<Guidance> resolved = guidance.resolve(record.messages(), line, uploads.softwareNames(record.id()),
            numbers -> uploads.lines(record.id(), numbers));
        synchronized (guidanceCache) {
            guidanceCache.put(record.id(), resolved);
        }
        return resolved;
    }

    @Operation(operationId = "deleteValidation", summary = "Deletes a validation and its stored data")
    @DeleteMapping("/validations/{id}")
    public ResponseEntity<Void> deleteValidation(@PathVariable("id") String id) {
        UUID uuid = parse(id);
        synchronized (guidanceCache) {
            guidanceCache.remove(uuid);
        }
        if (!sessions.delete(uuid)) {
            throw new UnknownValidationException();
        }
        return ResponseEntity.noContent().build();
    }

    @Operation(operationId = "getValidationReport", summary = "Downloads the validation messages as CSV or JSON, the problems and how to fix them as Markdown, or the report as HTML")
    @io.swagger.v3.oas.annotations.responses.ApiResponses({
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200",
            description = "The requested format; text/html for format=html",
            content = {@io.swagger.v3.oas.annotations.media.Content(mediaType = "text/html",
                schema = @Schema(type = "string")),
                @io.swagger.v3.oas.annotations.media.Content(mediaType = "text/csv", schema = @Schema(type = "string")),
                @io.swagger.v3.oas.annotations.media.Content(mediaType = "text/markdown",
                    schema = @Schema(type = "string")),
                @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json")}),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400",
            description = "An unknown format or disposition", content = @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404",
            description = "No validation with this id", content = @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409",
            description = "The validation has not finished, or the engine of its line writes no HTML report",
            content = @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "410",
            description = "The uploaded file of the validation is no longer stored", content = @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "413",
            description = "The engine refused the file as too large", content = @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "422",
            description = "The engine refused or rejected the file; the message gives its reason", content = @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "500",
            description = "The server could not read or write a file for this request", content = @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "503",
            description = "The engine is busy or not available", content = @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class))),
        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "504",
            description = "The engine did not finish the report in time", content = @io.swagger.v3.oas.annotations.media.Content(mediaType = "application/json", schema = @Schema(implementation = ErrorResponse.class)))})
    @GetMapping("/validations/{id}/report")
    public ResponseEntity<?> getValidationReport(@PathVariable("id") String id,
        @Parameter(schema = @Schema(allowableValues = {"csv", "json", "md", "html"}, defaultValue = "csv"))
        @RequestParam(value = "format", defaultValue = "csv") String format,
        @Parameter(description = "For format=html: attachment downloads the report, inline serves it for a sandboxed new tab",
            schema = @Schema(allowableValues = {"attachment", "inline"}, defaultValue = "attachment"))
        @RequestParam(value = "disposition", defaultValue = "attachment") String disposition) throws IOException {
        ValidationRecord record = record(id);
        String f = format.toLowerCase(Locale.ROOT);
        if (!f.equals("csv") && !f.equals("json") && !f.equals("md") && !f.equals("html")) {
            throw new IllegalArgumentException("format must be csv, json, md or html.");
        }
        if (!disposition.equals("attachment") && !disposition.equals("inline")) {
            throw new IllegalArgumentException("disposition must be attachment or inline.");
        }
        if (f.equals("html")) {
            return htmlReport(record, disposition.equals("inline"));
        }
        HttpHeaders headers = new HttpHeaders();
        String download = f.equals("md") ? record.fileName() + "-problems.md" : record.fileName() + "-validation." + f;
        headers.setContentDisposition(attachment(download));
        if (f.equals("md")) {
            if (record.status() != ValidationStatus.FINISHED && record.status() != ValidationStatus.FAILED) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The validation has not finished yet.");
            }
            List<Guidance> resolved = guidanceOf(record);
            return ResponseEntity.ok().headers(headers).contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8))
                .body(ResolutionReport.markdown(record, resolved == null ? List.of() : resolved));
        }
        if (f.equals("json")) {
            return ResponseEntity.ok().headers(headers).contentType(MediaType.APPLICATION_JSON)
                .body(record.messages());
        }
        return ResponseEntity.ok().headers(headers).contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
            .body(csv(record.messages()));
    }

    private static ContentDisposition attachment(String download) {
        boolean ascii = StandardCharsets.US_ASCII.newEncoder().canEncode(download);
        return ContentDisposition.attachment().filename(download, ascii ? null : StandardCharsets.UTF_8).build();
    }

    private ResponseEntity<Resource> htmlReport(ValidationRecord record, boolean inline)
        throws IOException {
        if (record.status() != ValidationStatus.FINISHED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The validation has not finished yet.");
        }
        Path report;
        try {
            report = htmlReports.report(record).orElseThrow(UnknownValidationException::new);
        } catch (HtmlReportUnavailableException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "The HTML report is not available for mzTab-M " + e.line() + " on this server.");
        }
        long size = Files.size(report);
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
            .contentType(new MediaType("text", "html", StandardCharsets.UTF_8)).contentLength(size)
            .header("X-Content-Type-Options", "nosniff").header(HttpHeaders.CACHE_CONTROL, "no-store");
        // both dispositions: a downloaded file that is opened from the server's origin must not run unsandboxed
        response.header("Content-Security-Policy", NEW_TAB_CSP);
        // X-Frame-Options SAMEORIGIN for this URL: WebSecurityConfig.REPORT
        if (inline) {
            response.header(HttpHeaders.CONTENT_DISPOSITION, "inline");
        } else {
            response.header(HttpHeaders.CONTENT_DISPOSITION,
                attachment(record.fileName() + "-report.html").toString());
        }
        // the stored report stays; not a Resource of another kind: those would be served with Accept-Ranges and
        // 206 for a Range header
        return response.body(new InputStreamResource(() -> Files.newInputStream(report)));
    }

    @Operation(operationId = "listMetadataGroups", summary = "Lists the metadata groups of a validated file")
    @GetMapping(value = "/validations/{id}/metadata", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<MetadataGroup> listMetadataGroups(@PathVariable("id") String id) {
        UUID uuid = record(id).id();
        return sections.metadataGroups(uuid);
    }

    @Operation(operationId = "getMetadataPage", summary = "Returns one page of a metadata group")
    @GetMapping(value = "/validations/{id}/metadata/{group}", produces = MediaType.APPLICATION_JSON_VALUE)
    public MetadataPage getMetadataPage(@PathVariable("id") String id, @PathVariable("group") String group,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "50") int size,
        @Parameter(description = "A metadata key of the group; the page that holds it is returned and page is ignored")
        @RequestParam(value = "key", required = false) @Nullable String key) {
        UUID uuid = record(id).id();
        return sections.metadata(uuid, group, page, size, key).orElseThrow(() -> new UnknownValidationException("No such metadata group."));
    }

    @Parameter(name = "filter", in = ParameterIn.QUERY,
        description = "COLUMN:text, repeatable; the column is the first ':'-prefix that is an exact column name, the rest is the text (not split at commas)",
        array = @ArraySchema(schema = @Schema(type = "string")))
    @Operation(operationId = "getTablePage", summary = "Returns one page of the SML, SMF or SME table")
    @GetMapping(value = "/validations/{id}/tables/{section}", produces = MediaType.APPLICATION_JSON_VALUE)
    public TablePage getTablePage(@PathVariable("id") String id, @PathVariable("section") String section,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "50") int size,
        @RequestParam(value = "sort", required = false) @Nullable String sort,
        @RequestParam(value = "descending", defaultValue = "false") boolean descending,
        @RequestParam(value = "columns", required = false) @Nullable List<String> columns,
        @Parameter(hidden = true) HttpServletRequest request) {
        // read raw: binding to a List would split a single value at commas
        String[] filter = request.getParameterValues("filter");
        UUID uuid = record(id).id();
        Section s;
        try {
            s = Section.valueOf(section.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new UnknownValidationException("Unknown table section.");
        }
        List<String> rawFilters = new ArrayList<>();
        if (filter != null) {
            for (String raw : filter) {
                if (raw.indexOf(':') < 1) {
                    throw new IllegalArgumentException("filter must have the form COLUMN:text.");
                }
                rawFilters.add(raw);
            }
        }
        // the column is resolved against the table header: its name may itself contain ':'
        TableQuery query = new TableQuery(page, size, blankToNull(sort), descending, List.of(),
            columns == null ? List.of() : columns, rawFilters);
        return sections.table(uuid, s, query).orElseThrow(() -> new UnknownValidationException("No such table."));
    }

    private ValidationRecord record(String id) {
        return sessions.find(parse(id)).orElseThrow(UnknownValidationException::new);
    }

    private static UUID parse(String id) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new UnknownValidationException();
        }
    }

    static String baseName(@Nullable String name) {
        if (name == null) {
            return "upload.mzTab";
        }
        String n = name.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("\\p{Cntrl}", "").strip();
        if (n.isEmpty() || n.equals(".") || n.equals("..")) {
            return "upload.mzTab";
        }
        return n;
    }

    @Nullable
    private static String blankToNull(@Nullable String s) {
        return s == null || s.isBlank() ? null : s;
    }

    static String csv(List<ValidationMessage> messages) {
        StringBuilder sb = new StringBuilder("level,line,category,code,message,suggestion,rule_id,section,row,column,metadata_key,metadata_group\r\n");
        for (ValidationMessage m : messages) {
            ValidationLocation l = m.getLocation();
            sb.append(field(m.getMessageType() == null ? "" : m.getMessageType().name())).append(',')
                .append(m.getLineNumber() == null ? "" : m.getLineNumber().toString()).append(',')
                .append(field(m.getCategory() == null ? "" : m.getCategory().name())).append(',')
                .append(field(m.getCode() == null ? null : m.getCode().stripTrailing())).append(',')
                .append(field(m.getMessage())).append(',')
                .append(field(m.getSuggestion())).append(',')
                .append(field(m.getRuleId())).append(',')
                .append(field(l == null || l.getSection() == null ? null : l.getSection().value())).append(',')
                .append(l == null || l.getRowIndex() == null ? "" : Integer.toString(l.getRowIndex() + 1)).append(',')
                .append(field(l == null ? null : l.getColumn())).append(',')
                .append(field(l == null ? null : l.getMetadataKey())).append(',')
                .append(field(l == null ? null : l.getMetadataGroup())).append("\r\n");
        }
        return sb.toString();
    }

    private static String field(@Nullable String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        // spreadsheet formula injection: the text comes from the uploaded file
        if ("=+-@\t\r".indexOf(value.charAt(0)) >= 0) {
            value = "'" + value;
        }
        if (value.indexOf(',') >= 0 || value.indexOf('"') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            return '"' + value.replace("\"", "\"\"") + '"';
        }
        return value;
    }
}
