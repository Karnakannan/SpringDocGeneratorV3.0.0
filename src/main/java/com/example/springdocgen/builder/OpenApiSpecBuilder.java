package com.example.springdocgen.builder;

import com.example.springdocgen.model.*;
import io.swagger.v3.oas.models.*;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.*;
import io.swagger.v3.oas.models.parameters.*;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.tags.Tag;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
public class OpenApiSpecBuilder {

    public OpenAPI build(ScanResult scanResult) {
        FrameworkProfile profile = scanResult.frameworkProfile();
        String archLabel = profile != null ? profile.architectureType().name() : "UNKNOWN";

        OpenAPI openAPI = new OpenAPI()
                .info(new Info()
                        .title(scanResult.projectName() + " API & Integration Documentation")
                        .version("1.0.0")
                        .description("Statically generated OpenAPI 3.0 specification (" + archLabel + ")"))
                .paths(new Paths())
                .components(new Components().schemas(new TreeMap<>()));

        openAPI.addExtension("x-detected-architecture", archLabel);

        Set<String> registeredTags = new LinkedHashSet<>();

        for (DtoMetadata dto : scanResult.dtos().values()) {
            if (!dto.typeParameters().isEmpty()) {
                continue;
            }
            openAPI.getComponents().addSchemas(dto.name(), buildDtoSchema(dto, scanResult.dtos(), Map.of()));
        }

        Map<String, List<RestToCamelMapping>> camelMappingsByEndpoint = new HashMap<>();
        if (scanResult.camelAnalysis() != null) {
            for (RestToCamelMapping mapping : scanResult.camelAnalysis().restMappings()) {
                String key = mapping.httpMethod().toUpperCase() + " " + mapping.api();
                camelMappingsByEndpoint.computeIfAbsent(key, k -> new ArrayList<>()).add(mapping);
            }
            if (!scanResult.camelAnalysis().detectedExternalSystems().isEmpty()) {
                openAPI.addExtension("x-camel-external-systems",
                        new ArrayList<>(scanResult.camelAnalysis().detectedExternalSystems()));
            }
            if (!scanResult.camelAnalysis().routes().isEmpty()) {
                List<Map<String, Object>> routeSummaries = new ArrayList<>();
                for (CamelRouteMetadata r : scanResult.camelAnalysis().routes()) {
                    Map<String, Object> entry = new LinkedHashMap<>();
                    entry.put("routeId", r.routeId());
                    entry.put("routeType", r.routeType());
                    entry.put("source", r.source());
                    entry.put("destination", r.destination());
                    entry.put("processingSteps", r.processingSteps());
                    routeSummaries.add(entry);
                }
                openAPI.addExtension("x-camel-routes", routeSummaries);
            }
        }

        for (ControllerMetadata controller : scanResult.controllers()) {
            for (String tagName : controller.tags()) {
                if (registeredTags.add(tagName)) {
                    openAPI.addTagsItem(new Tag()
                            .name(tagName)
                            .description(controller.description().isBlank() ? null : controller.description()));
                }
            }

            for (ApiEndpointMetadata ep : controller.endpoints()) {
                PathItem pathItem = openAPI.getPaths().computeIfAbsent(ep.fullUrl(), k -> new PathItem());
                Operation operation = buildOperation(ep, scanResult.dtos(), openAPI.getComponents());

                String key = ep.httpMethod().toUpperCase() + " " + ep.fullUrl();
                List<RestToCamelMapping> mappings = camelMappingsByEndpoint.get(key);
                if (mappings != null && !mappings.isEmpty()) {
                    RestToCamelMapping primary = mappings.get(0);
                    operation.addExtension("x-camel-route-id", primary.camelRoute());
                    operation.addExtension("x-camel-source", primary.source());
                    operation.addExtension("x-camel-destination", primary.destination());
                    if (!primary.externalSystems().isEmpty()) {
                        operation.addExtension("x-camel-system",
                                primary.externalSystems().size() == 1
                                        ? primary.externalSystems().get(0)
                                        : primary.externalSystems());
                    }
                    operation.addExtension("x-camel-flow", primary.fullFlow());
                    if (!primary.processingSteps().isEmpty()) {
                        operation.addExtension("x-camel-steps", primary.processingSteps());
                    }
                }

                assignOperationToPathItem(pathItem, ep.httpMethod(), operation);
            }
        }

        return openAPI;
    }

