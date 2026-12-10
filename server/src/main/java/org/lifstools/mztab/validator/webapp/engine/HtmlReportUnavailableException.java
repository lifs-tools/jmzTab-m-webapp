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
package org.lifstools.mztab.validator.webapp.engine;

/** The engine of a line cannot write an HTML report (HTTP 501), or the file has no engine on this server. */
public class HtmlReportUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String line;

    public HtmlReportUnavailableException(String line) {
        super("The HTML report is not available for mzTab-M " + line + ".");
        this.line = line;
    }

    /** The version line, or the declared version when it has no engine. */
    public String line() {
        return line;
    }
}
