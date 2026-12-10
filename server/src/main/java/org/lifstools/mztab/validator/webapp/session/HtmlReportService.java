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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.lifstools.mztab.validator.webapp.engine.EngineRegistry;
import org.lifstools.mztab.validator.webapp.engine.EngineRegistry.RouteDecision;
import org.lifstools.mztab.validator.webapp.engine.HtmlReportUnavailableException;
import org.lifstools.mztab.validator.webapp.service.StorageService;
import org.lifstools.mztab.validator.webapp.service.StorageService.SLOT;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Has the engine of the upload's version line write the HTML report of a validation: the stored upload and the
 * stored messages go to the engine, which writes the report.
 */
@Service
public class HtmlReportService {

    private final StorageService storage;
    private final EngineRegistry registry;

    @Autowired
    public HtmlReportService(StorageService storage, EngineRegistry registry) {
        this.storage = storage;
        this.registry = registry;
    }

    /**
     * Builds the report.
     *
     * @return a temporary file holding the report; the caller deletes it
     * @throws HtmlReportUnavailableException if the upload has no engine here, or its engine writes no report
     * @throws IOException if the upload cannot be read or the report cannot be written
     */
    public Path build(ValidationRecord record) throws IOException {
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
