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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The committed code lists that the engines' ErrorCodeListTest writes. */
class ErrorCodeListTest {

    @Test
    void everyLineHasItsCodesWithTheirTexts() {
        assertEquals(List.of("2.0", "2.1"), ErrorCodeList.LINES);
        for (String line : ErrorCodeList.LINES) {
            List<ErrorCodeList.ErrorCode> entries = ErrorCodeList.entries(line);
            assertFalse(entries.isEmpty(), line);
            for (ErrorCodeList.ErrorCode e : entries) {
                String where = line + " " + e.typeCode();
                assertTrue(e.level().matches("Error|Warn|Info"), where);
                assertTrue(e.category().matches("Format|Logical|CrossCheck"), where);
                assertFalse(e.keyword().isBlank(), where);
                assertFalse(e.message().isBlank(), where);
                assertFalse(e.cause().isBlank(), where);
                assertFalse(e.fix().isBlank(), where);
            }
            assertEquals(entries.size(), ErrorCodeList.codes(line).size(), line + ": one entry per code");
        }
    }

    @Test
    void entriesAreInTheOrderOfTheirNumbers() {
        List<Integer> numbers = ErrorCodeList.entries("2.0").stream().map(ErrorCodeList.ErrorCode::code).toList();
        assertEquals(numbers.stream().sorted().toList(), numbers);
    }

    @Test
    void anUnknownLineIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> ErrorCodeList.entries("9.9"));
        assertThrows(IllegalArgumentException.class, () -> ErrorCodeList.entries("../x"));
    }
}
