package com.example.springdocgen.model;

import java.util.List;

public record DtoFieldMetadata(
        String name,
        String type,
        boolean required,
        List<String> validationAnnotations,
        String description,
        String example,
        Integer minLength,
        Integer maxLength,
        String pattern,
        Long minimum,
        Long maximum
) {}
