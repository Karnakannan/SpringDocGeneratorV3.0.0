package com.example.springdocgen.parser;

import com.example.springdocgen.model.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.*;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

@Component
public class CamelXmlAnalyzer {

    private static final Logger log = LoggerFactory.getLogger(CamelXmlAnalyzer.class);

    private static final Set<String> INTERNAL_CAMEL_SCHEMES = Set.of(
            "direct", "direct-vm", "seda", "vm"
    );

    public CamelAnalysisResult analyze(
            Path projectRoot,
            List<ControllerMetadata> controllers,
            List<CamelRouteMetadata> preExtractedJavaRoutes
    ) throws IOException {
        List<CamelRouteMetadata> routes = new ArrayList<>(preExtractedJavaRoutes);
        AtomicInteger anonymousRouteSeq = new AtomicInteger(routes.size() + 1);

        Path resourcesDir = projectRoot.resolve("src/main/resources");
        Path scanRoot = Files.isDirectory(resourcesDir) ? resourcesDir : projectRoot;

        if (Files.exists(scanRoot)) {
            List<Path> xmlFiles;
            try (Stream<Path> walk = Files.walk(scanRoot)) {
                xmlFiles = walk
                        .filter(Files::isRegularFile)
                        .filter(p -> p.toString().toLowerCase().endsWith(".xml"))
                        .filter(p -> !p.toString().contains("/target/") && !p.toString().contains("/build/"))
                        .toList();
            }

            log.info("Scanning {} XML files for Apache Camel DSL routes under {}", xmlFiles.size(), scanRoot);

            for (Path xmlFile : xmlFiles) {
                parseCamelXmlFile(xmlFile, projectRoot, anonymousRouteSeq, routes);
            }
        }

        if (routes.isEmpty()) {
            return CamelAnalysisResult.empty();
        }

        Map<String, CamelRouteMetadata> routesByFromUri = new LinkedHashMap<>();
        for (CamelRouteMetadata r : routes) {
            if (!r.source().isBlank()) {
                routesByFromUri.putIfAbsent(stripQueryParams(r.source()), r);
            }
        }

        List<SystemEndpointClassification> classifications = new ArrayList<>();
        Set<String> detectedExternalSystems = new TreeSet<>();

        for (CamelRouteMetadata r : routes) {
            if (!r.source().isBlank()) {
                String sys = classifySystemType(r.source());
                classifications.add(new SystemEndpointClassification(r.source(), sys, "SOURCE"));
                if (!"Internal Camel".equals(sys) && !"Unknown".equals(sys)) {
                    detectedExternalSystems.add(sys);
                }
            }
            for (String dest : r.allDestinations()) {
                String sys = classifySystemType(dest);
                classifications.add(new SystemEndpointClassification(dest, sys, "DESTINATION"));
                if (!"Internal Camel".equals(sys) && !"Unknown".equals(sys)) {
                    detectedExternalSystems.add(sys);
                }
            }
        }

        Map<String, CamelRouteChain> resolvedChains = new LinkedHashMap<>();
        for (CamelRouteMetadata r : routes) {
            if (!r.source().isBlank()) {
                CamelRouteChain chain = resolveRouteChain(r, routesByFromUri);
                resolvedChains.put(stripQueryParams(r.source()), chain);
            }
        }

        List<RestToCamelMapping> restMappings = new ArrayList<>();
        for (ControllerMetadata ctrl : controllers) {
            for (ApiEndpointMetadata ep : ctrl.endpoints()) {
                for (String invokedUri : ep.invokedCamelUris()) {
                    String normalizedUri = stripQueryParams(invokedUri);
                    CamelRouteMetadata targetRoute = routesByFromUri.get(normalizedUri);
                    CamelRouteChain chain = resolvedChains.get(normalizedUri);

                    String routeId = targetRoute != null ? targetRoute.routeId() : "unresolved(" + invokedUri + ")";
                    String destination = (chain != null && !chain.terminalDestinations().isEmpty())
                            ? String.join(", ", chain.terminalDestinations())
                            : (targetRoute != null ? targetRoute.destination() : invokedUri);
                    List<String> extSystems = chain != null ? chain.externalSystems() : List.of();
                    List<String> fullFlow = chain != null ? chain.fullFlow() : List.of(invokedUri);
                    List<String> steps = chain != null ? chain.aggregatedSteps() : List.of();

                    restMappings.add(new RestToCamelMapping(
                            ep.httpMethod(),
                            ep.fullUrl(),
                            routeId,
                            invokedUri,
                            "REST API",
                            destination,
                            extSystems,
                            fullFlow,
                            steps
                    ));
                }
            }
        }

        return new CamelAnalysisResult(
                routes,
                resolvedChains,
                classifications,
                detectedExternalSystems,
                restMappings
        );
    }

