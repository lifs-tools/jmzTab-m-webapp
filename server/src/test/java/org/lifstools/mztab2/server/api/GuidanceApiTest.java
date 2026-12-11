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
package org.lifstools.mztab2.server.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.lifstools.mztab.validator.webapp.Application;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(classes = Application.class, properties = {"eureka.client.enabled=false", "spring.cloud.discovery.enabled=false"})
@AutoConfigureMockMvc
class GuidanceApiTest {

    @Autowired
    MockMvc mvc;

    @Test
    void listsTheCatalog() throws Exception {
        mvc.perform(get("/rest/v2/guidance")).andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.id == 'empty-parameter')]").isNotEmpty())
            .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=3600")));
    }

    /**
     * Every code of each line's validator, with jmzTab-m's message, cause and fix, and the common problems
     * that explain it.
     */
    @Test
    void listsTheCodesOfEachLine() throws Exception {
        mvc.perform(get("/rest/v2/error-codes")).andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("max-age=3600")))
            .andExpect(jsonPath("$[0].line").value("2.0"))
            .andExpect(jsonPath("$[0].validator").value("jmzTab-m 1.0.x"))
            .andExpect(jsonPath("$[1].line").value("2.1"))
            .andExpect(jsonPath("$[1].validator").value("jmzTab-m 2.1.x"))
            .andExpect(jsonPath("$[0].codes[0].typeCode").value("Error-1000"))
            .andExpect(jsonPath("$[0].codes[0].code").value(1000))
            .andExpect(jsonPath("$[0].codes[0].level").value("Error"))
            .andExpect(jsonPath("$[0].codes[0].keyword").value("LinePrefix"))
            .andExpect(jsonPath("$[0].codes[0].category").value("Format"))
            .andExpect(jsonPath("$[0].codes[0].message").value(org.hamcrest.Matchers.containsString("{0}")))
            .andExpect(jsonPath("$[0].codes[0].cause").isNotEmpty())
            .andExpect(jsonPath("$[0].codes[0].fix").isNotEmpty())
            .andExpect(jsonPath("$[0].codes[?(@.typeCode == 'Error-1012')].problems[*].id",
                org.hamcrest.Matchers.hasItem("empty-parameter")))
            .andExpect(jsonPath("$[0].codes[?(@.typeCode == 'Error-1012')].problems[*].title",
                org.hamcrest.Matchers.hasItem("Empty parameter")));
    }
}
