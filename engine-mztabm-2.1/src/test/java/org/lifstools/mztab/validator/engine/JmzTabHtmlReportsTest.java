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

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.lifstools.mztab.validator.engine.api.ValidationLocation;
import org.lifstools.mztab.validator.engine.api.ValidationMessage;

class JmzTabHtmlReportsTest {

    private final JmzTabHtmlReports reports = new JmzTabHtmlReports(new ObjectMapper());

    @Test
    void isAvailable() {
        assertThat(reports.available()).isTrue();
    }

    @Test
    void writesEveryFieldTheReportModelCarriesAndDropsTheCause() throws IOException {
        ValidationLocation location = new ValidationLocation();
        location.setSection(ValidationLocation.Section.SML);
        location.setRowIndex(7);
        location.setColumn("exp_mass_to_charge_probe");
        location.setMetadataKey("ms_run[1]-location_probe");
        location.setMetadataGroup("ms_run_group_probe");
        location.setElementPath("/smallMoleculeSummary/probe");
        ValidationMessage message = new ValidationMessage();
        message.setCode("code_probe");
        message.setCategory(ValidationMessage.Category.CROSS_CHECK);
        message.setMessageType(ValidationMessage.MessageType.WARN);
        message.setMessage("message_probe");
        message.setLineNumber(4711L);
        message.setSuggestion("suggestion_probe");
        message.setRuleId("rule_probe");
        message.setLocation(location);
        message.setCause("cause_probe");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        reports.write(null, List.of(message), "source_probe.mztab", out);
        String html = out.toString(StandardCharsets.UTF_8);

        String data = embeddedData(html);
        assertThat(data).contains("\"code\":\"code_probe\"", "\"category\":\"cross_check\"",
            "\"message_type\":\"warn\"", "\"message\":\"message_probe\"", "\"line_number\":4711",
            "\"suggestion\":\"suggestion_probe\"", "\"rule_id\":\"rule_probe\"", "\"section\":\"sml\"",
            "\"row_index\":7", "\"column\":\"exp_mass_to_charge_probe\"",
            "\"metadata_key\":\"ms_run[1]-location_probe\"", "\"metadata_group\":\"ms_run_group_probe\"",
            "\"element_path\":\"/smallMoleculeSummary/probe\"", "\"source_file\":\"source_probe.mztab\"");
        assertThat(html).as("the report's message has no cause").doesNotContain("cause_probe");
    }

    /** The JSON block of the report page; the inlined Plotly code elsewhere in the page would match any number. */
    private static String embeddedData(String html) {
        int start = html.indexOf('>', html.indexOf("id=\"mztab-data\"")) + 1;
        return html.substring(start, html.indexOf("</script>", start));
    }
}
