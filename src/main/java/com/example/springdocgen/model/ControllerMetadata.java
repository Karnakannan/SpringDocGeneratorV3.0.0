package com.example.springdocgen.model;

import java.util.List;

public record ControllerMetadata(
        String className,
        String packageName,
        String basePath,
        String description,
        List<String> tags,
        List<ApiEndpointMetadata> endpoints
) {}