    private Operation buildOperation(
            ApiEndpointMetadata ep,
            Map<String, DtoMetadata> dtoMap,
            Components components
    ) {
        Operation op = new Operation()
                .operationId(ep.operationId())
                .summary(ep.summary())
                .description(ep.description().isBlank() ? null : ep.description())
                .tags(ep.tags());

        for (ParameterMetadata paramMeta : ep.parameters()) {
            Parameter param = switch (paramMeta.location()) {
                case "path" -> new PathParameter();
                case "header" -> new HeaderParameter();
                default -> new QueryParameter();
            };
            param.setName(paramMeta.name());
            param.setRequired(paramMeta.required());
            if (!paramMeta.description().isBlank()) {
                param.setDescription(paramMeta.description());
            }
            if (paramMeta.example() != null) {
                param.setExample(paramMeta.example());
            }

            Schema<?> paramSchema = resolveTypeSchema(paramMeta.dataType(), dtoMap, components, Map.of());
            if (paramMeta.defaultValue() != null) {
                paramSchema.setDefault(paramMeta.defaultValue());
            }
            param.setSchema(paramSchema);
            op.addParametersItem(param);
        }

        if (ep.requestBodyType() != null) {
            Schema<?> reqSchema = resolveTypeSchema(ep.requestBodyType(), dtoMap, components, Map.of());
            Content content = new Content();
            for (String mediaType : ep.consumes()) {
                content.addMediaType(mediaType, new MediaType().schema(reqSchema));
            }
            op.setRequestBody(new RequestBody()
                    .required(ep.requestBodyRequired())
                    .content(content));
        }

        ApiResponses responses = new ApiResponses();
        ResponseMetadata respMeta = ep.response();
        Schema<?> respSchema = resolveTypeSchema(respMeta.unwrappedType(), dtoMap, components, Map.of());

        for (Map.Entry<String, String> entry : respMeta.apiResponses().entrySet()) {
            String statusCode = entry.getKey();
            ApiResponse apiResponse = new ApiResponse().description(entry.getValue());

            if (statusCode.startsWith("2") && !"Void".equalsIgnoreCase(respMeta.unwrappedType())
                    && !"void".equals(respMeta.unwrappedType()) && !"204".equals(statusCode)) {
                Content content = new Content();
                for (String mediaType : ep.produces()) {
                    content.addMediaType(mediaType, new MediaType().schema(respSchema));
                }
                apiResponse.setContent(content);
            }
            responses.addApiResponse(statusCode, apiResponse);
        }
        op.setResponses(responses);

        return op;
    }

    private Schema<?> buildDtoSchema(
            DtoMetadata dto,
            Map<String, DtoMetadata> dtoMap,
            Map<String, String> genericBindings
    ) {
        if (dto.isEnum()) {
            StringSchema enumSchema = new StringSchema();
            dto.enumValues().forEach(enumSchema::addEnumItem);
            if (!dto.description().isBlank()) enumSchema.setDescription(dto.description());
            return enumSchema;
        }

        ObjectSchema schema = new ObjectSchema();
        if (!dto.description().isBlank()) {
            schema.setDescription(dto.description());
        }

        List<String> requiredFields = new ArrayList<>();
        for (DtoFieldMetadata field : dto.fields()) {
            String resolvedFieldType = genericBindings.getOrDefault(field.type(), field.type());
            Schema<?> propSchema = resolveTypeSchema(resolvedFieldType, dtoMap, null, genericBindings);

            if (!field.description().isBlank()) {
                propSchema.setDescription(field.description());
            }
            if (field.example() != null) {
                propSchema.setExample(field.example());
            }
            if (field.minLength() != null) propSchema.setMinLength(field.minLength());
            if (field.maxLength() != null) propSchema.setMaxLength(field.maxLength());
            if (field.pattern() != null) propSchema.setPattern(field.pattern());
            if (field.minimum() != null) propSchema.setMinimum(java.math.BigDecimal.valueOf(field.minimum()));
            if (field.maximum() != null) propSchema.setMaximum(java.math.BigDecimal.valueOf(field.maximum()));
            if (field.validationAnnotations().contains("Email")) {
                propSchema.setFormat("email");
            }
            if (!field.validationAnnotations().isEmpty()) {
                propSchema.addExtension("x-validations", field.validationAnnotations());
            }

            if (field.required()) {
                requiredFields.add(field.name());
            }
            schema.addProperty(field.name(), propSchema);
        }

        if (!requiredFields.isEmpty()) {
            schema.setRequired(requiredFields);
        }
        return schema;
    }

