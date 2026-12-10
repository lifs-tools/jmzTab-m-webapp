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
package org.lifstools.mztab2.server.api.validation;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.lifstools.mztab.validator.webapp.Application;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** The example list of an instance with engines for both lines (they are never contacted). */
@SpringBootTest(classes = Application.class, properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false",
    "engines.mztabm[0].line=2.0", "engines.mztabm[0].url=http://localhost:9",
    "engines.mztabm[1].line=2.1", "engines.mztabm[1].url=http://localhost:9"})
@AutoConfigureMockMvc
class ExamplesApiControllerBothLinesTest {

    @TempDir
    static Path storageRoot;

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("storage.location", () -> storageRoot.toString());
    }

    @Autowired
    MockMvc mvc;

    @Test
    void examplesCarryMzTabVersion() throws Exception {
        mvc.perform(get("/rest/v2/examples")).andExpect(status().isOk())
            // 22 examples, 3 mapping files and 3 bundled tutorial files
            .andExpect(jsonPath("$.length()").value(28))
            .andExpect(jsonPath("$[?(@.mzTabVersion == null)]").isEmpty())
            .andExpect(jsonPath("$[?(@.mzTabVersion == '2.1.0-M')].id").value(org.hamcrest.Matchers.containsInAnyOrder(
                "manual_null_null_lipidomics_v2.1.mztab", "example_study_variable_group.mztab",
                "manual_null_MTD-only.mztab", "lipidcompass-script_226ea96_MTD_SML_LCS-00001-01_v2.1.mztab",
                "xcms+MsIO_0.0.11_MTBLS1820_onlySMF_v2.1.mztab", "teaching-lipidomics-2.1.mztab",
                "study-design-2.1.mztab")))
            // the 2.1 examples are the upstream files on HUPO-PSI/mzTab-M main
            .andExpect(jsonPath("$[?(@.section == 'example' && @.mzTabVersion == '2.1.0-M')].uri").value(
                org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.startsWith(
                    "https://raw.githubusercontent.com/HUPO-PSI/mzTab-M/main/examples/2.1/"))));
    }
}
