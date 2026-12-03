package com.example.springdocgen.parser;

import com.example.springdocgen.model.*;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.expr.*;

import java.util.*;

public class EndpointExtractor {

    private static final Map<String, String> MAPPING_TO_HTTP_METHOD = Map.of(
            "GetMapping", "GET",
            "PostMapping", "POST",
            "PutMapping", "PUT",
            "DeleteMapping", "DELETE",
            "PatchMapping", "PATCH"
    );

    private static final Set<String> PRODUCER_TEMPLATE_METHODS = Set.of(
            "sendBody", "sendBodyAndHeader", "sendBodyAndHeaders", "sendBodyAndProperty",
            "requestBody", "requestBodyAndHeader", "requestBodyAndHeaders",
            "asyncSendBody", "asyncRequestBody", "send", "request", "to"
    );

    public Optional<ControllerMetadata> extractController(CompilationUnit cu) {
        String pkg = cu.getPackageDeclaration().map(p -> p.getNameAsString()).orElse("");

        for (ClassOrInterfaceDeclaration cls : cu.findAll(ClassOrInterfaceDeclaration.class)) {
            if (cls.isInterface() || AnnotationHelper.hasAnnotation(cls, "Hidden")) {
                continue;
            }

            boolean isRestController = AnnotationHelper.hasAnnotation(cls, "RestController");
            boolean isController = AnnotationHelper.hasAnnotation(cls, "Controller");
            Optional<AnnotationExpr> classReqMapping = AnnotationHelper.getAnnotation(cls, "RequestMapping");

            if (!isRestController && !isController && classReqMapping.isEmpty()) {
                continue;
            }

            Map<String, String> classConstants = extractStringConstants(cls);

            String basePath = classReqMapping
                    .flatMap(ann -> AnnotationHelper.getStringAttribute(ann, "value", "path"))
                    .orElse("");

            List<String> classProduces = classReqMapping
                    .map(ann -> AnnotationHelper.getStringListAttribute(ann, "produces"))
                    .orElse(List.of());
            List<String> classConsumes = classReqMapping
                    .map(ann -> AnnotationHelper.getStringListAttribute(ann, "consumes"))
                    .orElse(List.of());

            String classDesc = AnnotationHelper.cleanJavadoc(cls.getComment().map(c -> c.getContent()));
            List<String> tags = extractTags(cls);

            List<ApiEndpointMetadata> endpoints = new ArrayList<>();
            for (MethodDeclaration method : cls.getMethods()) {
                if (!method.isPublic() || AnnotationHelper.hasAnnotation(method, "Hidden")) {
                    continue;
                }
                extractEndpoint(method, basePath, tags, classConsumes, classProduces, classConstants)
                        .ifPresent(endpoints::add);
            }

            if (!endpoints.isEmpty()) {
                return Optional.of(new ControllerMetadata(
                        cls.getNameAsString(),
                        pkg,
                        normalizePath(basePath),
                        classDesc,
                        tags,
                        endpoints
                ));
            }
        }
        return Optional.empty();
    }

    private Map<String, String> extractStringConstants(ClassOrInterfaceDeclaration cls) {
        Map<String, String> constants = new HashMap<>();
        for (FieldDeclaration field : cls.getFields()) {
            field.getVariables().forEach(var -> var.getInitializer().ifPresent(init -> {
                if (init instanceof StringLiteralExpr str) {
                    constants.put(var.getNameAsString(), str.getValue());
                }
            }));
        }
        return constants;
    }

    private List<String> extractInvokedCamelUris(MethodDeclaration method, Map<String, String> classConstants) {
        Set<String> uris = new LinkedHashSet<>();
        method.findAll(MethodCallExpr.class).forEach(call -> {
            String callName = call.getNameAsString();
            if (PRODUCER_TEMPLATE_METHODS.contains(callName) && !call.getArguments().isEmpty()) {
                Expression firstArg = call.getArgument(0);
                String candidate = null;
                if (firstArg instanceof StringLiteralExpr str) {
                    candidate = str.getValue();
                } else if (firstArg instanceof NameExpr nameExpr) {
                    candidate = classConstants.get(nameExpr.getNameAsString());
                }
                if (candidate != null && isCamelEndpointUri(candidate)) {
                    uris.add(candidate.trim());
                }
            }
        });
        return new ArrayList<>(uris);
    }