    public Schema<?> resolveTypeSchema(
            String rawType,
            Map<String, DtoMetadata> dtoMap,
            Components components,
            Map<String, String> genericBindings
    ) {
        String type = genericBindings.getOrDefault(rawType.trim(), rawType.trim());

        int ltIdx = type.indexOf('<');
        if (ltIdx > 0 && type.endsWith(">")) {
            String container = type.substring(0, ltIdx).trim();
            String inner = type.substring(ltIdx + 1, type.length() - 1).trim();

            if (Set.of("List", "Set", "Collection", "Iterable", "Flux").contains(container)) {
                return new ArraySchema().items(resolveTypeSchema(inner, dtoMap, components, genericBindings));
            }
            if (Set.of("Optional", "Mono").contains(container)) {
                return resolveTypeSchema(inner, dtoMap, components, genericBindings);
            }
            if ("Map".equals(container)) {
                String[] parts = splitTopLevelGenericArgs(inner);
                Schema<?> valSchema = parts.length == 2
                        ? resolveTypeSchema(parts[1], dtoMap, components, genericBindings)
                        : new ObjectSchema();
                return new MapSchema().additionalProperties(valSchema);
            }

            DtoMetadata genericDto = dtoMap.get(container);
            if (genericDto != null && !genericDto.typeParameters().isEmpty()) {
                String[] args = splitTopLevelGenericArgs(inner);
                Map<String, String> bindings = new HashMap<>(genericBindings);
                for (int i = 0; i < Math.min(genericDto.typeParameters().size(), args.length); i++) {
                    bindings.put(genericDto.typeParameters().get(i), args[i].trim());
                }
                String concreteSchemaName = container + "_" + inner.replaceAll("[^A-Za-z0-9]", "_");
                if (components != null && !components.getSchemas().containsKey(concreteSchemaName)) {
                    components.addSchemas(concreteSchemaName, buildDtoSchema(genericDto, dtoMap, bindings));
                }
                return new Schema<>().$ref("#/components/schemas/" + concreteSchemaName);
            }
        }

        if (type.endsWith("[]")) {
            String elemType = type.substring(0, type.length() - 2);
            return new ArraySchema().items(resolveTypeSchema(elemType, dtoMap, components, genericBindings));
        }

        return switch (type) {
            case "String", "CharSequence", "UUID" -> new StringSchema();
            case "int", "Integer", "short", "Short", "byte", "Byte" -> new IntegerSchema();
            case "long", "Long" -> new IntegerSchema().format("int64");
            case "float", "Float" -> new NumberSchema().format("float");
            case "double", "Double", "BigDecimal" -> new NumberSchema().format("double");
            case "boolean", "Boolean" -> new BooleanSchema();
            case "LocalDate" -> new DateSchema();
            case "LocalDateTime", "Instant", "OffsetDateTime", "ZonedDateTime" -> new DateTimeSchema();
            case "MultipartFile" -> new BinarySchema();
            default -> {
                if (dtoMap.containsKey(type)) {
                    yield new Schema<>().$ref("#/components/schemas/" + type);
                }
                yield new ObjectSchema();
            }
        };
    }

    private String[] splitTopLevelGenericArgs(String args) {
        List<String> result = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < args.length(); i++) {
            char c = args.charAt(i);
            if (c == '<') depth++;
            else if (c == '>') depth--;
            else if (c == ',' && depth == 0) {
                result.add(args.substring(start, i).trim());
                start = i + 1;
            }
        }
        result.add(args.substring(start).trim());
        return result.toArray(new String[0]);
    }

    private void assignOperationToPathItem(PathItem item, String httpMethod, Operation op) {
        switch (httpMethod.toUpperCase()) {
            case "GET" -> item.setGet(op);
            case "POST" -> item.setPost(op);
            case "PUT" -> item.setPut(op);
            case "DELETE" -> item.setDelete(op);
            case "PATCH" -> item.setPatch(op);
            default -> item.setGet(op);
        }
    }
}
