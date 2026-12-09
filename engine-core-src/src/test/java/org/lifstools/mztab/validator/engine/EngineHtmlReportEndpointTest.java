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

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

/** {@code POST /engine/v1/reports/html}: the jmzTab-m report of a file and its messages, in the LIFS theme. */
class EngineHtmlReportEndpointTest extends EngineContextTest {

    private static final String REPORT = "/engine/v1/reports/html";
    private static final String MESSAGES = "[{\"code\":\"x\",\"category\":\"logical\",\"message_type\":\"warn\","
        + "\"message\":\"Marker 4711\",\"line_number\":3}]";
    /** Has a version line of the 2.1 line but no model: jmzTab-m cannot build one from a broken metadata line. */
    private static final String NO_MODEL = "MTD\tmzTab-version\t2.1.0-M\nMTD\tbroken\n";

    @Test
    void writesTheReportWithTheGivenMessages() throws Exception {
        assumeTrue(servesTwoOne());
        String html = report(ofThisLine(Fixtures.LIPIDOMICS));
        assertThat(html).contains("id=\"mztab-data\"", "Marker 4711", "lipidomics.mztab", "font-src data:",
            "data:font/woff2;base64,");
    }

    @Test
    void aFileWithoutModelGivesAMessagesOnlyReport() throws Exception {
        assumeTrue(servesTwoOne());
        String html = report(NO_MODEL.getBytes(StandardCharsets.UTF_8));
        assertThat(html).contains("Marker 4711");
        assertThat(embeddedData(html)).contains("\"mztab\":null");
    }

    /** The declared-version rule: JSON without a version declares none, so the engine does not refuse it. */
    @Test
    void aJsonUploadThatIsNoMzTabAndDeclaresNoVersionGivesAMessagesOnlyReport() throws Exception {
        assumeTrue(servesTwoOne());
        String html = report("{\"nope\":true}".getBytes(StandardCharsets.UTF_8));
        assertThat(embeddedData(html)).contains("\"mztab\":null");
    }

    @Test
    void theReportIsNotImplementedWithoutTheReportModule() throws Exception {
        assumeTrue(!servesTwoOne());
        mvc.perform(request(ofThisLine(Fixtures.LIPIDOMICS)))
            .andExpect(status().isNotImplemented())
            .andExpect(jsonPath("$.code").value("html_report_unavailable"));
    }

    @Nested
    @TestPropertySource(properties = "spring.servlet.multipart.max-file-size=1KB")
    class UploadLimit {

        @Autowired
        MockMvc mvc;

        @Test
        void aTooLargeFileIs413() throws Exception {
            assumeTrue(servesTwoOne());
            mvc.perform(request(ofThisLine(Fixtures.LIPIDOMICS)))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.code").value("file_too_large"));
        }
    }

    private String report(byte[] file) throws Exception {
        var result = mvc.perform(request(file)).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(result.getContentType()).isEqualToIgnoringCase("text/html;charset=UTF-8");
        return result.getContentAsString(StandardCharsets.UTF_8);
    }

    private static MockMultipartHttpServletRequestBuilder request(byte[] file) {
        return (MockMultipartHttpServletRequestBuilder) multipart(REPORT)
            .file(new MockMultipartFile("file", "lipidomics.mztab", "text/plain", file))
            .file(new MockMultipartFile("messages", "", MediaType.APPLICATION_JSON_VALUE,
                MESSAGES.getBytes(StandardCharsets.UTF_8)))
            .param("fileName", "lipidomics.mztab");
    }

    /** The JSON block of the report page. */
    private static String embeddedData(String html) {
        int open = html.indexOf("id=\"mztab-data\"");
        int start = html.indexOf('>', open) + 1;
        return html.substring(start, html.indexOf("</script>", start));
    }

    private boolean servesTwoOne() {
        return Arrays.stream(mzTabVersions).map(String::strip).anyMatch(v -> v.startsWith("2.1."));
    }
}
