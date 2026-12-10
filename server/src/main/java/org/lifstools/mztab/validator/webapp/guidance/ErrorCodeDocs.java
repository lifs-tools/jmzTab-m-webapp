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
package org.lifstools.mztab.validator.webapp.guidance;

import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * The documentation of every code the validators of the mzTab-M lines report: jmzTab-m's texts from the
 * committed code lists ({@link ErrorCodeList}), and the common problems of the guidance catalog that explain
 * a code.
 */
@Component
public class ErrorCodeDocs {

    /** The jmzTab-m line that validates each mzTab-M line. */
    static final Map<String, String> VALIDATORS = Map.of("2.0", "jmzTab-m 1.0.x", "2.1", "jmzTab-m 2.1.x");

    /**
     * The codes of one mzTab-M line.
     *
     * @param line the mzTab-M line, e.g. {@code 2.0}
     * @param validator the jmzTab-m line that validates it, e.g. {@code jmzTab-m 1.0.x}
     * @param codes the codes, in the order of their numbers
     */
    public record LineCodes(String line, String validator, List<ValidatorCode> codes) {

    }

    /**
     * A code the validator of a line reports.
     *
     * @param typeCode the level and number, as validation messages name the code, e.g. {@code Error-2073}
     * @param code the number
     * @param level {@code Error}, {@code Warn} or {@code Info}
     * @param keyword jmzTab-m's name of the code
     * @param category {@code Format}, {@code Logical} or {@code CrossCheck}
     * @param message jmzTab-m's message; {@code {0}}, {@code {1}}, ... stand for the values a message names
     * @param cause why the problem is a problem, usually the rule of the specification that it breaks
     * @param fix how to fix the problem, with the same placeholders as the message
     * @param problems the common problems that explain the code on this line
     */
    public record ValidatorCode(String typeCode, int code, String level, String keyword, String category,
        String message, String cause, String fix, List<CodeProblem> problems) {

    }

    /**
     * A common problem of the guidance catalog.
     *
     * @param id its id, the anchor of its entry on the documentation's page of common problems
     * @param title its title
     */
    public record CodeProblem(String id, String title) {

    }

    private final List<LineCodes> lines;

    public ErrorCodeDocs(GuidanceCatalog catalog) {
        this.lines = ErrorCodeList.LINES.stream().map(line -> line(line, catalog)).toList();
    }

    /** The codes of every mzTab-M line, in the order of {@link ErrorCodeList#LINES}. */
    public List<LineCodes> lines() {
        return lines;
    }

    private static LineCodes line(String line, GuidanceCatalog catalog) {
        List<ValidatorCode> codes = ErrorCodeList.entries(line).stream()
            .map(e -> new ValidatorCode(e.typeCode(), e.code(), e.level(), e.keyword(), e.category(), e.message(),
                e.cause(), e.fix(), problems(e.code(), line, catalog)))
            .toList();
        return new LineCodes(line, VALIDATORS.getOrDefault(line, "jmzTab-m"), codes);
    }

    /** The catalog's entries for the number on the line, as {@link GuidanceCatalog#match} selects them. */
    private static List<CodeProblem> problems(int number, String line, GuidanceCatalog catalog) {
        return catalog.entries().stream()
            .filter(e -> e.lines() == null || e.lines().contains(line))
            .filter(e -> e.codes().stream().anyMatch(c -> GuidanceCatalog.numericPart(c) == number))
            .map(e -> new CodeProblem(e.id(), e.title()))
            .toList();
    }
}
