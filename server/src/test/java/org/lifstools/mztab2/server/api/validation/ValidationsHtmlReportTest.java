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

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lifstools.mztab.validator.engine.api.ValidationLevel;
import org.lifstools.mztab.validator.engine.api.ValidationMessage;
import org.lifstools.mztab.validator.webapp.Application;
import org.lifstools.mztab.validator.engine.api.EngineError;
import org.lifstools.mztab.validator.engine.api.EngineErrorCode;
import org.lifstools.mztab.validator.webapp.engine.EngineRejection;
import org.lifstools.mztab.validator.webapp.engine.EngineRequestException;
import org.lifstools.mztab.validator.webapp.engine.HtmlReportUnavailableException;
import org.lifstools.mztab.validator.webapp.session.HtmlReportService;
import org.lifstools.mztab.validator.webapp.session.ProfileRef;
import org.lifstools.mztab.validator.webapp.session.UploadMissingException;
import org.lifstools.mztab.validator.webapp.session.ValidationOutcome;
import org.lifstools.mztab.validator.webapp.session.ValidationRecord;
import org.lifstools.mztab.validator.webapp.session.ValidationSessionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(classes = Application.class, properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@AutoConfigureMockMvc
class ValidationsHtmlReportTest {

    static final String CSP = "sandbox allow-scripts allow-downloads allow-popups allow-popups-to-escape-sandbox; "
        + "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data: blob:; "
        + "font-src data:; connect-src 'none'; base-uri 'none'; form-action 'none'; frame-ancestors 'self'";

    @TempDir
    static Path storageRoot;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("storage.location", () -> storageRoot.toString());
    }

    @Autowired
    MockMvc mvc;

    @MockitoBean
    HtmlReportService reports;

    @MockitoBean
    ValidationSessionService sessions;

    private UUID store(String name, org.lifstools.mztab.validator.webapp.session.ValidationStatus status) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.parse("2026-12-09T10:00:00Z");
        ValidationRecord record = new ValidationRecord(id, name, status, ValidationOutcome.PASSED,
            ValidationLevel.INFO, 100, ProfileRef.none(), "2.0.0-M", now, now, now, now.plusSeconds(3600), null,
            java.util.List.of(ValidationMessage.error("bad")), null, null, null, false, null);
        when(sessions.find(id)).thenReturn(Optional.of(record));
        return id;
    }

    private Path report(String html) throws IOException {
        Path file = Files.createTempFile("html-report-test-", ".html");
        Files.writeString(file, html);
        return file;
    }

    @Test
    void downloadsTheReport() throws Exception {
        UUID id = store("lipidomics.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        Path file = report("<html>ok</html>");
        when(reports.report(any())).thenReturn(Optional.of(file));

        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html")).andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "text/html;charset=UTF-8"))
            .andExpect(content().string("<html>ok</html>"))
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"lipidomics.mztab-report.html\""))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andExpect(header().string("Content-Security-Policy", CSP))
            .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"))
            .andExpect(header().longValue("Content-Length", 15));
        assertTrue(Files.exists(file), "the stored report stays");
    }

    @Test
    void opensTheReportSandboxed() throws Exception {
        UUID id = store("lipidomics.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        Path file = report("<html>ok</html>");
        when(reports.report(any())).thenReturn(Optional.of(file));

        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html&disposition=inline")).andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", "inline"))
            .andExpect(header().string("Content-Security-Policy", CSP))
            .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"))
            .andExpect(content().string("<html>ok</html>"));
        assertTrue(Files.exists(file));
    }

    @Test
    void aNonAsciiNameGetsAUtf8FileName() throws Exception {
        UUID id = store("Lipid-ä.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        Path file = report("<html/>");
        when(reports.report(any())).thenReturn(Optional.of(file));

        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html")).andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition",
                org.hamcrest.Matchers.containsString("filename*=UTF-8''Lipid-%C3%A4.mztab-report.html")));
    }

    @Test
    void anUnfinishedValidationIs409() throws Exception {
        for (var status : new org.lifstools.mztab.validator.webapp.session.ValidationStatus[] {
            org.lifstools.mztab.validator.webapp.session.ValidationStatus.RUNNING,
            org.lifstools.mztab.validator.webapp.session.ValidationStatus.FAILED}) {
            UUID id = store("a.mztab", status);
            mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("The validation has not finished yet."));
        }
        verify(reports, never()).report(any());
    }

    @Test
    void aLineWithoutReportIs409() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        when(reports.report(any())).thenThrow(new HtmlReportUnavailableException("2.0"));
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html")).andExpect(status().isConflict())
            .andExpect(jsonPath("$.message")
                .value("The HTML report is not available for mzTab-M 2.0 on this server."));
    }

    @Test
    void aReportTimeoutIs504NotUnavailable() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        when(reports.report(any())).thenThrow(new org.lifstools.mztab.validator.webapp.engine.ReportTimeoutException(
            "2.1", new java.net.SocketTimeoutException("read")));
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html")).andExpect(status().isGatewayTimeout())
            .andExpect(jsonPath("$.message").value("The report took too long to build."));
    }

    @Test
    void aBusyEngineIs503WithTheBusyMessage() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        when(reports.report(any())).thenThrow(new org.lifstools.mztab.validator.webapp.engine.EngineBusyException(
            java.time.Duration.ofSeconds(5)));
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html"))
            .andExpect(status().isServiceUnavailable()).andExpect(header().string("Retry-After", "5"))
            .andExpect(jsonPath("$.message").value(
                org.lifstools.mztab.validator.webapp.service.validation.SynchronousLimiter.BUSY));
    }

    @Test
    void aValidationDeletedWhileItsReportWasBuiltIs404() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        when(reports.report(any())).thenReturn(Optional.empty());
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html")).andExpect(status().isNotFound());
    }

    @Test
    void otherResponsesStillMayNotBeFramed() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=csv")).andExpect(status().isOk())
            .andExpect(header().string("X-Frame-Options", "DENY"));
    }

    @Test
    void anUnknownIdIs404() throws Exception {
        mvc.perform(get("/rest/v2/validations/" + UUID.randomUUID() + "/report?format=html"))
            .andExpect(status().isNotFound());
    }

    @Test
    void anUnknownDispositionIs400() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html&disposition=zip"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.message").value("disposition must be attachment or inline."));
        verify(reports, never()).report(any());
    }

    @Test
    void aRangeRequestGetsTheWholeReport() throws Exception {
        for (String range : new String[] {"bytes=", "bytes=5-9,0-4"}) {
            UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
            Path file = report("<html>ok</html>");
            when(reports.report(any())).thenReturn(Optional.of(file));
            mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html").header("Range", range))
                .andExpect(status().isOk()).andExpect(content().string("<html>ok</html>"))
                .andExpect(header().doesNotExist("Accept-Ranges"));
            assertTrue(Files.exists(file), "the stored report stays after Range: " + range);
        }
    }

    @Test
    void anIoFailureIs500WithTheJsonShape() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        when(reports.report(any())).thenThrow(new IOException("disk"));
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html"))
            .andExpect(status().isInternalServerError())
            .andExpect(header().string("Content-Type", "application/json"))
            .andExpect(jsonPath("$.status").value("INTERNAL_SERVER_ERROR"))
            .andExpect(jsonPath("$.message").value(RestErrorAdvice.IO_FAILED))
            .andExpect(jsonPath("$.path").value("/rest/v2/validations/" + id + "/report"));
    }

    @Test
    void aClientThatWentAwayGetsNoErrorBody() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        when(reports.report(any())).thenThrow(new IOException("write failed", new IOException("Broken pipe")));
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html"))
            .andExpect(content().string(""));
    }

    @Test
    void aMissingUploadIs410() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        when(reports.report(any())).thenThrow(new UploadMissingException(id));
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html")).andExpect(status().isGone())
            .andExpect(jsonPath("$.status").value("GONE"))
            .andExpect(jsonPath("$.message").value(RestErrorAdvice.UPLOAD_GONE));
    }

    @Test
    void anEngineRefusalIs422WithTheEnginesReason() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        when(reports.report(any())).thenThrow(new EngineRequestException(
            new EngineError(EngineErrorCode.INVALID_REQUEST, "Too many messages: 501 is over the cap of 500.")));
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html"))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.message").value("Too many messages: 501 is over the cap of 500."));
    }

    @Test
    void anEngineTooLargeRefusalIs413() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        when(reports.report(any())).thenThrow(new EngineRequestException(
            new EngineError(EngineErrorCode.FILE_TOO_LARGE, "The file is larger than the upload limit.")));
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html"))
            .andExpect(status().isPayloadTooLarge())
            .andExpect(jsonPath("$.message").value("The file is larger than the upload limit."));
    }

    @Test
    void anEngineRejectionIs422QuotingItsFirstMessage() throws Exception {
        UUID id = store("a.mztab", org.lifstools.mztab.validator.webapp.session.ValidationStatus.FINISHED);
        when(reports.report(any())).thenThrow(new EngineRejection(java.util.List.of(
            ValidationMessage.error("mzTab-M 2.0 is not read by this engine."), ValidationMessage.error("second"))));
        mvc.perform(get("/rest/v2/validations/" + id + "/report?format=html"))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.message")
                .value(RestErrorAdvice.ENGINE_REJECTED + "mzTab-M 2.0 is not read by this engine."));
    }
}
