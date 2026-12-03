package com.example.springdocgen.model;

import java.util.List;

public record RestToCamelMapping(
        String httpMethod,
        String api,
        String camelRoute,
        String entryUri,
        String source,
        String destination,
        List<String> externalSystems,
        List<String> fullFlow,
        List<String> processingSteps
) {}
