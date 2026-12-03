package com.example.springdocgen.model;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record CamelAnalysisResult(
        List<CamelRouteMetadata> routes,
        Map<String, CamelRouteChain> resolvedChainsByEntryUri,
        List<SystemEndpointClassification> endpointClassifications,
        Set<String> detectedExternalSystems,
        List<RestToCamelMapping> restMappings
) {
    public static CamelAnalysisResult empty() {
        return new CamelAnalysisResult(List.of(), Map.of(), List.of(), Set.of(), List.of());
    }
}
