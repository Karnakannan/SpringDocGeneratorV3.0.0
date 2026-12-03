package com.example.springdocgen.model;

import java.util.List;
import java.util.Map;

public record ScanResult(
        String projectName,
        FrameworkProfile frameworkProfile,
        List<ControllerMetadata> controllers,
        Map<String, DtoMetadata> dtos,
        CamelAnalysisResult camelAnalysis
) {
    public int totalEndpoints() {
        return controllers.stream().mapToInt(c -> c.endpoints().size()).sum();
    }
}
