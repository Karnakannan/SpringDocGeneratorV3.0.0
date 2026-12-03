package com.example.springdocgen.model;

import java.util.Set;

public record FrameworkProfile(
        ProjectArchitectureType architectureType,
        boolean hasSpringWeb,
        boolean hasApacheCamel,
        String buildTool,
        Set<String> detectedStarters
) {}
