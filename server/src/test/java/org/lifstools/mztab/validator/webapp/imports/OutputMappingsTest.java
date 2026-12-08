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
package org.lifstools.mztab.validator.webapp.imports;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.lifstools.mztab.submission.mapping.Mapping;

class OutputMappingsTest {

    @Test
    void aFoundMappingIsKept() {
        OutputMappings mappings = new OutputMappings();

        Mapping first = mappings.forVersion("2.0.0-M").orElseThrow();
        Mapping second = mappings.forVersion("2.0.0-M").orElseThrow();

        assertSame(first, second);
        assertEquals(1, mappings.cachedSize());
    }

    @Test
    void aMissIsNotKept() {
        OutputMappings mappings = new OutputMappings();
        mappings.forVersion("2.0.0-M");
        int before = mappings.cachedSize();

        for (String unknown : new String[] {"9.9.9-M", "../../etc/passwd", "not a version", "\u0000", "x".repeat(500)}) {
            assertTrue(mappings.forVersion(unknown).isEmpty(), unknown);
        }

        assertEquals(before, mappings.cachedSize(), "what the user's file names must not grow the cache");
    }
}
