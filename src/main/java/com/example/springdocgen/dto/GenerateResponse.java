package com.example.springdocgen.dto;

import java.util.List;

public record GenerateResponse(
        boolean success,
        String detectedFramework,
        boolean hasSpringRest,
        boolean hasApacheCamel,
        int totalControllers,
        int totalApis,
        int totalCamelRoutes,
        List<String> generatedFiles,
        String openApiJson,
        String openApiYaml,
        String htmlReport,
        String integrationReport
) {}
