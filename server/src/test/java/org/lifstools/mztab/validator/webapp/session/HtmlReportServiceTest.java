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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lifstools.mztab.validator.engine.api.ValidationLevel;
import org.lifstools.mztab.validator.engine.api.ValidationMessage;
import org.lifstools.mztab.validator.webapp.engine.EngineRegistry;
import org.lifstools.mztab.validator.webapp.engine.EnginesProperties;
import org.lifstools.mztab.validator.webapp.engine.HtmlReportUnavailableException;
import org.lifstools.mztab.validator.webapp.service.StorageService.SLOT;
import org.lifstools.mztab.validator.webapp.service.storage.FileSystemStorageService;
import org.lifstools.mztab.validator.webapp.service.storage.StorageProperties;

class HtmlReportServiceTest {

    @TempDir
    Path root;

    private MockWebServer engine20;
    private MockWebServer engine21;
    private FileSystemStorageService storage;
    private HtmlReportService service;

    @BeforeEach
    void setUp() throws IOException {
        StorageProperties properties = new StorageProperties();
        properties.setLocation(root.toString());
        storage = new FileSystemStorageService(properties);
        storage.init();
        engine20 = new MockWebServer();
        engine20.start();
        engine21 = new MockWebServer();
        engine21.start();
        EnginesProperties engines = new EnginesProperties("2.0", List.of(
            new EnginesProperties.Engine("2.0", engine20.url("/").uri()),
            new EnginesProperties.Engine("2.1", engine21.url("/").uri())), Duration.ofSeconds(2),
            Duration.ofSeconds(5), null);
        service = new HtmlReportService(storage, new EngineRegistry(engines));
    }

    @AfterEach
    void tearDown() throws IOException {
        engine20.shutdown();
        engine21.shutdown();
    }

    private ValidationRecord record(String upload) {
        UUID id = UUID.randomUUID();
        storage.write(id, SLOT.MZTABFILE, ValidationSessionService.UPLOAD,
            new ByteArrayInputStream(upload.getBytes(StandardCharsets.UTF_8)));
        Instant now = Instant.parse("2026-12-09T10:00:00Z");
        return new ValidationRecord(id, "f.mztab", ValidationStatus.FINISHED, ValidationOutcome.PASSED,
            ValidationLevel.INFO, 100, ProfileRef.none(), null, now, now, now, now.plusSeconds(60), null,
            List.of(ValidationMessage.error("bad")), null, null, null, false, null);
    }

    @Test
    void aFileWithoutVersionRoutesToTheDefaultLine() throws Exception {
        engine20.enqueue(new MockResponse().setBody("<html>20</html>"));
        Path report = service.build(record("MTD\tmzTab-ID\tx\n"));
        try {
            assertEquals("<html>20</html>", Files.readString(report));
        } finally {
            Files.deleteIfExists(report);
        }
        RecordedRequest request = engine20.takeRequest();
        assertTrue(request.getPath().startsWith("/engine/v1/reports/html?fileName=f.mztab"), request.getPath());
        assertEquals(0, engine21.getRequestCount());
    }

    @Test
    void aDeclaredVersionRoutesToItsLine() throws Exception {
        engine21.enqueue(new MockResponse().setBody("<html>21</html>"));
        Path report = service.build(record("MTD\tmzTab-version\t2.1.0-M\n"));
        Files.deleteIfExists(report);
        assertEquals(1, engine21.getRequestCount());
        assertEquals(0, engine20.getRequestCount());
    }

    @Test
    void anUnroutedVersionIsUnavailable() throws Exception {
        HtmlReportUnavailableException e = assertThrows(HtmlReportUnavailableException.class,
            () -> service.build(record("MTD\tmzTab-version\t1.0.0\n")));
        assertEquals("1.0.0", e.line());
        assertEquals(0, engine20.getRequestCount());
    }

    @Test
    void anEngineWithoutTheReportIsUnavailableWithItsLine() throws Exception {
        engine20.enqueue(new MockResponse().setResponseCode(501).setHeader("Content-Type", "application/json")
            .setBody("{\"code\":\"html_report_unavailable\",\"message\":\"no\"}"));
        HtmlReportUnavailableException e = assertThrows(HtmlReportUnavailableException.class,
            () -> service.build(record("MTD\tmzTab-version\t2.0.0-M\n")));
        assertEquals("2.0", e.line());
    }
}
