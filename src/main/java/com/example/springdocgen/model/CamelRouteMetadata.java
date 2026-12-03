package com.example.springdocgen.model;

import java.util.List;

public record CamelRouteMetadata(
        String routeId,
        String source,
        String destination,
        List<String> allDestinations,
        List<String> processingSteps,
        String routeType,
        String sourceFile
) {}
