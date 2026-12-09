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

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The LIFS theme of the HTML report: {@code report-theme/lifs-report.css} with its fonts inlined as data URLs. */
final class LifsReportTheme {

    private static final String DIR = "/report-theme/";
    private static final Pattern FONT_URL = Pattern.compile("url\\(font:([^)]+)\\)");

    private static volatile String css;

    private LifsReportTheme() {
    }

    /** The theme's CSS, assembled once. */
    static String css() {
        String result = css;
        if (result == null) {
            synchronized (LifsReportTheme.class) {
                result = css;
                if (result == null) {
                    result = assemble();
                    css = result;
                }
            }
        }
        return result;
    }

    private static String assemble() {
        String template = new String(read("lifs-report.css"), StandardCharsets.UTF_8);
        return FONT_URL.matcher(template).replaceAll(m -> Matcher.quoteReplacement(
            "url(data:font/woff2;base64," + Base64.getEncoder().encodeToString(read("fonts/" + m.group(1))) + ")"));
    }

    private static byte[] read(String name) {
        try (InputStream in = LifsReportTheme.class.getResourceAsStream(DIR + name)) {
            if (in == null) {
                throw new IllegalStateException("The report theme file " + name + " is missing.");
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("The report theme file " + name + " cannot be read.", e);
        }
    }
}
