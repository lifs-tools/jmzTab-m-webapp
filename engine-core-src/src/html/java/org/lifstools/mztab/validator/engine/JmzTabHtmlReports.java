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

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.OutputStream;
import java.util.List;
import org.lifstools.mztab.validator.engine.api.ValidationMessage;
import org.lifstools.mztab2.html.HtmlReportOptions;
import org.lifstools.mztab2.html.MzTabHtmlWriter;
import org.lifstools.mztab2.html.PlotlyMode;
import org.lifstools.mztab2.model.MzTab;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/** Writes HTML reports with jmztabm-html, for the engines of lines that ship it. */
@Component
public class JmzTabHtmlReports implements HtmlReports {

    private final ObjectMapper mapper;

    public JmzTabHtmlReports(ObjectMapper objectMapper) {
        // the contract message may carry properties the jmzTab-m model does not know
        this.mapper = objectMapper.copy().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public void write(@Nullable MzTab mzTab, List<ValidationMessage> messages, @Nullable String fileName,
        OutputStream out) throws IOException {
        List<org.lifstools.mztab2.model.ValidationMessage> converted = messages.stream()
            .map(m -> mapper.convertValue(m, org.lifstools.mztab2.model.ValidationMessage.class)).toList();
        new MzTabHtmlWriter(HtmlReportOptions.defaults().withPlotly(PlotlyMode.INLINE).withSourceFileName(fileName)
                .withExtraCss(LifsReportTheme.css()))
            .write(mzTab, converted, out);
    }
}