    private void parseCamelXmlFile(
            Path xmlFile,
            Path projectRoot,
            AtomicInteger seq,
            List<CamelRouteMetadata> outRoutes
    ) {
        try {
            DocumentBuilderFactory factory = createSecureDocumentBuilderFactory();
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(null);
            Document doc = builder.parse(xmlFile.toFile());
            doc.getDocumentElement().normalize();

            NodeList routeNodes = doc.getElementsByTagNameNS("*", "route");
            if (routeNodes.getLength() == 0) {
                routeNodes = doc.getElementsByTagName("route");
            }

            if (routeNodes.getLength() == 0) {
                return;
            }

            String relPath = projectRoot.relativize(xmlFile).toString().replace('\\', '/');

            for (int i = 0; i < routeNodes.getLength(); i++) {
                Node node = routeNodes.item(i);
                if (node instanceof Element routeEl) {
                    String routeId = routeEl.getAttribute("id");
                    if (routeId == null || routeId.isBlank()) {
                        routeId = "route-" + seq.getAndIncrement();
                    }

                    List<String> destinations = new ArrayList<>();
                    List<String> processingSteps = new ArrayList<>();

                    traverseRouteChildren(routeEl, destinations, processingSteps);
                    String sourceUri = extractFirstFromUri(routeEl);

                    String primaryDestination = destinations.isEmpty()
                            ? ""
                            : destinations.get(destinations.size() - 1);

                    outRoutes.add(new CamelRouteMetadata(
                            routeId,
                            sourceUri,
                            primaryDestination,
                            List.copyOf(destinations),
                            List.copyOf(processingSteps),
                            "XML_DSL",
                            relPath
                    ));
                }
            }
        } catch (Exception e) {
            log.warn("Skipping malformed or unparseable XML file {}: {}", xmlFile, e.getMessage());
        }
    }

