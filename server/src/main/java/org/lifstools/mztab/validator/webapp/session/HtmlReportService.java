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
package org.lifstools.mztab.validator.webapp.session;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import org.lifstools.mztab.validator.webapp.engine.EngineRegistry;
import org.lifstools.mztab.validator.webapp.engine.EngineRegistry.RouteDecision;
import org.lifstools.mztab.validator.webapp.engine.HtmlReportUnavailableException;
import org.lifstools.mztab.validator.webapp.service.StorageService;
import org.lifstools.mztab.validator.webapp.service.StorageService.SLOT;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * The HTML report of a validation, written by the engine of the upload's version line from the stored upload and
 * the stored messages. The report of a finished validation never changes, so it is built once and kept with the
 * validation (slot {@link SLOT#REPORT}); it goes when the validation goes.
 */
@Service
public class HtmlReportService {

    /** The name of the stored report in its slot. */
    static final String REPORT = "report.html";

    private final StorageService storage;
    private final EngineRegistry registry;
    /** The builds in progress, so that a second request for the same report waits for the first build. */
    private final ConcurrentHashMap<UUID, CompletableFuture<Optional<Path>>> building = new ConcurrentHashMap<>();

    @Autowired
    public HtmlReportService(StorageService storage, EngineRegistry registry) {
        this.storage = storage;
        this.registry = registry;
    }

    /**
     * The stored report of a finished validation, built by its engine on the first request. Concurrent requests for
     * the same validation share one build; a build that fails stores nothing, so the next request tries again.
     *
     * @return the stored report, which the caller must not delete; empty if the validation was deleted meanwhile
     * @throws HtmlReportUnavailableException if the upload has no engine here, or its engine writes no report
     * @throws IOException if the upload cannot be read or the report cannot be written
     */
    public Optional<Path> report(ValidationRecord record) throws IOException {
        UUID id = record.id();
        Optional<Path> stored = storage.existingFile(id, SLOT.REPORT, REPORT);
        if (stored.isPresent()) {
            return stored;
        }
        CompletableFuture<Optional<Path>> mine = new CompletableFuture<>();
        CompletableFuture<Optional<Path>> running = building.putIfAbsent(id, mine);
        if (running != null) {
            return await(running);
        }
        try {
            // a build that ended between the first look and putIfAbsent has stored the report by now
            Optional<Path> report = storage.existingFile(id, SLOT.REPORT, REPORT);
            if (report.isEmpty()) {
                report = buildAndStore(record);
            }
            mine.complete(report);
            return report;
        } catch (IOException | RuntimeException e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            building.remove(id, mine);
        }
    }

    private static Optional<Path> await(CompletableFuture<Optional<Path>> build) throws IOException {
        try {
            return build.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while waiting for the report");
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) {
                throw io;
            }
            if (e.getCause() instanceof RuntimeException rt) {
                throw rt;
            }
            throw new IllegalStateException(e.getCause());
        }
    }

    private Optional<Path> buildAndStore(ValidationRecord record) throws IOException {
        UUID id = record.id();
        Path built = build(record);
        try (InputStream in = Files.newInputStream(built)) {
            storage.write(id, SLOT.REPORT, REPORT, in);
        } finally {
            ValidationRunner.deleteQuietly(built);
        }
        // Writing recreates the directory of a validation deleted during the build: then take it away again.
        if (storage.existingFile(id, SLOT.MZTABFILE, ValidationSessionService.UPLOAD).isEmpty()) {
            storage.deleteAll(id);
            return Optional.empty();
        }
        return storage.existingFile(id, SLOT.REPORT, REPORT);
    }

    /** Has the engine write the report into a temporary file, which the caller deletes. */
    private Path build(ValidationRecord record) throws IOException {
        Path upload = null;
        Path target = null;
        try {
            upload = ValidationRunner.toTempFile(storage.read(record.id(), SLOT.MZTABFILE,
                ValidationSessionService.UPLOAD).orElseThrow(() -> new IllegalStateException(
                "The upload of validation " + record.id() + " is missing")), ".mztab");
            Optional<String> declared = ValidationRunner.declaredVersion(upload);
            RouteDecision decision = registry.route(declared);
            if (!(decision instanceof RouteDecision.Routed routed)) {
                throw new HtmlReportUnavailableException(declared.orElse(registry.defaultLine()));
            }
            // an engine known to write no report: do not spool and post the whole upload only to be told so
            if (registry.lastKnownInfo().getOrDefault(routed.line(), Optional.empty())
                .map(info -> !info.htmlReport()).orElse(false)) {
                throw new HtmlReportUnavailableException(routed.line());
            }
            target = Files.createTempFile("mztab-report-", ".html");
            return routed.engine().htmlReport(upload, record.messages(), record.fileName(), target);
        } catch (RuntimeException | IOException e) {
            ValidationRunner.deleteQuietly(target);
            throw e;
        } finally {
            ValidationRunner.deleteQuietly(upload);
        }
    }
}
