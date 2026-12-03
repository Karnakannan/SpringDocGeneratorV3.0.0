package com.example.springdocgen.model;

import java.util.List;

public record DtoMetadata(
        String name,
        String packageName,
        String description,
        List<String> typeParameters,
        List<DtoFieldMetadata> fields,
        boolean isEnum,
        List<String> enumValues
) {}
