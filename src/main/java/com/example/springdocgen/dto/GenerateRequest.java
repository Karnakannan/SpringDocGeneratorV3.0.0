package com.example.springdocgen.dto;

import jakarta.validation.constraints.NotBlank;

public record GenerateRequest(
        @NotBlank(message = "sourcePath is required")
        String sourcePath,
        String outputDir
) {
    public String resolvedOutputDir() {
        return (outputDir == null || outputDir.isBlank()) ? "output" : outputDir;
    }
}
