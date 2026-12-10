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

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The codes of an engine's error catalogue, exported at build time to
 * {@code guidance/error-codes-<line>.json}: each code's level, keyword,
 * category and jmzTab-m's message, cause and fix texts.
 */
public final class ErrorCodeList {

    /** The mzTab-M lines that have a code list, in order. */
    public static final List<String> LINES = List.of("2.0", "2.1");

    private static final ObjectMapper MAPPER = new ObjectMapper()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
    private static final Map<String, List<ErrorCode>> CACHE = new ConcurrentHashMap<>();

    /**
     * A code of an engine's error catalogue.
     *
     * @param code the number, e.g. {@code 2073}
     * @param level {@code Error}, {@code Warn} or {@code Info}
     * @param keyword jmzTab-m's name of the code, e.g. {@code MzTab21Content}
     * @param category {@code Format}, {@code Logical} or {@code CrossCheck}
     * @param message jmzTab-m's message; {@code {0}}, {@code {1}}, ... stand for the values a message names
     * @param cause why the problem is a problem, usually the rule of the specification that it breaks
     * @param fix how to fix the problem, with the same placeholders as the message
     */
    public record ErrorCode(int code, String level, String keyword, String category, String message, String cause,
        String fix) {

        /** The level and number, as validation messages name the code, e.g. {@code Error-2073}. */
        public String typeCode() {
            return level + "-" + code;
        }
    }

    private ErrorCodeList() {
    }

    /**
     * @param line the mzTab-M line, {@code "2.0"} or {@code "2.1"}
     * @return the type codes the line's engine knows, e.g. {@code "Error-1012"}
     */
    public static Set<String> codes(String line) {
        Set<String> codes = new TreeSet<>();
        for (ErrorCode e : entries(line)) {
            codes.add(e.typeCode());
        }
        return Set.copyOf(codes);
    }

    /**
     * @param line the mzTab-M line, {@code "2.0"} or {@code "2.1"}
     * @return the codes the line's engine knows, in the order of their numbers
     * @throws IllegalArgumentException if the line has no code list
     */
    public static List<ErrorCode> entries(String line) {
        return CACHE.computeIfAbsent(line, ErrorCodeList::load);
    }

    /**
     * @param line the mzTab-M line
     * @return the numbers of the codes, ignoring the level
     */
    public static Set<Integer> numbers(String line) {
        Set<Integer> numbers = new TreeSet<>();
        for (String c : codes(line)) {
            numbers.add(GuidanceCatalog.numericPart(c));
        }
        return numbers;
    }

    private static List<ErrorCode> load(String line) {
        if (!LINES.contains(line)) {
            throw new IllegalArgumentException("Not an mzTab-M line with a code list: " + line);
        }
        String path = "/guidance/error-codes-" + line + ".json";
        try (InputStream in = ErrorCodeList.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("No error code list for line " + line);
            }
            List<ErrorCode> entries = MAPPER.readValue(in, new TypeReference<List<ErrorCode>>() {
            });
            return entries.stream().sorted(Comparator.comparingInt(ErrorCode::code)).toList();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read " + path, e);
        }
    }
}
