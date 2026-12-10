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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class LifsReportThemeTest {

    private static final Pattern HEX = Pattern.compile("#[0-9A-Fa-f]{6}\\b");

    @Test
    void everyColourIsALifsToken() throws IOException {
        String tokens = Files.readString(Path.of(System.getProperty("basedir"))
            .resolve("../frontend/projects/webapp/src/styles/_lifs-tokens.scss")).toLowerCase();
        String css;
        try (InputStream in = getClass().getResourceAsStream("/report-theme/lifs-report.css")) {
            css = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        for (String line : css.split("\\R")) {
            if (line.contains("/* ramp */")) {
                continue; // the heat ramp is left to the builder by the spec
            }
            Matcher m = HEX.matcher(line);
            while (m.find()) {
                assertThat(tokens).as("%s in: %s", m.group(), line.strip()).contains(m.group().toLowerCase());
            }
        }
    }

    @Test
    void fontsAreInlined() {
        String css = LifsReportTheme.css();
        assertThat(css).doesNotContain("url(font:");
        assertThat(css.split(Pattern.quote("data:font/woff2;base64,"), -1)).hasSize(5);
    }

    @Test
    void noClosingStyleTag() {
        assertThat(LifsReportTheme.css().toLowerCase()).doesNotContain("</style");
    }
}
