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
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.lifstools.mztab2.cvmapping.CvParameterLookupService;
import org.lifstools.mztab2.model.MzTab;

/**
 * The 2.1 JSON uses the property names of the mzTab-M 2.1 JSON Schema,
 * {@code sample_processing}, {@code publication_items} and, for a study
 * variable group, {@code name}; JSON with the earlier names is still read
 * (jmzTab-m #299).
 */
class JsonNamesTwoOneTest {

    private static final String FIXTURE = "/changes/study-variable-groups-2.1.mztab";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final EngineValidator validator = new EngineValidator(mock(CvParameterLookupService.class), objectMapper);
    private final EngineConverter converter = new EngineConverter(validator, objectMapper);

    @Test
    void writesTheNamesOfTheJsonSchema() throws IOException {
        JsonNode metadata = objectMapper.valueToTree(read()).path("metadata");

        assertThat(metadata.path("sample_processing").get(0).has("sample_processing")).isTrue();
        assertThat(metadata.path("publication").get(0).has("publication_items")).isTrue();
        JsonNode group = metadata.path("study_variable_group").get(0);
        assertThat(group.has("name")).isTrue();
        assertThat(metadata.path("sample_processing").get(0).has("sampleProcessing")).isFalse();
        assertThat(metadata.path("publication").get(0).has("publicationItems")).isFalse();
        assertThat(group.has("parameter")).isFalse();
        // #298: the study variables in full in metadata.study_variable, by id in the group
        assertThat(metadata.path("study_variable").get(0).has("assay_refs")).isTrue();
        assertThat(group.path("study_variable_refs").get(0).isInt()).isTrue();
    }

    @Test
    void stillReadsTheEarlierNames() throws IOException {
        ObjectNode json = objectMapper.valueToTree(read());
        ObjectNode metadata = (ObjectNode) json.path("metadata");
        ObjectNode processing = (ObjectNode) metadata.path("sample_processing").get(0);
        processing.set("sampleProcessing", processing.remove("sample_processing"));
        ObjectNode publication = (ObjectNode) metadata.path("publication").get(0);
        publication.set("publicationItems", publication.remove("publication_items"));
        ObjectNode group = (ObjectNode) metadata.path("study_variable_group").get(0);
        group.set("parameter", group.remove("name"));

        EngineConverter.Conversion<String> written = converter.write(
            new ByteArrayInputStream(objectMapper.writeValueAsBytes(json)), true);

        assertThat(written.succeeded()).as("errors: %s", written.errors()).isTrue();
        assertThat(written.value())
            .contains("MTD\tsample_processing[1]")
            .contains("MTD\tpublication[1]\tpubmed:21063943")
            .contains("MTD\tstudy_variable_group[1]\t[, , treatment, ]");
    }

    /** The smallest 2.1 file with a study variable group, plus a sample processing and a publication. */
    private MzTab read() throws IOException {
        String tsv;
        try (InputStream in = getClass().getResourceAsStream(FIXTURE)) {
            tsv = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        tsv = tsv.replace("MTD\tquantification_method",
            "MTD\tsample_processing[1]\t[MSIO, MSIO:0000148, high performance liquid chromatography, ]\n"
            + "MTD\tpublication[1]\tpubmed:21063943|doi:10.1007/978-1-60761-987-1_6\n"
            + "MTD\tquantification_method");
        EngineConverter.Conversion<MzTab> read = converter.read(new ByteArrayInputStream(tsv.getBytes(StandardCharsets.UTF_8)));
        assertThat(read.succeeded()).as("errors: %s", read.errors()).isTrue();
        return read.value();
    }
}
