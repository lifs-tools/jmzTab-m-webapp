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
package org.lifstools.mztab.validator.engine;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.lifstools.mztab.submission.mapping.MappingRequestException;
import org.lifstools.mztab.validator.engine.api.EngineError;
import org.lifstools.mztab.validator.engine.api.EngineErrorCode;
import org.lifstools.mztab.validator.engine.api.EngineInfo;
import org.lifstools.mztab.validator.engine.api.FieldRules;
import org.lifstools.mztab.validator.engine.api.MappingApplyRequest;
import org.lifstools.mztab.validator.engine.api.MappingApplyResult;
import org.lifstools.mztab.validator.engine.api.MzTabVersionDetector;
import org.lifstools.mztab.validator.engine.api.MzTabVersions;
import org.lifstools.mztab.validator.engine.api.SkeletonRequest;
import org.lifstools.mztab.validator.engine.api.ValidationEvent;
import org.lifstools.mztab.validator.engine.api.ValidationLevel;
import org.lifstools.mztab.validator.engine.api.ValidationMessage;
import org.lifstools.mztab.validator.engine.fieldrules.FieldRuleReader;
import org.lifstools.mztab.validator.engine.mapping.MappingApplier;
import org.lifstools.mztab.validator.engine.skeleton.SkeletonWriter;
import org.lifstools.mztab2.model.MzTab;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.info.BuildProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

/**
 * The engine API: what the engine is, validation of one file as an NDJSON
 * stream, and conversion between tab separated mzTab-M and JSON. A file that
 * declares a version of another line is refused, so a file only ever reaches
 * the jmzTab-m of its own line. Behind the check of the declared version, the
 * version of the parsed model (tab separated or JSON) is checked again before
 * any result of it leaves the engine: should the detection ever miss a version
 * that jmzTab-m or Jackson reads, the file is still refused.
 */
@Slf4j
@RestController
@RequestMapping("/engine/v1")
@Tag(name = "engine", description = "mzTab-M validation and conversion with the jmzTab-m of one version line")
public class EngineController {

    static final String NDJSON = "application/x-ndjson";
    static final String TSV = "text/tab-separated-values";
    /** The largest accepted mapping file (5 MiB), as in the webapp. */
    static final long MAX_MAPPING_BYTES = 5L * 1024 * 1024;
    static final String JSON_NOT_READ = ValidationMessage.JSON_NOT_READ_TEXT;
    static final String JSON_NOT_CONVERTED = "The JSON file could not be converted to mzTab-M: ";
    static final String BUSY = "The engine is running as many jobs as it may. Please try again shortly.";
    /** Longest parser message kept after {@link #JSON_NOT_READ}. */
    private static final int MAX_PARSER_MESSAGE = 500;
    private static final Pattern SOURCE_LOCATION = Pattern.compile("\\[Source: [^;\\]]*; (line: \\d+, column: \\d+)\\]");

    private final EngineValidator validator;
    private final EngineConverter converter;
    private final ValidationStreamWriter streamWriter;
    private final JobLimiter limiter;
    private final MappingApplier mappingApplier = new MappingApplier();
    private final ObjectMapper objectMapper;
    private final String line;
    private final List<String> mzTabVersions;
    private final String jmztabmVersion;
    private final long maxUploadBytes;
    private final String build;
    private final HtmlReports htmlReports;

    public EngineController(EngineValidator validator, EngineConverter converter, ValidationStreamWriter streamWriter,
        JobLimiter limiter, ObjectMapper objectMapper, @Value("${engine.line}") String line,
        @Value("${engine.mztab-versions}") String[] mzTabVersions,
        @Value("${engine.jmztabm-version}") String jmztabmVersion,
        @Value("${spring.servlet.multipart.max-file-size:64MB}") DataSize maxUpload,
        ObjectProvider<BuildProperties> buildProperties, HtmlReports htmlReports) {
        this.htmlReports = htmlReports;
        this.validator = validator;
        this.converter = converter;
        this.streamWriter = streamWriter;
        this.limiter = limiter;
        this.objectMapper = objectMapper;
        this.line = line;
        this.mzTabVersions = Arrays.stream(mzTabVersions).map(String::strip).toList();
        this.jmztabmVersion = jmztabmVersion;
        this.maxUploadBytes = maxUpload.toBytes();
        BuildProperties properties = buildProperties.getIfAvailable();
        Instant time = properties == null ? null : properties.getTime();
        this.build = time == null ? "unknown" : time.toString();
    }

