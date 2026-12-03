package com.example.springdocgen.model;

import java.util.List;

public record ApiEndpointMetadata(
        String httpMethod,
        String fullUrl,
        String methodName,
        String summary,
        String description,
        String operationId,
        List<String> tags,
        List<String> consumes,
        List<String> produces,
        List<ParameterMetadata> parameters,
        String requestBodyType,
        boolean requestBodyRequired,
        ResponseMetadata response,
        boolean hidden,
        List<String> invokedCamelUris
) {}
