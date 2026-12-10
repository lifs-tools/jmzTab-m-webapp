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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.file.Path;
import okhttp3.mockwebserver.Dispatcher;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lifstools.mztab.validator.webapp.Application;
import org.lifstools.mztab.validator.webapp.engine.EngineRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** The engine flag for the HTML report: 2.1 stub reports it, 2.0 is down. */
@SpringBootTest(classes = Application.class, properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false", "ga.id="})
@AutoConfigureMockMvc
class AppInfoApiControllerHtmlReportTest {

    @TempDir
    static Path storageRoot;

    static MockWebServer engine21;
    static int deadPort;

    @BeforeAll
    static void start() throws IOException {
        engine21 = new MockWebServer();
        engine21.setDispatcher(new Dispatcher() {
            @Override
            public MockResponse dispatch(RecordedRequest request) {
                return new MockResponse().setHeader("Content-Type", "application/json").setBody(
                    "{\"line\":\"2.1\",\"mzTabVersions\":[\"2.1.0-M\"],\"jmztabmVersion\":\"2.1.0\","
                    + "\"build\":\"b\",\"maxUploadBytes\":67108864,\"maxConcurrentJobs\":2,\"htmlReport\":true}");
            }
        });
        engine21.start();
        try (ServerSocket s = new ServerSocket(0)) {
            deadPort = s.getLocalPort();
        }
    }

    @AfterAll
    static void stop() throws IOException {
        engine21.shutdown();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("storage.location", () -> storageRoot.toString());
        registry.add("engines.default-line", () -> "2.0");
        registry.add("engines.mztabm[0].line", () -> "2.0");
        registry.add("engines.mztabm[0].url", () -> "http://localhost:" + deadPort);
        registry.add("engines.mztabm[1].line", () -> "2.1");
        registry.add("engines.mztabm[1].url", () -> engine21.url("/").toString());
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    EngineRegistry registry;

    @Test
    void engineCarriesHtmlReport() throws Exception {
        registry.refresh("2.0");
        registry.refresh("2.1");
        mvc.perform(get("/rest/v2/app-info")).andExpect(status().isOk())
            .andExpect(jsonPath("$.engines[?(@.line=='2.1')].htmlReport").value(true))
            .andExpect(jsonPath("$.engines[?(@.line=='2.1')].available").value(true))
            .andExpect(jsonPath("$.engines[?(@.line=='2.0')].htmlReport").value(false))
            .andExpect(jsonPath("$.engines[?(@.line=='2.0')].available").value(false));
    }
}