    @Operation(summary = "info", description = "The version line this engine validates, the declared versions it "
        + "accepts, its jmzTab-m version and its limits.")
    @ApiResponse(responseCode = "200", description = "The engine",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineInfo.class)))
    @GetMapping(value = "/info", produces = MediaType.APPLICATION_JSON_VALUE)
    public EngineInfo info() {
        return new EngineInfo(line, mzTabVersions, jmztabmVersion, build, maxUploadBytes, limiter.maxConcurrent(),
            htmlReports.available());
    }

    @Operation(summary = "validate", description = "Validates one mzTab-M file, tab separated or JSON, and streams "
        + "the result as NDJSON: one outcome event; if the file was parsed, its metadata events and, for each "
        + "present table (SML, SMF, SME), one table event followed by its row events; then one end event. A stream "
        + "without the end event is incomplete. Row cells exclude the line prefix. A file that declares no "
        + "mzTab-version is validated and reported by jmzTab-m.")
    @ApiResponse(responseCode = "200", description = "The validation result as NDJSON, one event per line",
        content = @Content(mediaType = NDJSON, schema = @Schema(implementation = ValidationEvent.class)))
    @ApiResponse(responseCode = "400", description = "A parameter is invalid (invalid_request), or the file declares "
        + "a version of another line (unsupported_version)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "413", description = "The file or the mapping is larger than its limit (file_too_large)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "503", description = "The engine is busy (busy); retry after Retry-After seconds",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @PostMapping(value = "/validations", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public void validate(
        @Parameter(description = "The mzTab-M file, tab separated or JSON; at most the upload limit of GET /info")
        @RequestPart("file") MultipartFile file,
        @Parameter(description = "A CV mapping file for semantic validation, at most 5 MiB; without it, only the "
            + "structure is validated")
        @RequestPart(value = "mapping", required = false) @Nullable MultipartFile mapping,
        @Parameter(description = "The lowest level of messages to report")
        @RequestParam(name = "level", defaultValue = "INFO") ValidationLevel level,
        @Parameter(description = "The maximum number of messages the parser reports, and the maximum number of "
            + "semantic messages")
        @RequestParam(name = "maxErrors", defaultValue = "100") @Min(0) @Max(500) int maxErrors,
        HttpServletResponse response) throws IOException {
        if (file.getSize() > maxUploadBytes) {
            throw new MaxUploadSizeExceededException(maxUploadBytes);
        }
        if (mapping != null && mapping.getSize() > MAX_MAPPING_BYTES) {
            throw new MaxUploadSizeExceededException(MAX_MAPPING_BYTES);
        }
        Path upload = null;
        Path tsv = null;
        Path mappingFile = null;
        try (JobLimiter.Permit permit = acquire()) {
            upload = spool(file, ".mztab");
            boolean json = MzTabVersionDetector.isJson(upload);
            Optional<String> version = declaredVersion(upload, json);
            requireLine(version);
            Path validated;
            if (json) {
                MzTab parsed;
                try (InputStream in = Files.newInputStream(upload)) {
                    parsed = objectMapper.readValue(in, MzTab.class);
                } catch (JsonProcessingException e) {
                    log.info("The JSON upload could not be read: {}", e.getOriginalMessage());
                    notParsed(response, version, ValidationMessage.jsonNotRead(shorten(jsonDetail(e))));
                    return;
                }
                requireLine(parsed);
                // jmzTab-m validates files: write the model as tab separated mzTab-M
                tsv = Files.createTempFile("mztab-validation-", ".mztab");
                Optional<String> failure = EngineConverter.writeTsv(parsed, tsv);
                if (failure.isPresent()) {
                    notParsed(response, version, ValidationMessage.error(JSON_NOT_CONVERTED + shorten(failure.get())));
                    return;
                }
                validated = tsv;
            } else {
                validated = upload;
            }
            mappingFile = mapping == null ? null : spool(mapping, ".xml");
            EngineValidator.Outcome outcome = validator.validate(validated, level, maxErrors, mappingFile);
            MzTab mzTab = outcome.mzTab();
            requireParsedLine(outcome.mzTabVersion());
            String mzTabVersion = version.orElseGet(() -> mzTab == null || mzTab.getMetadata() == null
                ? null : mzTab.getMetadata().getMzTabVersion());
            stream(response, mzTabVersion, outcome, mzTab == null ? null : render(mzTab));
        } finally {
            deleteQuietly(upload);
            deleteQuietly(tsv);
            deleteQuietly(mappingFile);
        }
    }

    @Operation(summary = "htmlReport", description = "Writes the jmzTab-m HTML report of a file and the validation "
        + "messages given for it, as one self-contained page in the LIFS theme. A tab separated file is parsed "
        + "structurally, without a mapping; a file that gives no model, or a JSON file that is no mzTab-M model, "
        + "gets a report of the messages alone. Only engines whose line ships the report module serve it (see "
        + "htmlReport of GET /info).")
    @ApiResponse(responseCode = "200", description = "The report",
        content = @Content(mediaType = "text/html"))
    @ApiResponse(responseCode = "400", description = "A parameter or part is invalid (invalid_request), or the file "
        + "declares a version of another line (unsupported_version)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "413", description = "The file is larger than the upload limit (file_too_large)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "501", description = "This engine has no HTML report (html_report_unavailable)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "503", description = "The engine is busy (busy); retry after Retry-After seconds",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @PostMapping(value = "/reports/html", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public void htmlReport(
        @Parameter(description = "The mzTab-M file, tab separated or JSON; at most the upload limit of GET /info")
        @RequestPart("file") MultipartFile file,
        @Parameter(description = "The validation messages to show, a JSON array of the contract's ValidationMessage")
        @RequestPart("messages") List<ValidationMessage> messages,
        @Parameter(description = "The name of the file, shown as the report's source")
        @RequestParam(name = "fileName", required = false) @Nullable String fileName,
        HttpServletResponse response) throws IOException {
        if (!htmlReports.available()) {
            throw new EngineException(HttpStatus.NOT_IMPLEMENTED, EngineErrorCode.HTML_REPORT_UNAVAILABLE,
                "This engine has no HTML report.");
        }
        if (file.getSize() > maxUploadBytes) {
            throw new MaxUploadSizeExceededException(maxUploadBytes);
        }
        Path upload = null;
        Path report = null;
        try {
            // the report is written in full before anything is sent, so a failure gives an error, not a cut page
            try (JobLimiter.Permit permit = acquire()) {
                upload = spool(file, ".mztab");
                boolean json = MzTabVersionDetector.isJson(upload);
                requireLine(declaredVersion(upload, json));
                MzTab model;
                if (json) {
                    try (InputStream in = Files.newInputStream(upload)) {
                        model = objectMapper.readValue(in, MzTab.class);
                    } catch (JsonProcessingException e) {
                        log.info("The JSON upload could not be read for the report: {}", e.getOriginalMessage());
                        model = null;
                    }
                } else {
                    model = validator.validate(upload, ValidationLevel.ERROR, 100, null).mzTab();
                }
                requireLine(model);
                report = Files.createTempFile("mztab-validation-", ".html");
                try (OutputStream out = Files.newOutputStream(report)) {
                    htmlReports.write(model, messages, fileName, out);
                }
            }
            response.setContentType("text/html;charset=UTF-8");
            response.setContentLengthLong(Files.size(report));
            Files.copy(report, response.getOutputStream());
        } finally {
            deleteQuietly(upload);
            deleteQuietly(report);
        }
    }

    @Operation(summary = "fieldRules", description = "Lists the rules of a CV mapping, each with the field it is "
        + "about, its requirement, its terms and, if a file is given, whether the file has the field. A rule's "
        + "field is present when the file's model has a value at the rule's path. The presence is null for every "
        + "rule, and parsed is false, if no file was given or the file cannot be read into a model (jmzTab-m "
        + "builds none for a file with errors, or for a skeleton that lacks software, assay or cv).")
    @ApiResponse(responseCode = "200", description = "The rules",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = FieldRules.class)))
    @ApiResponse(responseCode = "400", description = "The mapping is missing or is not a CV mapping (invalid_request)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "413", description = "The file or the mapping is larger than its limit (file_too_large)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "503", description = "The engine is busy (busy); retry after Retry-After seconds",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @PostMapping(value = "/field-rules", consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public FieldRules fieldRules(
        @Parameter(description = "The CV mapping file, at most 5 MiB")
        @RequestPart("mapping") MultipartFile mapping,
        @Parameter(description = "An mzTab-M file, tab separated, at most the upload limit of GET /info; without it "
            + "no rule has a presence")
        @RequestPart(value = "file", required = false) @Nullable MultipartFile file) throws IOException {
        if (mapping.getSize() > MAX_MAPPING_BYTES) {
            throw new MaxUploadSizeExceededException(MAX_MAPPING_BYTES);
        }
        if (file != null && file.getSize() > maxUploadBytes) {
            throw new MaxUploadSizeExceededException(maxUploadBytes);
        }
        Path mappingFile = null;
        Path text = null;
        try (JobLimiter.Permit permit = acquire()) {
            mappingFile = spool(mapping, ".xml");
            text = file == null ? null : spool(file, ".mztab");
            try {
                return FieldRuleReader.read(mappingFile, text);
            } catch (InvalidMappingFileException e) {
                log.info("The mapping could not be read: {}", e.getMessage());
                throw new EngineException(HttpStatus.BAD_REQUEST, EngineErrorCode.INVALID_REQUEST,
                    shorten(e.getMessage()));
            }
        } finally {
            deleteQuietly(mappingFile);
            deleteQuietly(text);
        }
    }

    @Operation(summary = "tsvToJson", description = "Converts a tab separated mzTab-M file to its JSON "
        + "representation. A file with errors is reported with 422.",
        requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
            description = "The tab separated mzTab-M file.", required = true,
            content = @Content(mediaType = TSV, schema = @Schema(type = "string"))))
    @ApiResponse(responseCode = "200", description = "The mzTab-M model of the engine's jmzTab-m line as JSON",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "400", description = "The file declares a version of another line (unsupported_version)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "413", description = "The file is larger than the upload limit (file_too_large)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "422", description = "The file has errors",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
            array = @ArraySchema(schema = @Schema(implementation = ValidationMessage.class))))
    @ApiResponse(responseCode = "503", description = "The engine is busy (busy); retry after Retry-After seconds",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @PostMapping(value = "/conversions/tsv-to-json")
    public ResponseEntity<?> tsvToJson(HttpServletRequest request) throws IOException {
        Path body = null;
        try (JobLimiter.Permit permit = acquire()) {
            body = receive(request);
            requireLine(declaredVersion(body, false));
            return respond(converter.read(body, this::requireParsedLine));
        } finally {
            deleteQuietly(body);
        }
    }

    @Operation(summary = "jsonToTsv", description = "Converts an mzTab-M file in JSON representation to tab "
        + "separated mzTab-M. Comments are written as COM lines at the top of the file, since the model does not "
        + "record where they were. Unless validate is false, the written file is parsed "
        + "again, and its errors are reported with 422; their line numbers refer to the written file.",
        requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
            description = "The mzTab-M file in JSON representation.", required = true,
            content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(type = "object"))))
    @ApiResponse(responseCode = "200", description = "The tab separated mzTab-M file",
        content = @Content(mediaType = TSV, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = "The body is not mzTab-M JSON (not_json), or it declares a "
        + "version of another line (unsupported_version)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "413", description = "The file is larger than the upload limit (file_too_large)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "422", description = "The model could not be written, or the written file has errors",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
            array = @ArraySchema(schema = @Schema(implementation = ValidationMessage.class))))
    @ApiResponse(responseCode = "503", description = "The engine is busy (busy); retry after Retry-After seconds",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @PostMapping(value = "/conversions/json-to-tsv")
    public ResponseEntity<?> jsonToTsv(HttpServletRequest request,
        @Parameter(description = "Whether to parse the written file again and report its errors.")
        @RequestParam(name = "validate", defaultValue = "true") boolean validate) throws IOException {
        Path body = null;
        try (JobLimiter.Permit permit = acquire()) {
            body = receive(request);
            requireLine(declaredVersion(body, true));
            EngineConverter.Conversion<String> conversion;
            try {
                conversion = converter.write(body, validate, this::requireLine);
            } catch (IllegalArgumentException e) {
                throw new EngineException(HttpStatus.BAD_REQUEST, EngineErrorCode.NOT_JSON, shorten(e.getMessage()));
            }
            if (conversion.succeeded()) {
                return ResponseEntity.ok().contentType(new MediaType("text", "tab-separated-values",
                    StandardCharsets.UTF_8)).body(conversion.value());
            }
            return respond(conversion);
        } finally {
            deleteQuietly(body);
        }
    }

    @Operation(summary = "applyMapping", description = "Applies an output mapping of the submission vocabulary to the "
        + "text of a working copy and returns the edits, the suggestions and the notes. Only mappings that target an "
        + "mzTab-M version of this engine are applied.",
        requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
            description = "The mapping, its parameters, the vocabulary instance and the working copy's text.",
            required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = MappingApplyRequest.class))))
    @ApiResponse(responseCode = "200", description = "The result of the mapping",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
            schema = @Schema(implementation = MappingApplyResult.class)))
    @ApiResponse(responseCode = "400", description = "The body is not a mapping request, the mapping or its version is "
        + "unknown, it targets a version this engine does not serve, or a cell holds a tab or line break "
        + "(invalid_request)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "413", description = "The body is larger than the upload limit (file_too_large)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "503", description = "The engine is busy (busy); retry after Retry-After seconds",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @PostMapping(value = "/mappings/apply", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MappingApplyResult> applyMapping(HttpServletRequest request) throws IOException {
        Path body = null;
        try (JobLimiter.Permit permit = acquire()) {
            body = receive(request);
            MappingApplyRequest mappingRequest = readMappingRequest(body);
            try {
                return ResponseEntity.ok(mappingApplier.apply(mappingRequest, Set.copyOf(mzTabVersions)));
            } catch (MappingRequestException e) {
                throw new EngineException(HttpStatus.BAD_REQUEST, EngineErrorCode.INVALID_REQUEST,
                    shorten(String.valueOf(e.getMessage())));
            }
        } finally {
            deleteQuietly(body);
        }
    }

    @Operation(summary = "skeleton", description = "Writes the starting text of a new mzTab-M file: the version line, "
        + "the mzTab-ID and, for 2.1, the content profile.",
        requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
            description = "The mzTab-M version, the content profile (2.1 only) and the mzTab-ID.",
            required = true, content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                schema = @Schema(implementation = SkeletonRequest.class))))
    @ApiResponse(responseCode = "200", description = "The text of the new file",
        content = @Content(mediaType = "text/tab-separated-values", schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "400", description = "The body is not a skeleton request, the version is not served by "
        + "this engine, a content profile is given for 2.0 or is missing or unknown for 2.1, or the mzTab-ID does "
        + "not match ^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$ (invalid_request)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "413", description = "The body is larger than the upload limit (file_too_large)",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @ApiResponse(responseCode = "503", description = "The engine is busy (busy); retry after Retry-After seconds",
        content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EngineError.class)))
    @PostMapping(value = "/skeletons", produces = "text/tab-separated-values;charset=UTF-8")
    public ResponseEntity<String> skeleton(HttpServletRequest request) throws IOException {
        Path body = null;
        try (JobLimiter.Permit permit = acquire()) {
            body = receive(request);
            SkeletonRequest skeletonRequest;
            try (InputStream in = Files.newInputStream(body)) {
                skeletonRequest = objectMapper.readValue(in, SkeletonRequest.class);
            } catch (JsonProcessingException e) {
                throw new EngineException(HttpStatus.BAD_REQUEST, EngineErrorCode.INVALID_REQUEST,
                    "The body is not a skeleton request: " + jsonDetail(e));
            }
            if (skeletonRequest == null) {
                throw new EngineException(HttpStatus.BAD_REQUEST, EngineErrorCode.INVALID_REQUEST,
                    "A skeleton request needs mzTabVersion and mzTabId.");
            }
            try {
                return ResponseEntity.ok().contentType(new MediaType("text", "tab-separated-values",
                    StandardCharsets.UTF_8)).body(SkeletonWriter.write(skeletonRequest, Set.copyOf(mzTabVersions)));
            } catch (MappingRequestException e) {
                throw new EngineException(HttpStatus.BAD_REQUEST, EngineErrorCode.INVALID_REQUEST,
                    shorten(String.valueOf(e.getMessage())));
            }
        } finally {
            deleteQuietly(body);
        }
    }

    private MappingApplyRequest readMappingRequest(Path body) throws IOException {
        MappingApplyRequest r;
        try (InputStream in = Files.newInputStream(body)) {
            r = objectMapper.readValue(in, MappingApplyRequest.class);
        } catch (JsonProcessingException e) {
            throw new EngineException(HttpStatus.BAD_REQUEST, EngineErrorCode.INVALID_REQUEST,
                "The body is not a mapping request: " + jsonDetail(e));
        }
        if (r == null || r.mapping() == null || r.mappingVersion() == null || r.instance() == null
            || r.instance().isNull() || r.instance().isMissingNode()) {
            throw new EngineException(HttpStatus.BAD_REQUEST, EngineErrorCode.INVALID_REQUEST,
                "A mapping request needs mapping, mappingVersion and instance.");
        }
        if (r.parameters() != null) {
            r.parameters().forEach((name, value) -> {
                if (value == null) {
                    throw new EngineException(HttpStatus.BAD_REQUEST, EngineErrorCode.INVALID_REQUEST,
                        "The parameter " + shorten(String.valueOf(name)) + " has no value.");
                }
            });
        }
        return new MappingApplyRequest(r.mapping(), r.mappingVersion(),
            r.parameters() == null ? Map.of() : r.parameters(), r.instance(), r.text() == null ? "" : r.text(),
            r.provenance(), r.inputMapping(), r.keepExisting());
    }

    private JobLimiter.Permit acquire() {
        return limiter.tryAcquire()
            .orElseThrow(() -> new EngineException(HttpStatus.SERVICE_UNAVAILABLE, EngineErrorCode.BUSY, BUSY));
    }

    /**
     * The declared version. Text that is not UTF-8 is decoded with
     * replacement, so its (ASCII) version line is still read; JSON that is not
     * well formed declares none here, and the JSON reader reports it.
     */
    private static Optional<String> declaredVersion(Path file, boolean json) throws IOException {
        try {
            return json ? MzTabVersionDetector.detectJson(file) : MzTabVersionDetector.detectTsv(file);
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
    }

    /**
     * Refuses a file whose declared version belongs to another line. A file
     * without a version, or with one that names no line, is left to jmzTab-m
     * (Error-2008 for a missing version).
     */
    private void requireLine(Optional<String> declared) {
        if (declared.isEmpty()) {
            return;
        }
        Optional<String> declaredLine = MzTabVersions.lineOf(declared.get());
        if (declaredLine.isPresent() && !declaredLine.get().equals(line)) {
            throw new EngineException(HttpStatus.BAD_REQUEST, EngineErrorCode.UNSUPPORTED_VERSION,
                "This file declares mzTab-version " + declared.get().strip() + ". This engine validates mzTab-M "
                + line + " files (" + String.join(", ", mzTabVersions) + ").");
        }
    }

    /** Refuses a parsed model whose version belongs to another line, as {@link #requireLine(Optional)}. */
    private void requireLine(@Nullable MzTab model) {
        if (model == null || model.getMetadata() == null) {
            return;
        }
        requireParsedLine(model.getMetadata().getMzTabVersion());
    }

    /**
     * Refuses a file whose version, as jmzTab-m or Jackson read it, belongs to
     * another line, as {@link #requireLine(Optional)}. jmzTab-m 1.0.9 and later
     * build no model of a file that declares another version, but still name
     * the version ({@link EngineValidator.Outcome#mzTabVersion()}).
     */
    private void requireParsedLine(@Nullable String version) {
        if (version != null && !version.isBlank()) {
            if (MzTabVersions.lineOf(version).filter(l -> !l.equals(line)).isPresent()) {
                log.warn("Refused a file that jmzTab-m or Jackson read as mzTab-version {}; the version detection "
                    + "did not find it", version.strip());
            }
            requireLine(Optional.of(version));
        }
    }

    private static Path spool(MultipartFile part, String suffix) throws IOException {
        Path file = Files.createTempFile("mztab-validation-", suffix);
        try (InputStream in = part.getInputStream()) {
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
            return file;
        } catch (IOException | RuntimeException e) {
            deleteQuietly(file);
            throw e;
        }
    }

    /** The request body as a temporary file; more than the upload limit throws {@link MaxUploadSizeExceededException}. */
    private Path receive(HttpServletRequest request) throws IOException {
        if (request.getContentLengthLong() > maxUploadBytes) {
            throw new MaxUploadSizeExceededException(maxUploadBytes);
        }
        return EngineConverter.receive(new CappedInputStream(request.getInputStream(), maxUploadBytes,
            () -> new MaxUploadSizeExceededException(maxUploadBytes)), null);
    }

    /** The sections, or {@code null} if they cannot be rendered: the validation result is kept without them. */
    @Nullable
    private static SectionRenderer.Rendered render(MzTab mzTab) {
        try {
            return SectionRenderer.render(mzTab);
        } catch (IOException | RuntimeException e) {
            log.error("Could not render the sections; the result is streamed without them", e);
            return null;
        }
    }

    private void stream(HttpServletResponse response, @Nullable String mzTabVersion, EngineValidator.Outcome outcome,
        @Nullable SectionRenderer.Rendered rendered) throws IOException {
        response.setStatus(HttpStatus.OK.value());
        response.setContentType(NDJSON);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        streamWriter.write(response.getOutputStream(), mzTabVersion, outcome, rendered);
    }

    /** A JSON upload that never reached the validator: one ERROR message. */
    private void notParsed(HttpServletResponse response, Optional<String> version, ValidationMessage message)
        throws IOException {
        stream(response, version.orElse(null), new EngineValidator.Outcome(List.of(message), null), null);
    }

    /** The converted value, or the errors as JSON whatever the client accepts. */
    private static ResponseEntity<?> respond(EngineConverter.Conversion<?> conversion) {
        if (conversion.succeeded()) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(conversion.value());
        }
        return ResponseEntity.unprocessableEntity().contentType(MediaType.APPLICATION_JSON).body(conversion.errors());
    }

    /** The parser's own message and its position, without the source excerpt or a stack trace. */
    private static String jsonDetail(JsonProcessingException e) {
        String detail = e.getOriginalMessage() == null ? e.getClass().getSimpleName() : e.getOriginalMessage();
        // nested locations, e.g. of a start marker, name a redacted source: keep line and column only
        detail = shorten(SOURCE_LOCATION.matcher(detail).replaceAll("[$1]"));
        if (e.getLocation() != null && e.getLocation().getLineNr() > 0) {
            detail += " (line " + e.getLocation().getLineNr() + ", column " + e.getLocation().getColumnNr() + ")";
        }
        return detail;
    }

    private static String shorten(String text) {
        return text.length() > MAX_PARSER_MESSAGE ? text.substring(0, MAX_PARSER_MESSAGE) + "..." : text;
    }

    private static void deleteQuietly(@Nullable Path file) {
        if (file == null) {
            return;
        }
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Could not delete temporary file {}", file, e);
        }
    }
}
