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

/** The engine did not finish writing a report within the job timeout: reachable, but too slow for this file. */
public class ReportTimeoutException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String line;

    public ReportTimeoutException(String line, Throwable cause) {
        super("The engine for mzTab-M " + line + " did not finish the report in time.", cause);
        this.line = line;
    }

    /** The version line of the engine. */
    public String line() {
        return line;
    }
}
