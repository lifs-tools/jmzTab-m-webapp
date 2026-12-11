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
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import okhttp3.mockwebserver.Dispatcher;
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
    private EngineRegistry registry;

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
        registry = new EngineRegistry(engines);
        service = new HtmlReportService(storage, registry);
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
        Path report = service.report(record("MTD\tmzTab-ID\tx\n")).orElseThrow();
        assertEquals("<html>20</html>", Files.readString(report));
        RecordedRequest request = engine20.takeRequest();
        assertTrue(request.getPath().startsWith("/engine/v1/reports/html?fileName=f.mztab"), request.getPath());
        assertEquals(0, engine21.getRequestCount());
    }

    @Test
    void aDeclaredVersionRoutesToItsLine() throws Exception {
        engine21.enqueue(new MockResponse().setBody("<html>21</html>"));
        service.report(record("MTD\tmzTab-version\t2.1.0-M\n")).orElseThrow();
        assertEquals(1, engine21.getRequestCount());
        assertEquals(0, engine20.getRequestCount());
    }

    @Test
    void anUnroutedVersionIsUnavailable() throws Exception {
        HtmlReportUnavailableException e = assertThrows(HtmlReportUnavailableException.class,
            () -> service.report(record("MTD\tmzTab-version\t1.0.0\n")));
        assertEquals("1.0.0", e.line());
        assertEquals(0, engine20.getRequestCount());
    }

    @Test
    void anEngineWithoutTheReportIsUnavailableWithItsLine() throws Exception {
        engine20.enqueue(new MockResponse().setResponseCode(501).setHeader("Content-Type", "application/json")
            .setBody("{\"code\":\"html_report_unavailable\",\"message\":\"no\"}"));
        HtmlReportUnavailableException e = assertThrows(HtmlReportUnavailableException.class,
            () -> service.report(record("MTD\tmzTab-version\t2.0.0-M\n")));
        assertEquals("2.0", e.line());
    }

    private static java.util.Set<String> spooled() throws IOException {
        try (var files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return files.map(f -> f.getFileName().toString())
                .filter(n -> n.startsWith("mztab-report-") || n.startsWith("mztab-validation-")).collect(
                    java.util.stream.Collectors.toSet());
        }
    }

    @Test
    void aFailingEngineLeavesNeitherTheSpooledUploadNorTheTarget() throws Exception {
        engine20.enqueue(new MockResponse().setResponseCode(500).setHeader("Content-Type", "application/json")
            .setBody("{\"code\":\"internal\",\"message\":\"x\"}"));
        ValidationRecord record = record("MTD\tmzTab-ID\tx\n");
        java.util.Set<String> before = spooled();
        assertThrows(org.lifstools.mztab.validator.webapp.engine.EngineUnavailableException.class,
            () -> service.report(record));
        assertTrue(before.containsAll(spooled()), "files left behind: " + spooled());
    }

    @Test
    void anEngineKnownToWriteNoReportIsNotSentTheUpload() throws Exception {
        engine20.enqueue(new MockResponse().setHeader("Content-Type", "application/json").setBody(
            "{\"line\":\"2.0\",\"mzTabVersions\":[\"2.0.0-M\"],\"jmztabmVersion\":\"1.0.8\",\"build\":\"b\","
            + "\"maxUploadBytes\":1000,\"maxConcurrentJobs\":1,\"htmlReport\":false}"));
        registry.refresh("2.0");
        assertEquals(1, engine20.getRequestCount());
        java.util.Set<String> before = spooled();
        HtmlReportUnavailableException e = assertThrows(HtmlReportUnavailableException.class,
            () -> service.report(record("MTD\tmzTab-version\t2.0.0-M\n")));
        assertEquals("2.0", e.line());
        assertEquals(1, engine20.getRequestCount(), "only the info request, no upload");
        assertTrue(before.containsAll(spooled()));
    }

    @Test
    void theReportIsStoredWithTheValidationAndServedFromThereAfterwards() throws Exception {
        engine20.enqueue(new MockResponse().setBody("<html>20</html>"));
        ValidationRecord record = record("MTD\tmzTab-ID\tx\n");
        java.util.Set<String> before = spooled();
        Path first = service.report(record).orElseThrow();
        assertEquals(storage.existingFile(record.id(), SLOT.REPORT, HtmlReportService.REPORT), Optional.of(first));
        Path second = service.report(record).orElseThrow();
        assertEquals(first, second);
        assertEquals("<html>20</html>", Files.readString(second));
        assertEquals(1, engine20.getRequestCount(), "built once");
        assertTrue(before.containsAll(spooled()), "no temporary file is left: " + spooled());
    }

    @Test
    void concurrentRequestsShareOneBuild() throws Exception {
        engine20.enqueue(new MockResponse().setBody("<html>20</html>").setBodyDelay(400, TimeUnit.MILLISECONDS));
        engine20.enqueue(new MockResponse().setBody("<html>second build</html>"));
        ValidationRecord record = record("MTD\tmzTab-ID\tx\n");
        ExecutorService pool = Executors.newFixedThreadPool(3);
        try {
            List<Future<Optional<Path>>> requests = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                requests.add(pool.submit(() -> service.report(record)));
            }
            for (Future<Optional<Path>> request : requests) {
                assertEquals("<html>20</html>", Files.readString(request.get(10, TimeUnit.SECONDS).orElseThrow()));
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, engine20.getRequestCount());
    }

    @Test
    void aFailedBuildStoresNothingAndTheNextRequestTriesAgain() throws Exception {
        engine20.enqueue(new MockResponse().setResponseCode(500).setHeader("Content-Type", "application/json")
            .setBody("{\"code\":\"internal\",\"message\":\"x\"}"));
        engine20.enqueue(new MockResponse().setBody("<html>20</html>"));
        ValidationRecord record = record("MTD\tmzTab-ID\tx\n");
        assertThrows(org.lifstools.mztab.validator.webapp.engine.EngineUnavailableException.class,
            () -> service.report(record));
        assertEquals(Optional.empty(), storage.existingFile(record.id(), SLOT.REPORT, HtmlReportService.REPORT));
        assertEquals("<html>20</html>", Files.readString(service.report(record).orElseThrow()));
        assertEquals(2, engine20.getRequestCount());
    }

    @Test
    void aValidationDeletedDuringTheBuildLeavesNothingBehind() throws Exception {
        ValidationRecord record = record("MTD\tmzTab-ID\tx\n");
        engine20.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                storage.deleteAll(record.id());
                return new MockResponse().setBody("<html>20</html>");
            }
        });
        assertEquals(Optional.empty(), service.report(record));
        assertFalse(storage.sessions().anyMatch(record.id()::equals), "the deleted validation stays deleted");
    }

    @Test
    void anEngineWithUnknownInfoIsStillTried() throws Exception {
        engine20.enqueue(new MockResponse().setBody("<html>20</html>"));
        service.report(record("MTD\tmzTab-version\t2.0.0-M\n")).orElseThrow();
        assertEquals(1, engine20.getRequestCount());
    }
}