    private String extractFirstFromUri(Element routeEl) {
        NodeList children = routeEl.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element el) {
                String tag = localName(el);
                if ("from".equals(tag)) {
                    return el.getAttribute("uri").trim();
                }
            }
        }
        return "";
    }

    private void traverseRouteChildren(
            Element parent,
            List<String> destinations,
            List<String> steps
    ) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (!(child instanceof Element el)) {
                continue;
            }
            String tag = localName(el);
            switch (tag) {
                case "from" -> { }
                case "to", "toD" -> {
                    String uri = el.getAttribute("uri").trim();
                    if (!uri.isEmpty()) {
                        destinations.add(uri);
                    }
                }
                case "wireTap" -> {
                    String uri = el.getAttribute("uri").trim();
                    if (!uri.isEmpty()) {
                        destinations.add(uri);
                        steps.add("wireTap(" + uri + ")");
                    }
                }
                case "pollEnrich", "enrich" -> {
                    String uri = el.getAttribute("uri").trim();
                    if (!uri.isEmpty()) {
                        destinations.add(uri);
                        steps.add(tag + "(" + uri + ")");
                    } else {
                        steps.add(tag);
                    }
                }
                case "bean" -> {
                    String ref = firstNonBlank(el.getAttribute("ref"), el.getAttribute("beanType"), "anonymous");
                    String method = el.getAttribute("method");
                    steps.add(method != null && !method.isBlank()
                            ? "bean(" + ref + "." + method + ")"
                            : "bean(" + ref + ")");
                }
                case "process" -> {
                    String ref = firstNonBlank(el.getAttribute("ref"), "processor");
                    steps.add("process(" + ref + ")");
                }
                case "marshal", "unmarshal" -> {
                    String format = detectDataFormatChild(el);
                    steps.add(format.isEmpty() ? tag : tag + "(" + format + ")");
                }
                case "choice" -> {
                    steps.add("choice");
                    traverseRouteChildren(el, destinations, steps);
                }
                case "when" -> {
                    String expr = extractChildExpression(el);
                    steps.add(expr.isEmpty() ? "when" : "when(" + expr + ")");
                    traverseRouteChildren(el, destinations, steps);
                }
                case "otherwise" -> {
                    steps.add("otherwise");
                    traverseRouteChildren(el, destinations, steps);
                }
                case "split" -> {
                    String expr = extractChildExpression(el);
                    steps.add(expr.isEmpty() ? "split" : "split(" + expr + ")");
                    traverseRouteChildren(el, destinations, steps);
                }
                case "aggregate" -> {
                    String strategy = el.getAttribute("aggregationStrategy");
                    steps.add(strategy != null && !strategy.isBlank()
                            ? "aggregate(" + strategy + ")"
                            : "aggregate");
                    traverseRouteChildren(el, destinations, steps);
                }
                case "multicast" -> {
                    steps.add("multicast");
                    traverseRouteChildren(el, destinations, steps);
                }
                case "recipientList" -> {
                    String expr = extractChildExpression(el);
                    steps.add(expr.isEmpty() ? "recipientList" : "recipientList(" + expr + ")");
                }
                case "filter" -> {
                    String expr = extractChildExpression(el);
                    steps.add(expr.isEmpty() ? "filter" : "filter(" + expr + ")");
                    traverseRouteChildren(el, destinations, steps);
                }
                case "log" -> {
                    String msg = el.getAttribute("message");
                    steps.add(msg != null && !msg.isBlank() ? "log(\"" + msg + "\")" : "log");
                }
                default -> traverseRouteChildren(el, destinations, steps);
            }
        }
    }

    private String detectDataFormatChild(Element marshalEl) {
        NodeList children = marshalEl.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element child) {
                return localName(child);
            }
        }
        String ref = marshalEl.getAttribute("ref");
        return ref != null ? ref.trim() : "";
    }

    private String extractChildExpression(Element parent) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            if (children.item(i) instanceof Element child) {
                String tag = localName(child);
                if (Set.of("simple", "xpath", "jsonpath", "header", "constant", "method", "jq").contains(tag)) {
                    String text = child.getTextContent();
                    return text != null ? text.trim() : tag;
                }
            }
        }
        return "";
    }

    private CamelRouteChain resolveRouteChain(
            CamelRouteMetadata entryRoute,
            Map<String, CamelRouteMetadata> routesByFromUri
    ) {
        List<String> fullFlow = new ArrayList<>();
        List<String> terminalDestinations = new ArrayList<>();
        Set<String> externalSystems = new LinkedHashSet<>();
        List<String> aggregatedSteps = new ArrayList<>();
        Set<String> visitedRouteIds = new HashSet<>();

        String entrySource = entryRoute.source();
        fullFlow.add(entrySource);
        String entrySys = classifySystemType(entrySource);
        if (!"Internal Camel".equals(entrySys) && !"Unknown".equals(entrySys)) {
            externalSystems.add(entrySys);
        }

        traverseChainDfs(
                entryRoute,
                routesByFromUri,
                visitedRouteIds,
                fullFlow,
                terminalDestinations,
                externalSystems,
                aggregatedSteps
        );

        return new CamelRouteChain(
                entryRoute.routeId(),
                entrySource,
                List.copyOf(fullFlow),
                List.copyOf(terminalDestinations),
                new ArrayList<>(externalSystems),
                List.copyOf(aggregatedSteps)
        );
    }

    private void traverseChainDfs(
            CamelRouteMetadata current,
            Map<String, CamelRouteMetadata> routesByFromUri,
            Set<String> visitedRouteIds,
            List<String> fullFlow,
            List<String> terminalDestinations,
            Set<String> externalSystems,
            List<String> aggregatedSteps
    ) {
        if (!visitedRouteIds.add(current.routeId())) {
            return;
        }

        aggregatedSteps.addAll(current.processingSteps());

        for (String dest : current.allDestinations()) {
            fullFlow.add(dest);
            String normalizedDest = stripQueryParams(dest);
            if (isInternalCamelEndpoint(normalizedDest) && routesByFromUri.containsKey(normalizedDest)) {
                CamelRouteMetadata nextRoute = routesByFromUri.get(normalizedDest);
                traverseChainDfs(
                        nextRoute,
                        routesByFromUri,
                        visitedRouteIds,
                        fullFlow,
                        terminalDestinations,
                        externalSystems,
                        aggregatedSteps
                );
            } else {
                terminalDestinations.add(dest);
                String sys = classifySystemType(dest);
                if (!"Internal Camel".equals(sys) && !"Unknown".equals(sys)) {
                    externalSystems.add(sys);
                }
            }
        }
    }

    public String classifySystemType(String uri) {
        if (uri == null || uri.isBlank()) return "Unknown";
        int colonIdx = uri.indexOf(':');
        if (colonIdx <= 0) return "Unknown";
        String scheme = uri.substring(0, colonIdx).toLowerCase(Locale.ROOT).trim();

        return switch (scheme) {
            case "kafka" -> "Kafka";
            case "jms" -> "JMS";
            case "activemq" -> "ActiveMQ";
            case "rabbitmq", "spring-rabbitmq" -> "RabbitMQ";
            case "ftp" -> "FTP";
            case "sftp" -> "SFTP";
            case "file" -> "File System";
            case "http", "https", "rest", "netty-http", "undertow" -> "REST API";
            case "sql", "jdbc", "jpa", "mybatis" -> "Database";
            case "timer", "quartz", "scheduler" -> "Scheduler";
            case "direct", "direct-vm", "seda", "vm" -> "Internal Camel";
            default -> scheme.toUpperCase(Locale.ROOT);
        };
    }

    private boolean isInternalCamelEndpoint(String uri) {
        int colonIdx = uri.indexOf(':');
        if (colonIdx <= 0) return false;
        String scheme = uri.substring(0, colonIdx).toLowerCase(Locale.ROOT).trim();
        return INTERNAL_CAMEL_SCHEMES.contains(scheme);
    }

    private String stripQueryParams(String uri) {
        int qIdx = uri.indexOf('?');
        return qIdx > 0 ? uri.substring(0, qIdx).trim() : uri.trim();
    }

    private String localName(Element el) {
        return el.getLocalName() != null ? el.getLocalName() : el.getTagName();
    }

    private String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) return c.trim();
        }
        return "";
    }

    public static DocumentBuilderFactory createSecureDocumentBuilderFactory() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory;
    }
}