    private boolean isCamelEndpointUri(String uri) {
        return uri.startsWith("direct:") || uri.startsWith("direct-vm:")
                || uri.startsWith("seda:") || uri.startsWith("vm:")
                || uri.startsWith("kafka:") || uri.startsWith("jms:")
                || uri.startsWith("activemq:") || uri.startsWith("rabbitmq:");
    }

    private List<String> extractTags(ClassOrInterfaceDeclaration cls) {
        List<String> tags = new ArrayList<>();
        cls.getAnnotations().forEach(ann -> {
            if ("Tag".equals(ann.getName().getIdentifier())) {
                AnnotationHelper.getStringAttribute(ann, "name").ifPresent(tags::add);
            }
        });
        if (tags.isEmpty()) {
            String defaultTag = cls.getNameAsString().replaceAll("Controller$", "");
            tags.add(defaultTag.isBlank() ? cls.getNameAsString() : defaultTag);
        }
        return tags;
    }

    private Optional<ApiEndpointMetadata> extractEndpoint(
            MethodDeclaration method,
            String basePath,
            List<String> controllerTags,
            List<String> classConsumes,
            List<String> classProduces,
            Map<String, String> classConstants
    ) {
        String httpMethod = null;
        String methodPath = "";
        List<String> consumes = new ArrayList<>(classConsumes);
        List<String> produces = new ArrayList<>(classProduces);

        for (Map.Entry<String, String> entry : MAPPING_TO_HTTP_METHOD.entrySet()) {
            Optional<AnnotationExpr> mappingAnn = AnnotationHelper.getAnnotation(method, entry.getKey());
            if (mappingAnn.isPresent()) {
                httpMethod = entry.getValue();
                methodPath = AnnotationHelper.getStringAttribute(mappingAnn.get(), "value", "path").orElse("");
                List<String> mConsumes = AnnotationHelper.getStringListAttribute(mappingAnn.get(), "consumes");
                List<String> mProduces = AnnotationHelper.getStringListAttribute(mappingAnn.get(), "produces");
                if (!mConsumes.isEmpty()) consumes = mConsumes;
                if (!mProduces.isEmpty()) produces = mProduces;
                break;
            }
        }

        if (httpMethod == null) {
            Optional<AnnotationExpr> reqMap = AnnotationHelper.getAnnotation(method, "RequestMapping");
            if (reqMap.isPresent()) {
                httpMethod = AnnotationHelper.getStringAttribute(reqMap.get(), "method").orElse("GET");
                methodPath = AnnotationHelper.getStringAttribute(reqMap.get(), "value", "path").orElse("");
                List<String> mConsumes = AnnotationHelper.getStringListAttribute(reqMap.get(), "consumes");
                List<String> mProduces = AnnotationHelper.getStringListAttribute(reqMap.get(), "produces");
                if (!mConsumes.isEmpty()) consumes = mConsumes;
                if (!mProduces.isEmpty()) produces = mProduces;
            }
        }

        if (httpMethod == null) {
            return Optional.empty();
        }

        String fullUrl = joinPaths(basePath, methodPath);
        String javadoc = AnnotationHelper.cleanJavadoc(method.getComment().map(c -> c.getContent()));
        String summary = javadoc.isEmpty() ? method.getNameAsString() : javadoc;
        String description = javadoc;
        String operationId = method.getNameAsString();
        List<String> tags = new ArrayList<>(controllerTags);

        Optional<AnnotationExpr> opAnn = AnnotationHelper.getAnnotation(method, "Operation");
        if (opAnn.isPresent()) {
            summary = AnnotationHelper.getStringAttribute(opAnn.get(), "summary").orElse(summary);
            description = AnnotationHelper.getStringAttribute(opAnn.get(), "description").orElse(description);
            operationId = AnnotationHelper.getStringAttribute(opAnn.get(), "operationId").orElse(operationId);
            List<String> opTags = AnnotationHelper.getStringListAttribute(opAnn.get(), "tags");
            if (!opTags.isEmpty()) tags = opTags;
        }

        List<ParameterMetadata> parameters = new ArrayList<>();
        String requestBodyType = null;
        boolean requestBodyRequired = false;

        for (Parameter param : method.getParameters()) {
            if (AnnotationHelper.hasAnnotation(param, "Hidden")) continue;

            if (AnnotationHelper.hasAnnotation(param, "RequestBody")) {
                requestBodyType = param.getTypeAsString();
                Optional<AnnotationExpr> rbAnn = AnnotationHelper.getAnnotation(param, "RequestBody");
                requestBodyRequired = rbAnn.flatMap(a -> AnnotationHelper.getBooleanAttribute(a, "required")).orElse(true);
                if (!consumes.contains("application/json") && consumes.isEmpty()) {
                    consumes.add("application/json");
                }
                continue;
            }

            extractParameter(param).ifPresent(parameters::add);
        }

        if (produces.isEmpty()) {
            produces.add("application/json");
        }

        ResponseMetadata response = extractResponse(method, httpMethod);
        List<String> invokedCamelUris = extractInvokedCamelUris(method, classConstants);

        return Optional.of(new ApiEndpointMetadata(
                httpMethod,
                fullUrl,
                method.getNameAsString(),
                summary,
                description,
                operationId,
                tags,
                consumes,
                produces,
                parameters,
                requestBodyType,
                requestBodyRequired,
                response,
                false,
                invokedCamelUris
        ));
    }

