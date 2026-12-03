package com.example.springdocgen.parser;

import com.example.springdocgen.model.*;
import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

@Component
public class SourceScannerEngine {

    private static final Logger log = LoggerFactory.getLogger(SourceScannerEngine.class);

    private final CamelXmlAnalyzer camelXmlAnalyzer;
    private final CamelJavaDslExtractor camelJavaDslExtractor;
    private final ProjectFrameworkDetector frameworkDetector;

    public SourceScannerEngine(
            CamelXmlAnalyzer camelXmlAnalyzer,
            CamelJavaDslExtractor camelJavaDslExtractor,
            ProjectFrameworkDetector frameworkDetector
    ) {
        this.camelXmlAnalyzer = camelXmlAnalyzer;
        this.camelJavaDslExtractor = camelJavaDslExtractor;
        this.frameworkDetector = frameworkDetector;
    }

    public ScanResult scanProject(Path projectRoot) throws IOException {
        if (!Files.exists(projectRoot) || !Files.isDirectory(projectRoot)) {
            throw new IllegalArgumentException("Invalid source directory path: " + projectRoot);
        }

        Path mainJava = projectRoot.resolve("src/main/java");
        Path scanRoot = Files.isDirectory(mainJava) ? mainJava : projectRoot;

        List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(scanRoot)) {
            javaFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> !p.toString().contains("/target/") && !p.toString().contains("/build/"))
                    .toList();
        }

        log.info("Discovered {} Java source files under {}", javaFiles.size(), scanRoot);

        ParserConfiguration config = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_17);

        ThreadLocal<JavaParser> threadParser = ThreadLocal.withInitial(() -> new JavaParser(config));

        record ParsedFile(Path path, CompilationUnit cu) {}

        List<ParsedFile> parsedFiles = javaFiles.parallelStream()
                .map(path -> parseSafely(threadParser.get(), path).map(cu -> new ParsedFile(path, cu)).orElse(null))
                .filter(Objects::nonNull)
                .toList();

        DtoRegistry dtoRegistry = new DtoRegistry();
        parsedFiles.parallelStream().forEach(pf -> dtoRegistry.indexCompilationUnit(pf.cu()));

        EndpointExtractor endpointExtractor = new EndpointExtractor();
        List<ControllerMetadata> controllers = new ArrayList<>(parsedFiles.parallelStream()
                .map(pf -> endpointExtractor.extractController(pf.cu()))
                .flatMap(Optional::stream)
                .toList());

        List<CamelRouteMetadata> javaCamelRoutes = new ArrayList<>();
        AtomicInteger javaRouteSeq = new AtomicInteger(1);
        for (ParsedFile pf : parsedFiles) {
            String rel = projectRoot.relativize(pf.path()).toString().replace('\\', '/');
            CamelJavaDslExtractor.JavaCamelExtraction extraction =
                    camelJavaDslExtractor.extract(pf.cu(), rel, javaRouteSeq);
            javaCamelRoutes.addAll(extraction.routes());
            extraction.restDslController().ifPresent(controllers::add);
        }

        controllers.sort(Comparator.comparing(ControllerMetadata::className));

        CamelAnalysisResult camelAnalysis = camelXmlAnalyzer.analyze(projectRoot, controllers, javaCamelRoutes);

        FrameworkProfile profile = frameworkDetector.detect(
                projectRoot,
                !controllers.isEmpty(),
                !camelAnalysis.routes().isEmpty()
        );

        String projectName = projectRoot.getFileName() != null
                ? projectRoot.getFileName().toString()
                : "Spring Boot API";

        return new ScanResult(projectName, profile, controllers, dtoRegistry.getAllDtos(), camelAnalysis);
    }

    private Optional<CompilationUnit> parseSafely(JavaParser parser, Path path) {
        try {
            ParseResult<CompilationUnit> result = parser.parse(path);
            return result.getResult();
        } catch (Exception e) {
            log.warn("Skipping unparseable file {}: {}", path, e.getMessage());
            return Optional.empty();
        }
    }
}
