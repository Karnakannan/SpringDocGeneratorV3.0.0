package com.example.springdocgen.model;

public record ParameterMetadata(
        String name,
        String location,
        String dataType,
        boolean required,
        String defaultValue,
        String description,
        String example
) {}