    private Optional<ParameterMetadata> extractParameter(Parameter param) {
        String javaParamName = param.getNameAsString();
        String dataType = param.getTypeAsString();

        String swaggerDesc = "";
        String swaggerExample = null;
        Optional<Boolean> swaggerRequired = Optional.empty();
        Optional<AnnotationExpr> swaggerParam = AnnotationHelper.getAnnotation(param, "Parameter");
        if (swaggerParam.isPresent()) {
            swaggerDesc = AnnotationHelper.getStringAttribute(swaggerParam.get(), "description").orElse("");
            swaggerExample = AnnotationHelper.getStringAttribute(swaggerParam.get(), "example").orElse(null);
            swaggerRequired = AnnotationHelper.getBooleanAttribute(swaggerParam.get(), "required");
        }

        Optional<AnnotationExpr> pathVar = AnnotationHelper.getAnnotation(param, "PathVariable");
        if (pathVar.isPresent()) {
            String name = AnnotationHelper.getStringAttribute(pathVar.get(), "value", "name").orElse(javaParamName);
            boolean required = AnnotationHelper.getBooleanAttribute(pathVar.get(), "required").orElse(true);
            return Optional.of(new ParameterMetadata(name, "path", dataType, required, null, swaggerDesc, swaggerExample));
        }

        Optional<AnnotationExpr> reqParam = AnnotationHelper.getAnnotation(param, "RequestParam");
        if (reqParam.isPresent()) {
            String name = AnnotationHelper.getStringAttribute(reqParam.get(), "value", "name").orElse(javaParamName);
            String defaultVal = AnnotationHelper.getStringAttribute(reqParam.get(), "defaultValue").orElse(null);
            boolean defaultRequired = (defaultVal == null);
            boolean required = AnnotationHelper.getBooleanAttribute(reqParam.get(), "required")
                    .orElse(swaggerRequired.orElse(defaultRequired));
            return Optional.of(new ParameterMetadata(name, "query", dataType, required, defaultVal, swaggerDesc, swaggerExample));
        }

        Optional<AnnotationExpr> reqHeader = AnnotationHelper.getAnnotation(param, "RequestHeader");
        if (reqHeader.isPresent()) {
            String name = AnnotationHelper.getStringAttribute(reqHeader.get(), "value", "name").orElse(javaParamName);
            String defaultVal = AnnotationHelper.getStringAttribute(reqHeader.get(), "defaultValue").orElse(null);
            boolean required = AnnotationHelper.getBooleanAttribute(reqHeader.get(), "required")
                    .orElse(swaggerRequired.orElse(defaultVal == null));
            return Optional.of(new ParameterMetadata(name, "header", dataType, required, defaultVal, swaggerDesc, swaggerExample));
        }

        return Optional.empty();
    }

