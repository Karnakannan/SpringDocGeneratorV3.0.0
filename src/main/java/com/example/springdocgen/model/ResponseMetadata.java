package com.example.springdocgen.model;

import java.util.Map;

public record ResponseMetadata(
        String rawReturnType,
        String unwrappedType,
        String defaultStatusCode,
        Map<String, String> apiResponses
) {}
