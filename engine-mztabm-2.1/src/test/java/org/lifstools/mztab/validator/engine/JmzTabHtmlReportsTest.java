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

        assertThat(html).contains("code_probe", "cross_check", "message_probe", "4711", "suggestion_probe",
            "rule_probe", "exp_mass_to_charge_probe", "ms_run[1]-location_probe", "ms_run_group_probe",
            "/smallMoleculeSummary/probe", "source_probe.mztab");
        assertThat(html).as("the report's message has no cause").doesNotContain("cause_probe");
    }
}