    private ResponseMetadata extractResponse(MethodDeclaration method, String httpMethod) {
        String rawReturn = method.getTypeAsString();
        String unwrapped = unwrapResponseEntity(rawReturn);

        String defaultStatus = AnnotationHelper.getAnnotation(method, "ResponseStatus")
                .flatMap(ann -> AnnotationHelper.getStringAttribute(ann, "value", "code"))
                .map(this::mapHttpStatusEnum)
                .orElse("POST".equals(httpMethod) ? "201" : "200");

        Map<String, String> apiResponses = new LinkedHashMap<>();

        AnnotationHelper.getAnnotation(method, "ApiResponses").ifPresent(ann -> {
            if (ann instanceof NormalAnnotationExpr normal) {
                normal.getPairs().stream()
                        .filter(p -> p.getNameAsString().equals("value"))
                        .findFirst()
                        .ifPresent(pair -> parseApiResponseArray(pair.getValue(), apiResponses));
            }
        });

        method.getAnnotations().stream()
                .filter(a -> "ApiResponse".equals(a.getName().getIdentifier()))
                .forEach(a -> parseSingleApiResponse(a, apiResponses));

        if (apiResponses.isEmpty()) {
            apiResponses.put(defaultStatus, "Successful operation");
        }

        return new ResponseMetadata(rawReturn, unwrapped, defaultStatus, apiResponses);
    }

    private void parseApiResponseArray(Expression expr, Map<String, String> out) {
        if (expr instanceof ArrayInitializerExpr arr) {
            arr.getValues().forEach(v -> {
                if (v instanceof AnnotationExpr ae) {
                    parseSingleApiResponse(ae, out);
                }
            });
        } else if (expr instanceof AnnotationExpr ae) {
            parseSingleApiResponse(ae, out);
        }
    }

    private void parseSingleApiResponse(AnnotationExpr ann, Map<String, String> out) {
        String code = AnnotationHelper.getStringAttribute(ann, "responseCode", "code").orElse("200");
        String desc = AnnotationHelper.getStringAttribute(ann, "description", "message").orElse("Response " + code);
        out.put(code, desc);
    }

    private String unwrapResponseEntity(String type) {
        String trimmed = type.trim();
        if (trimmed.startsWith("ResponseEntity<") && trimmed.endsWith(">")) {
            return trimmed.substring("ResponseEntity<".length(), trimmed.length() - 1).trim();
        }
        if (trimmed.startsWith("HttpEntity<") && trimmed.endsWith(">")) {
            return trimmed.substring("HttpEntity<".length(), trimmed.length() - 1).trim();
        }
        return trimmed;
    }

    private String mapHttpStatusEnum(String val) {
        return switch (val) {
            case "CREATED" -> "201";
            case "ACCEPTED" -> "202";
            case "NO_CONTENT" -> "204";
            case "BAD_REQUEST" -> "400";
            case "NOT_FOUND" -> "404";
            default -> val.matches("\\d{3}") ? val : "200";
        };
    }

    private String joinPaths(String base, String sub) {
        String cleanBase = normalizePath(base);
        String cleanSub = normalizePath(sub);
        if (cleanBase.equals("/") && cleanSub.equals("/")) return "/";
        if (cleanBase.equals("/")) return cleanSub;
        if (cleanSub.equals("/")) return cleanBase;
        return cleanBase + cleanSub;
    }

    private String normalizePath(String path) {
        if (path == null || path.isBlank()) return "/";
        String p = path.trim();
        if (!p.startsWith("/")) p = "/" + p;
        if (p.length() > 1 && p.endsWith("/")) p = p.substring(0, p.length() - 1);
        return p;
    }
}
