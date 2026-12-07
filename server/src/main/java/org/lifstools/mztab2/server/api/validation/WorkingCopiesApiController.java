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

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.AnnotationIntrospector;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.introspect.AnnotatedMember;
import com.fasterxml.jackson.databind.introspect.AnnotatedParameter;
import com.fasterxml.jackson.databind.introspect.NopAnnotationIntrospector;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.lifstools.mztab.validator.webapp.imports.ImportPreview;
import org.lifstools.mztab.validator.webapp.imports.ImportRequest;
import org.lifstools.mztab.validator.webapp.imports.ImportService;
import org.lifstools.mztab.validator.webapp.sections.MetadataGroup;
import org.lifstools.mztab.validator.webapp.sections.MetadataPage;
import org.lifstools.mztab.validator.webapp.sections.Section;
import org.lifstools.mztab.validator.webapp.sections.TablePage;
import org.lifstools.mztab.validator.webapp.sections.PositionQuery;
import org.lifstools.mztab.validator.webapp.sections.TableQuery;
import org.lifstools.mztab.validator.webapp.workingcopy.DuplicateColumn;
import org.lifstools.mztab.validator.webapp.workingcopy.EditBatch;
import org.lifstools.mztab.validator.webapp.workingcopy.Line;
import org.lifstools.mztab.validator.webapp.workingcopy.NewFile;
import org.lifstools.mztab.validator.webapp.workingcopy.NoSuchWorkingCopyException;
import org.lifstools.mztab.validator.webapp.workingcopy.SourceEncoding;
import org.lifstools.mztab.validator.webapp.workingcopy.StillMissing;
import org.lifstools.mztab.validator.webapp.workingcopy.WorkingCopyInfo;
import org.lifstools.mztab.validator.webapp.workingcopy.WorkingCopyReader;
import org.lifstools.mztab.validator.webapp.workingcopy.WorkingCopyService;
import org.lifstools.mztab.validator.webapp.workingcopy.quickfix.QuickFixPreview;
import org.lifstools.mztab.validator.webapp.workingcopy.quickfix.QuickFixService;
import org.lifstools.mztab2.server.api.RequestBodies;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.lang.Nullable;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

/**
 * Working copies of validated files and new files: the editor's REST API. A
 * copy is found only by its id: the id of the validation it was made from, or
 * for a new file ({@code POST /new}) its own; there is no listing. Every parameter is checked and out-of-range values are refused
 * with 400, never clamped: ids must be UUIDs, line ranges 1 to 1,000 lines
 * from line 1 to the line count + 1, pages as in the validation endpoints.
 */
@RestController
@RequestMapping("/rest/v2/working-copies")
@Tag(name = "working-copies")
public class WorkingCopiesApiController {

    static final String TSV = "text/tab-separated-values";
    static final String MARKDOWN = "text/markdown";

    private final WorkingCopyService copies;
    private final WorkingCopyReader reader;
    private final QuickFixService quickFixes;
    private final ImportService imports;
    private final RequestBodies bodies;
    /** The most an import's request (its instance) may be; more is 413 before it is parsed. */
    static final long MAX_IMPORT_BYTES = 5L * 1024 * 1024;

    /** The most the choices of a new file may be (a few short strings); more is 413 before they are parsed. */
    static final long MAX_NEW_FILE_BYTES = 16L * 1024;
    private static final String CHANGE_ID = "Your id (a UUID) of this change, kept as lastChangeId of the copy when the "
        + "change is applied, so that a caller that lost the answer can tell whether it was";

    private static final String GENERATION = "The copy's generation as read from it (a UUID); a copy deleted and "
        + "created again has another one, and the call is refused with 409 if it is not the copy's";

    private final ObjectReader editBatches;
    private final ObjectReader newFiles;
    private final ObjectReader importRequests;

