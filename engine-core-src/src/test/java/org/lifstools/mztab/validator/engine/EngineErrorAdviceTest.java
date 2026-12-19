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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.lifstools.mztab.validator.engine.api.EngineErrorCode;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;

class EngineErrorAdviceTest {

    private final EngineErrorAdvice advice = new EngineErrorAdvice();

    @Test
    void aClientThatWentAwayGetsNoAnswer() {
        assertNull(advice.unexpected(new AsyncRequestNotUsableException("ServletOutputStream failed to write",
            new IOException("Broken pipe"))));
        assertNull(advice.unexpected(new IllegalStateException(new IOException("Connection reset by peer"))));
    }

    @Test
    void anyOtherFailureIsInternal() {
        var response = advice.unexpected(new IllegalStateException("boom"));
        assertEquals(500, response.getStatusCode().value());
        assertEquals(EngineErrorCode.INTERNAL, response.getBody().code());
    }

    @Test
    void recognisesAClientAbortByItsCauses() {
        assertTrue(EngineErrorAdvice.clientGone(new RuntimeException(new ClientAbortException())));
        assertFalse(EngineErrorAdvice.clientGone(new IOException("No space left on device")));
        assertFalse(EngineErrorAdvice.clientGone(new IOException((String) null)));
    }

    /** Stands in for Tomcat's exception of the same simple name. */
    private static final class ClientAbortException extends IOException {

        private static final long serialVersionUID = 1L;
    }
}
