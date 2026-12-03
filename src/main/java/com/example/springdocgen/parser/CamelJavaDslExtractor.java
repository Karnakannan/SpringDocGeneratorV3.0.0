package com.example.springdocgen.parser;

import com.example.springdocgen.model.*;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.StringLiteralExpr;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class CamelJavaDslExtractor {

    public record JavaCamelExtraction(
            List<CamelRouteMetadata> routes,
            Optional<ControllerMetadata> restDslController
    ) {}

    public JavaCamelExtraction extract(CompilationUnit cu, String relativeFilePath, AtomicInteger seq) {
        String pkg = cu.getPackageDeclaration().map(p -> p.getNameAsString()).orElse("");
        List<CamelRouteMetadata> routes = new ArrayList<>();
        List<ApiEndpointMetadata> restDslEndpoints = new ArrayList<>();
        String ownerClassName = "CamelRestDsl";

        for (ClassOrInterfaceDeclaration cls : cu.findAll(ClassOrInterfaceDeclaration.class)) {
            if (cls.isInterface()) continue;

            boolean extendsRouteBuilder = cls.getExtendedTypes().stream()
                    .anyMatch(t -> t.getNameAsString().contains("RouteBuilder"));

            if (!extendsRouteBuilder) continue;
            ownerClassName = cls.getNameAsString();

            for (MethodDeclaration method : cls.getMethods()) {
                if (!"configure".equals(method.getNameAsString())) continue;

                List<MethodCallExpr> allCalls = method.findAll(MethodCallExpr.class);
                Set<MethodCallExpr> outerChains = new LinkedHashSet<>();
                for (MethodCallExpr call : allCalls) {
                    if (call.getParentNode().filter(p -> p instanceof MethodCallExpr).isEmpty()) {
                        outerChains.add(call);
                    }
                }

                for (MethodCallExpr chainRoot : outerChains) {
                    List<MethodCallExpr> orderedCalls = flattenFluentChain(chainRoot);
                    if (orderedCalls.isEmpty()) continue;

                    String firstCallName = orderedCalls.get(0).getNameAsString();
                    if ("from".equals(firstCallName)) {
                        parseJavaRouteChain(orderedCalls, relativeFilePath, seq).ifPresent(routes::add);
                    } else if ("rest".equals(firstCallName)) {
                        parseCamelRestDslChain(orderedCalls, restDslEndpoints);
                    }
                }
            }
        }

        Optional<ControllerMetadata> restController = restDslEndpoints.isEmpty()
                ? Optional.empty()
                : Optional.of(new ControllerMetadata(
                ownerClassName,
                pkg,
                "/",
                "Apache Camel REST DSL Endpoints",
                List.of("Camel-REST"),
                restDslEndpoints
        ));

        return new JavaCamelExtraction(routes, restController);
    }

    private List<MethodCallExpr> flattenFluentChain(MethodCallExpr tail) {
        List<MethodCallExpr> chain = new ArrayList<>();
        Expression current = tail;
        while (current instanceof MethodCallExpr mce) {
            chain.add(mce);
            current = mce.getScope().orElse(null);
        }
        Collections.reverse(chain);
        return chain;
    }

    private Optional<CamelRouteMetadata> parseJavaRouteChain(
            List<MethodCallExpr> calls,
            String relativeFilePath,
            AtomicInteger seq
    ) {
        String sourceUri = firstStringArg(calls.get(0)).orElse("");
        if (sourceUri.isBlank()) return Optional.empty();

        String routeId = null;
        List<String> destinations = new ArrayList<>();
        List<String> steps = new ArrayList<>();

        for (int i = 1; i < calls.size(); i++) {
            MethodCallExpr call = calls.get(i);
            String name = call.getNameAsString();
            switch (name) {
                case "routeId" -> routeId = firstStringArg(call).orElse(routeId);
                case "to", "toD" -> firstStringArg(call).ifPresent(destinations::add);
                case "wireTap" -> firstStringArg(call).ifPresent(uri -> {
                    destinations.add(uri);
                    steps.add("wireTap(" + uri + ")");
                });
                case "bean" -> {
                    String arg = call.getArguments().isEmpty() ? "bean" : call.getArgument(0).toString();
                    steps.add("bean(" + arg.replace("\"", "") + ")");
                }
                case "process" -> {
                    String arg = call.getArguments().isEmpty() ? "processor" : call.getArgument(0).toString();
                    steps.add("process(" + arg + ")");
                }
                case "marshal", "unmarshal" -> steps.add(name);
                case "choice", "when", "otherwise", "split", "aggregate", "multicast", "filter" -> steps.add(name);
                case "log" -> {
                    String msg = firstStringArg(call).orElse("");
                    steps.add(msg.isEmpty() ? "log" : "log(\"" + msg + "\")");
                }
                default -> { }
            }
        }

        if (routeId == null || routeId.isBlank()) {
            routeId = "java-route-" + seq.getAndIncrement();
        }
        String primaryDest = destinations.isEmpty() ? "" : destinations.get(destinations.size() - 1);

        return Optional.of(new CamelRouteMetadata(
                routeId,
                sourceUri,
                primaryDest,
                List.copyOf(destinations),
                List.copyOf(steps),
                "JAVA_DSL",
                relativeFilePath
        ));
    }

    private void parseCamelRestDslChain(List<MethodCallExpr> calls, List<ApiEndpointMetadata> outEndpoints) {
        String basePath = firstStringArg(calls.get(0)).orElse("");
        String currentHttpMethod = null;
        String currentSubPath = "";
        String currentDescription = "";
        String currentRouteId = null;
        String currentRequestType = null;
        String currentResponseType = "Object";
        List<String> invokedUris = new ArrayList<>();

        for (int i = 1; i < calls.size(); i++) {
            MethodCallExpr call = calls.get(i);
            String name = call.getNameAsString();
            switch (name) {
                case "get", "post", "put", "delete", "patch" -> {
                    if (currentHttpMethod != null) {
                        outEndpoints.add(buildCamelRestEndpoint(
                                currentHttpMethod, basePath, currentSubPath, currentDescription,
                                currentRouteId, currentRequestType, currentResponseType, invokedUris
                        ));
                    }
                    currentHttpMethod = name.toUpperCase(Locale.ROOT);
                    currentSubPath = firstStringArg(call).orElse("");
                    currentDescription = "";
                    currentRouteId = null;
                    currentRequestType = null;
                    currentResponseType = "Object";
                    invokedUris = new ArrayList<>();
                }
                case "description" -> currentDescription = firstStringArg(call).orElse(currentDescription);
                case "id", "routeId" -> currentRouteId = firstStringArg(call).orElse(currentRouteId);
                case "type" -> {
                    if (!call.getArguments().isEmpty()) {
                        currentRequestType = call.getArgument(0).toString().replace(".class", "");
                    }
                }
                case "outType" -> {
                    if (!call.getArguments().isEmpty()) {
                        currentResponseType = call.getArgument(0).toString().replace(".class", "");
                    }
                }
                case "to", "toD" -> firstStringArg(call).ifPresent(invokedUris::add);
                default -> { }
            }
        }

        if (currentHttpMethod != null) {
            outEndpoints.add(buildCamelRestEndpoint(
                    currentHttpMethod, basePath, currentSubPath, currentDescription,
                    currentRouteId, currentRequestType, currentResponseType, invokedUris
            ));
        }
    }

    private ApiEndpointMetadata buildCamelRestEndpoint(
            String httpMethod,
            String basePath,
            String subPath,
            String description,
            String routeId,
            String requestType,
            String responseType,
            List<String> invokedUris
    ) {
        String fullUrl = joinPaths(basePath, subPath);
        String opId = (routeId != null && !routeId.isBlank())
                ? routeId
                : httpMethod.toLowerCase(Locale.ROOT) + fullUrl.replaceAll("[^A-Za-z0-9]", "_");

        String status = "POST".equals(httpMethod) ? "201" : "200";
        ResponseMetadata resp = new ResponseMetadata(
                responseType, responseType, status, Map.of(status, "Camel REST DSL response")
        );

        return new ApiEndpointMetadata(
                httpMethod,
                fullUrl,
                opId,
                description.isBlank() ? httpMethod + " " + fullUrl : description,
                description,
                opId,
                List.of("Camel-REST"),
                requestType != null ? List.of("application/json") : List.of(),
                List.of("application/json"),
                List.of(),
                requestType,
                requestType != null,
                resp,
                false,
                List.copyOf(invokedUris)
        );
    }

    private Optional<String> firstStringArg(MethodCallExpr call) {
        if (call.getArguments().isEmpty()) return Optional.empty();
        if (call.getArgument(0) instanceof StringLiteralExpr str) {
            return Optional.of(str.getValue());
        }
        return Optional.empty();
    }

    private String joinPaths(String base, String sub) {
        String b = (base == null || base.isBlank()) ? "/" : (base.startsWith("/") ? base : "/" + base);
        String s = (sub == null || sub.isBlank()) ? "/" : (sub.startsWith("/") ? sub : "/" + sub);
        if (b.endsWith("/") && b.length() > 1) b = b.substring(0, b.length() - 1);
        if (s.endsWith("/") && s.length() > 1) s = s.substring(0, s.length() - 1);
        if (b.equals("/") && s.equals("/")) return "/";
        if (b.equals("/")) return s;
        if (s.equals("/")) return b;
        return b + s;
    }
}