    public WorkingCopiesApiController(WorkingCopyService copies, WorkingCopyReader reader, QuickFixService quickFixes,
        ImportService imports, RequestBodies bodies, ObjectMapper json) {
        this.copies = copies;
        this.reader = reader;
        this.quickFixes = quickFixes;
        this.imports = imports;
        this.bodies = bodies;
        ObjectMapper strict = strict(json);
        this.editBatches = strict.readerFor(EditBatch.class);
        this.newFiles = strict.readerFor(NewFile.class);
        this.importRequests = strict.readerFor(ImportRequest.class);
    }

    /**
     * The mapper for edit batches: an unknown property (a misspelt {@code postion}), a null for a number and a
     * missing field are errors, not defaults. A field is required unless it is {@code @Nullable} (e.g. the
     * {@code position} of DeleteColumn and RenameColumn), so a batch says everything it means.
     */
    static ObjectMapper strict(ObjectMapper json) {
        ObjectMapper strict = json.copy()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);
        AnnotationIntrospector requiredUnlessNullable = new NopAnnotationIntrospector() {
            private static final long serialVersionUID = 1L;

            @Override
            public Boolean hasRequiredMarker(AnnotatedMember m) {
                return m instanceof AnnotatedParameter p && !nullable(p) ? Boolean.TRUE : null;
            }

            /** {@code @Nullable} on the parameter or, for a record's canonical constructor, on its component. */
            private boolean nullable(AnnotatedParameter p) {
                if (p.hasAnnotation(Nullable.class)) {
                    return true;
                }
                java.lang.reflect.RecordComponent[] components = p.getDeclaringClass().getRecordComponents();
                return components != null && p.getIndex() < components.length
                    && p.getOwner().getParameterCount() == components.length
                    && components[p.getIndex()].isAnnotationPresent(Nullable.class);
            }
        };
        return strict.setAnnotationIntrospector(AnnotationIntrospector.pair(requiredUnlessNullable,
            json.getDeserializationConfig().getAnnotationIntrospector()));
    }

    @Operation(operationId = "createWorkingCopy", summary = "Creates the working copy of a validated file, or "
        + "returns the existing one (201 for a new copy, 200 for an existing one)")
    @ApiResponse(responseCode = "201", description = "A new copy", content = @Content(
        mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = WorkingCopyInfo.class)))
    @ApiResponse(responseCode = "200", description = "The existing copy, unchanged", content = @Content(
        mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = WorkingCopyInfo.class)))
    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<WorkingCopyInfo> createWorkingCopy(
        @Parameter(description = "The id of the validation whose upload is copied")
        @RequestParam("validation") String validation,
        @Parameter(description = "How the upload's bytes are decoded; a file that is not UTF-8 is refused with 422 "
            + "unless WINDOWS_1252 or ISO_8859_1 is chosen. Ignored for an existing copy and for JSON uploads.")
        @RequestParam(value = "encoding", defaultValue = "UTF_8") SourceEncoding encoding) {
        UUID id = parse(validation, "validation");
        WorkingCopyService.Creation creation = copies.createOrFind(id, encoding);
        if (!creation.created()) {
            return ResponseEntity.ok(creation.info());
        }
        URI location = ServletUriComponentsBuilder.fromCurrentRequestUri().path("/{id}").buildAndExpand(id).toUri();
        return ResponseEntity.created(location).body(creation.info());
    }

    @Operation(operationId = "createNewWorkingCopy", summary = "Creates a new mzTab-M file from the engine's skeleton "
        + "of the chosen version, mzTab-ID and content profile, checked against the chosen repository rules; it has no "
        + "validation behind it. 422 with the reason for a version without a validator here, repository rules that do "
        + "not list the version, or a content profile or mzTab-ID that does not fit; 503 if the storage is full or "
        + "the engine is busy or unavailable",
        requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = NewFile.class))))
    @ApiResponse(responseCode = "201", description = "The new copy", content = @Content(
        mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = WorkingCopyInfo.class)))
    @PostMapping(value = "/new", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<WorkingCopyInfo> createNewWorkingCopy(@Parameter(hidden = true) HttpServletRequest request)
        throws IOException {
        NewFile file;
        // the body is capped at 16 KiB before it is read
        try (InputStream in = bodies.open(request, MAX_NEW_FILE_BYTES)) {
            file = newFiles.readValue(in);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("The new file could not be read"
                + (e.getLocation() == null ? "" : " at line " + e.getLocation().getLineNr() + ", column "
                + e.getLocation().getColumnNr()) + ": it must be JSON with mzTabVersion, contentProfile, profileId, "
                + "profileVersion and mzTabId.");
        }
        if (file == null) {
            throw new IllegalArgumentException("The new file's choices are required.");
        }
        WorkingCopyInfo info = copies.createNew(file);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath().path("/rest/v2/working-copies/{id}")
            .buildAndExpand(info.id()).toUri();
        return ResponseEntity.created(location).body(info);
    }

    @Operation(operationId = "getWorkingCopy", summary = "Returns a working copy: revision, version, counts and "
        + "its validation")
    @GetMapping(value = "/{id}", produces = MediaType.APPLICATION_JSON_VALUE)
    public WorkingCopyInfo getWorkingCopy(@PathVariable("id") String id) {
        return copies.info(parse(id));
    }

    @Operation(operationId = "deleteWorkingCopy", summary = "Deletes a working copy; its validation stays")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteWorkingCopy(@PathVariable("id") String id) {
        copies.delete(parse(id));
        return ResponseEntity.noContent().build();
    }

    @Operation(operationId = "editWorkingCopy", summary = "Applies a batch of edits to the named revision; a stale "
        + "revision is refused with 409",
        requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = EditBatch.class))))
    @PostMapping(value = "/{id}/edits", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public WorkingCopyInfo editWorkingCopy(@PathVariable("id") String id,
        @Parameter(hidden = true) HttpServletRequest request) throws IOException {
        UUID uuid = parse(id);
        EditBatch batch;
        // the body is capped at the upload limit before it is read
        try (InputStream in = bodies.open(request)) {
            batch = editBatches.readValue(in);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("The edit batch could not be read"
                + (e.getLocation() == null ? "" : " at line " + e.getLocation().getLineNr() + ", column "
                + e.getLocation().getColumnNr()) + ": it must be JSON with a revision and known operations.");
        }
        if (batch == null) {
            throw new IllegalArgumentException("An edit batch is required.");
        }
        return copies.edit(uuid, batch);
    }

    @Operation(operationId = "previewWorkingCopyQuickFix", summary = "Previews a quick fix for a message of the "
        + "copy's last validation without changing the copy; post the batch to the edits endpoint to apply it. 409 "
        + "unless the last validation is finished, of the current revision and not stale; 400 if the fix does not "
        + "apply to the message, cannot be applied to a group, would need more than 5000 operations, or is not a "
        + "text edit (reencode-latin1: re-create the copy with encoding=WINDOWS_1252)")
    @GetMapping(value = "/{id}/quick-fixes/{fixId}", produces = MediaType.APPLICATION_JSON_VALUE)
    public QuickFixPreview previewWorkingCopyQuickFix(@PathVariable("id") String id,
        @PathVariable("fixId") String fixId,
        @Parameter(description = "An index into the messages of the copy's last validation")
        @RequestParam("message") int message,
        @Parameter(description = "Whether to fix every message of the same guidance group")
        @RequestParam(value = "all", defaultValue = "false") boolean all) {
        return quickFixes.preview(parse(id), fixId, message, all);
    }

    @Operation(operationId = "listWorkingCopyImportKinds", summary = "Lists the kinds of file that can be imported "
        + "into the copy: empty if no output mapping writes the copy's mzTab-M version")
    @GetMapping(value = "/{id}/imports/kinds", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<String> listWorkingCopyImportKinds(@PathVariable("id") String id) {
        return imports.kinds(parse(id));
    }

    @Operation(operationId = "previewWorkingCopyImport", summary = "Previews importing a vocabulary instance into "
        + "the copy at the named revision, without changing the copy: the copy's output mapping runs in the engine "
        + "and the result is an edit batch; post the batch to the edits endpoint to apply it. The request is at most "
        + "5 MiB (413). 400 for an unknown kind, no output mapping for the copy's version, a dataset index out of "
        + "range or missing, or a mapping the engine refuses; 409 if the copy is not at the revision; 422 if the "
        + "copy's text is over the engine's upload limit; 503 if the engine is busy or unavailable",
        requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content = @Content(
            mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ImportRequest.class))))
    @PostMapping(value = "/{id}/imports", consumes = MediaType.APPLICATION_JSON_VALUE,
        produces = MediaType.APPLICATION_JSON_VALUE)
    public ImportPreview previewWorkingCopyImport(@PathVariable("id") String id,
        @Parameter(hidden = true) HttpServletRequest request) throws IOException {
        UUID uuid = parse(id);
        ImportRequest body;
        // the body is capped at 5 MiB before it is read
        try (InputStream in = bodies.open(request, MAX_IMPORT_BYTES)) {
            body = importRequests.readValue(in);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("The import could not be read"
                + (e.getLocation() == null ? "" : " at line " + e.getLocation().getLineNr() + ", column "
                + e.getLocation().getColumnNr()) + ": it must be JSON with kind, revision, instance, studyId and "
                + "keepExisting, and optionally datasetIndex.");
        }
        if (body == null) {
            throw new IllegalArgumentException("An import is required.");
        }
        return imports.preview(uuid, body);
    }

    @Operation(operationId = "undoWorkingCopy", summary = "Reverts the newest change; 409 if the revision is stale "
        + "or there is nothing to undo (error code nothing_to_undo)")
    @PostMapping(value = "/{id}/undo", produces = MediaType.APPLICATION_JSON_VALUE)
    public WorkingCopyInfo undoWorkingCopy(@PathVariable("id") String id,
        @Parameter(description = "The copy's current revision") @RequestParam("revision") long revision,
        @Parameter(description = CHANGE_ID, schema = @Schema(type = "string", format = "uuid"))
        @RequestParam(value = "changeId", required = false) String changeId,
        @Parameter(description = GENERATION, schema = @Schema(type = "string", format = "uuid"))
        @RequestParam(value = "generation", required = false) String generation) {
        return copies.undo(parse(id), revision, changeId == null ? null : parseCanonical(changeId, "changeId"),
            generation == null ? null : parseCanonical(generation, "generation"));
    }

    @Operation(operationId = "redoWorkingCopy", summary = "Re-applies the change undone last; 409 if the revision "
        + "is stale or there is nothing to redo (error code nothing_to_undo)")
    @PostMapping(value = "/{id}/redo", produces = MediaType.APPLICATION_JSON_VALUE)
    public WorkingCopyInfo redoWorkingCopy(@PathVariable("id") String id,
        @Parameter(description = "The copy's current revision") @RequestParam("revision") long revision,
        @Parameter(description = CHANGE_ID, schema = @Schema(type = "string", format = "uuid"))
        @RequestParam(value = "changeId", required = false) String changeId,
        @Parameter(description = GENERATION, schema = @Schema(type = "string", format = "uuid"))
        @RequestParam(value = "generation", required = false) String generation) {
        return copies.redo(parse(id), revision, changeId == null ? null : parseCanonical(changeId, "changeId"),
            generation == null ? null : parseCanonical(generation, "generation"));
    }

    @Operation(operationId = "validateWorkingCopy", summary = "Validates the current text in the background; "
        + "during a run, marks it to run again on the latest revision")
    @ApiResponse(responseCode = "202", description = "The copy, its validation running", content = @Content(
        mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = WorkingCopyInfo.class)))
    @PostMapping(value = "/{id}/validations", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<WorkingCopyInfo> validateWorkingCopy(@PathVariable("id") String id,
        @Parameter(description = "Whether to check the CV rules of the validation's profile (or the default "
            + "profile of the file's version) too")
        @RequestParam(value = "semantic", defaultValue = "false") boolean semantic) {
        return ResponseEntity.accepted().body(copies.requestValidation(parse(id), semantic));
    }

    @Operation(operationId = "listWorkingCopyMetadataGroups", summary = "Lists the metadata groups of a working "
        + "copy's MTD lines")
    @GetMapping(value = "/{id}/metadata", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<MetadataGroup> listWorkingCopyMetadataGroups(@PathVariable("id") String id) {
        return reader.metadataGroups(parse(id));
    }

    @Operation(operationId = "getWorkingCopyMetadataPage", summary = "Returns one page of a metadata group of a "
        + "working copy; lineNumber is the line in the copy")
    @GetMapping(value = "/{id}/metadata/{group}", produces = MediaType.APPLICATION_JSON_VALUE)
    public MetadataPage getWorkingCopyMetadataPage(@PathVariable("id") String id, @PathVariable("group") String group,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "50") int size,
        @Parameter(description = "A metadata key of the group; the page that holds it is returned and page is ignored")
        @RequestParam(value = "key", required = false) @Nullable String key) {
        return reader.metadata(parse(id), group, page, size, key);
    }

    @Parameter(name = "filter", in = ParameterIn.QUERY,
        description = "COLUMN:text, repeatable; the column is the first ':'-prefix that is an exact column name, the rest is the text (not split at commas)",
        array = @ArraySchema(schema = @Schema(type = "string")))
    @Operation(operationId = "getWorkingCopyTablePage", summary = "Returns one page of the SML, SMF or SME table of "
        + "a working copy; each row carries its line")
    @GetMapping(value = "/{id}/tables/{section}", produces = MediaType.APPLICATION_JSON_VALUE)
    public TablePage getWorkingCopyTablePage(@PathVariable("id") String id, @PathVariable("section") String section,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "50") int size,
        @RequestParam(value = "sort", required = false) @Nullable String sort,
        @RequestParam(value = "descending", defaultValue = "false") boolean descending,
        @RequestParam(value = "columns", required = false) @Nullable List<String> columns,
        @Parameter(description = "The columns by cell index (the first column is 1), comma-joined; at most 200, "
            + "each once. Tells apart columns of the same name; cannot be combined with columns.")
        @RequestParam(value = "positions", required = false) @Nullable List<Integer> positions,
        @Parameter(description = "The column to sort by, by cell index; cannot be combined with sort.")
        @RequestParam(value = "sortPosition", required = false) @Nullable Integer sortPosition,
        @Parameter(description = "Filters of the form POSITION:text, the column by cell index; repeatable.")
        @RequestParam(value = "positionFilter", required = false) @Nullable List<String> positionFilter,
        @Parameter(hidden = true) HttpServletRequest request) {
        UUID uuid = parse(id);
        Section s;
        try {
            s = Section.valueOf(section.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("section must be sml, smf or sme.");
        }
        // read raw: binding to a List would split a single value at commas
        String[] filter = request.getParameterValues("filter");
        List<String> rawFilters = new ArrayList<>();
        if (filter != null) {
            for (String raw : filter) {
                if (raw.indexOf(':') < 1) {
                    throw new IllegalArgumentException("filter must have the form COLUMN:text.");
                }
                rawFilters.add(raw);
            }
        }
        TableQuery query = new TableQuery(page, size, sort == null || sort.isBlank() ? null : sort, descending,
            List.of(), columns == null ? List.of() : columns, rawFilters);
        // read raw, like filter: the text may hold commas
        String[] byPosition = request.getParameterValues("positionFilter");
        PositionQuery at = new PositionQuery(positions, sortPosition,
            byPosition == null ? List.of() : Arrays.asList(byPosition));
        return reader.table(uuid, s, query, at).orElseThrow(() -> new NoSuchWorkingCopyException("No such table."));
    }

    @Operation(operationId = "getWorkingCopyDuplicateColumns", summary = "Lists the column names that a header "
        + "(SMH, SFH or SEH) of a working copy holds more than once: their cell indexes, the number of rows whose "
        + "values differ between them, and up to 20 of those rows")
    @GetMapping(value = "/{id}/columns/{header}/duplicates", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<DuplicateColumn> getWorkingCopyDuplicateColumns(@PathVariable("id") String id,
        @Parameter(description = "SMH, SFH or SEH") @PathVariable("header") String header) {
        return reader.duplicates(parse(id), header);
    }

    @Operation(operationId = "getWorkingCopyLines", summary = "Returns raw lines of a working copy: count lines "
        + "(1 to 1000) from line from (1 to the line count + 1)")
    @GetMapping(value = "/{id}/lines", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<Line> getWorkingCopyLines(@PathVariable("id") String id, @RequestParam("from") long from,
        @RequestParam("count") int count) {
        return reader.lines(parse(id), from, count);
    }

    @Operation(operationId = "downloadWorkingCopy", summary = "Downloads the current text: tsv always, byte for "
        + "byte; json only when the last validation is of the current revision and found no error (else 409)")
    @ApiResponse(responseCode = "200", headers = @Header(name = "X-Working-Copy-Revision",
        description = "The revision of the copy's text that this download carries",
        schema = @Schema(type = "integer", format = "int64")), content = {
        @Content(mediaType = TSV, schema = @Schema(type = "string", format = "binary")),
        @Content(mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(type = "string", format = "binary"))})
    @GetMapping("/{id}/file")
    public void downloadWorkingCopy(@PathVariable("id") String id,
        @Parameter(description = "tsv or json") @RequestParam(value = "format", defaultValue = "tsv") String format,
        @Parameter(hidden = true) HttpServletResponse response) throws IOException {
        UUID uuid = parse(id);
        String f = format.toLowerCase(Locale.ROOT);
        if (!f.equals("tsv") && !f.equals("json")) {
            throw new IllegalArgumentException("format must be tsv or json.");
        }
        String fileName = copies.fileName(uuid);
        if (f.equals("tsv")) {
            Download out = new Download(response, TSV + ";charset=UTF-8", tsvName(fileName));
            copies.writeTsv(uuid, out, out::revision);
            out.finish();
        } else {
            Download out = new Download(response, MediaType.APPLICATION_JSON_VALUE, stem(fileName) + ".json");
            copies.writeJson(uuid, out, out::revision);
            out.finish();
        }
    }

    @Operation(operationId = "downloadWorkingCopyOriginal", summary = "Downloads the file as it was uploaded")
    @ApiResponse(responseCode = "200", content = @Content(mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE,
        schema = @Schema(type = "string", format = "binary")))
    @GetMapping("/{id}/original")
    public void downloadWorkingCopyOriginal(@PathVariable("id") String id,
        @Parameter(hidden = true) HttpServletResponse response) throws IOException {
        UUID uuid = parse(id);
        Download out = new Download(response, MediaType.APPLICATION_OCTET_STREAM_VALUE, copies.fileName(uuid));
        copies.writeOriginal(uuid, out);
        out.finish();
    }

    @Operation(operationId = "getWorkingCopyStillMissing", summary = "Lists the MUST and SHOULD rules of the copy's "
        + "repository rules that its current text does not meet yet, as the engine decides them. If the engine could "
        + "not read the text into a model, checked is false and every MUST and SHOULD rule is listed. 409 if no "
        + "validator here serves the text's version, the rules are of another version, or the copy has no "
        + "repository rules at all (nothing was checked, so nothing can be listed as missing)")
    @GetMapping(value = "/{id}/still-missing", produces = MediaType.APPLICATION_JSON_VALUE)
    public StillMissing getWorkingCopyStillMissing(@PathVariable("id") String id) {
        return copies.stillMissing(parse(id));
    }

    @Operation(operationId = "getWorkingCopyReport", summary = "Downloads the problems of the copy's last finished "
        + "check and how to fix them, as Markdown, with the line numbers of the copy as it was checked. A check of "
        + "an older revision still gives a report whose header says so; 409 if the copy has not been checked or its "
        + "last check gave no result")
    @ApiResponse(responseCode = "200", content = @Content(mediaType = MARKDOWN,
        schema = @Schema(type = "string", format = "binary")))
    @GetMapping("/{id}/report")
    public ResponseEntity<String> getWorkingCopyReport(@PathVariable("id") String id,
        @Parameter(description = "md") @RequestParam(value = "format", defaultValue = "md") String format) {
        UUID uuid = parse(id);
        if (!format.equals("md")) {
            throw new IllegalArgumentException("format must be md.");
        }
        String report = copies.resolutionReport(uuid);
        String name = copies.fileName(uuid) + "-copy-problems.md";
        boolean ascii = StandardCharsets.US_ASCII.newEncoder().canEncode(name);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename(name, ascii ? null : StandardCharsets.UTF_8).build().toString())
            .contentType(new MediaType("text", "markdown", StandardCharsets.UTF_8)).body(report);
    }

    private static UUID parse(String id) {
        return parse(id, "id");
    }

    /** As {@link #parse(String, String)}, but only the canonical form of 36 characters (as the JSON body reads it). */
    private static UUID parseCanonical(String value, String name) {
        UUID parsed = parse(value, name);
        if (!parsed.toString().equalsIgnoreCase(value)) {
            throw new IllegalArgumentException(name + " must be a UUID.");
        }
        return parsed;
    }

    private static UUID parse(String id, String name) {
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(name + " must be a UUID.");
        }
    }

    /** A JSON upload downloads as tab separated text under its stem; any other name is kept. */
    static String tsvName(String fileName) {
        return fileName.toLowerCase(Locale.ROOT).endsWith(".json") ? stem(fileName) + ".mzTab" : fileName;
    }

    static String stem(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    /**
     * The response body of a download. Its headers are set at the first byte,
     * so an error before it (409, 404, 503) is still answered as JSON by the
     * error advice.
     */
    private static final class Download extends OutputStream {

        static final String REVISION_HEADER = "X-Working-Copy-Revision";

        private final HttpServletResponse response;
        private final String contentType;
        private final String fileName;
        private OutputStream out;
        private Long revision;

        Download(HttpServletResponse response, String contentType, String fileName) {
            this.response = response;
            this.contentType = contentType;
            this.fileName = fileName;
        }

        /** The revision of the text, sent as {@link #REVISION_HEADER} with the first byte. */
        void revision(long revision) {
            this.revision = revision;
        }

        private OutputStream out() throws IOException {
            if (out == null) {
                response.setContentType(contentType);
                if (revision != null) {
                    response.setHeader(REVISION_HEADER, Long.toString(revision));
                }
                boolean ascii = StandardCharsets.US_ASCII.newEncoder().canEncode(fileName);
                response.setHeader(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                    .filename(fileName, ascii ? null : StandardCharsets.UTF_8).build().toString());
                out = response.getOutputStream();
            }
            return out;
        }

        @Override
        public void write(int b) throws IOException {
            out().write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out().write(b, off, len);
        }

        @Override
        public void flush() throws IOException {
            if (out != null) {
                out.flush();
            }
        }

        /** Sets the headers of an empty body too. */
        void finish() throws IOException {
            out().flush();
        }
    }
}
