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
import java.io.OutputStream;
import java.util.List;
import org.lifstools.mztab.validator.engine.api.ValidationMessage;
import org.lifstools.mztab2.model.MzTab;
import org.springframework.lang.Nullable;

/**
 * Writes the standalone HTML report of a validation. Shared engine code reaches the report module only through
 * this interface: engines of lines without the module compile a stub ({@code src/no-html}), the others the real
 * implementation ({@code src/html}).
 */
public interface HtmlReports {

    /** Whether this engine can write HTML reports. */
    boolean available();

    /**
     * Writes the report.
     *
     * @param mzTab the parsed file, or null for a report of the messages alone
     * @param messages the validation messages to list
     * @param fileName the name of the validated file, may be null
     * @param out where to write the HTML
     * @throws IOException if writing fails
     * @throws UnsupportedOperationException if {@link #available()} is false
     */
    void write(@Nullable MzTab mzTab, List<ValidationMessage> messages, @Nullable String fileName, OutputStream out)
        throws IOException;
}
