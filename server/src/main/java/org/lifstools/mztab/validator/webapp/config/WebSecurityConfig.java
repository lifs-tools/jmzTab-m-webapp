/*
 * Copyright 2025 The LipidCompass Developers.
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
package org.lifstools.mztab.validator.webapp.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter;
import org.springframework.security.web.header.writers.frameoptions.XFrameOptionsHeaderWriter.XFrameOptionsMode;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

/**
 * Security configuration for all profiles. The validator UI and REST API are
 * public, so every request is permitted. Without this chain, Spring Boot's
 * default would require a login with a generated password. CORS and CSRF are
 * disabled: behind Spring Cloud Gateway (microservice profile) the gateway is
 * responsible for both, and standalone the REST API must accept POSTs from
 * non-browser clients.
 */
@Configuration
@EnableWebSecurity
public class WebSecurityConfig {

    /**
     * The report of a validation, which the result page shows in a frame from its URL. A blob URL in a sandboxed
     * frame cannot change its own fragment in WebKit and Firefox, so the report's links would not navigate.
     */
    static final RequestMatcher REPORT = new AndRequestMatcher(
        PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.GET, "/rest/v2/validations/{id}/report"),
        request -> "html".equalsIgnoreCase(request.getParameter("format")));

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
            // the validator's own pages may frame the report (its CSP says so too); nothing may frame anything else
            .headers(headers -> headers
                .frameOptions(frameOptions -> frameOptions.disable())
                .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(REPORT,
                    new XFrameOptionsHeaderWriter(XFrameOptionsMode.SAMEORIGIN)))
                .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(new NegatedRequestMatcher(REPORT),
                    new XFrameOptionsHeaderWriter(XFrameOptionsMode.DENY))))
            .cors(cors -> cors.disable())
            .csrf(csrf -> csrf.disable())
            .authorizeHttpRequests(requests ->
                requests.anyRequest().permitAll()
            );
        return http.build();
    }
}
