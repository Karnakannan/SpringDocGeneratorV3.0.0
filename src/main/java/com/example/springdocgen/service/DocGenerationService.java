package com.example.springdocgen.service;

import com.example.springdocgen.builder.OpenApiSpecBuilder;
import com.example.springdocgen.dto.GenerateRequest;
import com.example.springdocgen.dto.GenerateResponse;
import com.example.springdocgen.generator.HtmlReportGenerator;
import com.example.springdocgen.generator.IntegrationReportGenerator;
import com.example.springdocgen.generator.SpecFileWriter;
import com.example.springdocgen.model.FrameworkProfile;
import com.example.springdocgen.model.ScanResult;
import com.example.springdocgen.parser.SourceScannerEngine;
import io.swagger.v3.oas.models.OpenAPI;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

@Service
public class DocGenerationService {

    private final SourceScannerEngine scannerEngine;
    private final OpenApiSpecBuilder specBuilder;
    private final SpecFileWriter fileWriter;
    private final HtmlReportGenerator htmlReportGenerator;
    private final IntegrationReportGenerator integrationReportGenerator;

    public DocGenerationService(
            SourceScannerEngine scannerEngine,
            OpenApiSpecBuilder specBuilder,
            SpecFileWriter fileWriter,
            HtmlReportGenerator htmlReportGenerator,
            IntegrationReportGenerator integrationReportGenerator
    ) {
        this.scannerEngine = scannerEngine;
        this.specBuilder = specBuilder;
        this.fileWriter = fileWriter;
        this.htmlReportGenerator = htmlReportGenerator;
        this.integrationReportGenerator = integrationReportGenerator;
    }

    public GenerateResponse generate(GenerateRequest request) {
        try {
            String normalizedSource = normalizePlatformPath(request.sourcePath());
            Path sourcePath = Paths.get(normalizedSource).toAbsolutePath().normalize();
            ScanResult scanResult = scannerEngine.scanProject(sourcePath);
            OpenAPI openAPI = specBuilder.build(scanResult);

            String outDirStr = normalizePlatformPath(request.resolvedOutputDir());
            Path outDir = Paths.get(outDirStr).isAbsolute()
                    ? Paths.get(outDirStr).normalize()
                    : sourcePath.resolve(outDirStr).normalize();

            Path jsonPath = outDir.resolve("openapi.json");
            Path yamlPath = outDir.resolve("openapi.yaml");
            Path htmlPath = outDir.resolve("api-report.html");
            Path integrationHtmlPath = outDir.resolve("integration-report.html");

            List<String> generatedFiles = new ArrayList<>();

            fileWriter.writeJson(openAPI, jsonPath);
            generatedFiles.add(toUnixPath(jsonPath));

            fileWriter.writeYaml(openAPI, yamlPath);
            generatedFiles.add(toUnixPath(yamlPath));

            FrameworkProfile profile = scanResult.frameworkProfile();
            boolean hasSpringRest = profile != null && profile.hasSpringWeb();
            boolean hasApacheCamel = profile != null && profile.hasApacheCamel();

            String apiHtmlStr = null;
            if (hasSpringRest || !scanResult.controllers().isEmpty() || !hasApacheCamel) {
                htmlReportGenerator.generateHtml(scanResult, htmlPath);
                apiHtmlStr = toUnixPath(htmlPath);
                generatedFiles.add(apiHtmlStr);
            }

            String integrationHtmlStr = null;
            if (hasApacheCamel || (scanResult.camelAnalysis() != null && !scanResult.camelAnalysis().routes().isEmpty())) {
                integrationReportGenerator.generateIntegrationReport(scanResult, integrationHtmlPath);
                integrationHtmlStr = toUnixPath(integrationHtmlPath);
                generatedFiles.add(integrationHtmlStr);
            }

            int totalCamelRoutes = scanResult.camelAnalysis() != null
                    ? scanResult.camelAnalysis().routes().size()
                    : 0;

            return new GenerateResponse(
                    true,
                    profile != null ? profile.architectureType().name() : "UNKNOWN",
                    hasSpringRest,
                    hasApacheCamel,
                    scanResult.controllers().size(),
                    scanResult.totalEndpoints(),
                    totalCamelRoutes,
                    generatedFiles,
                    toUnixPath(jsonPath),
                    toUnixPath(yamlPath),
                    apiHtmlStr,
                    integrationHtmlStr
            );
        } catch (IOException e) {
            throw new RuntimeException("Failed to generate OpenAPI and Camel integration documentation", e);
        }
    }

    private String toUnixPath(Path path) {
        return path.toString().replace('\\', '/');
    }

    private String normalizePlatformPath(String rawPath) {
        if (rawPath == null) return "";
        String trimmed = rawPath.trim();
        if (System.getProperty("os.name", "").toLowerCase().contains("win")
                && trimmed.matches("^/[A-Za-z](/.*)?$")) {
            char drive = Character.toUpperCase(trimmed.charAt(1));
            String rest = trimmed.length() > 2 ? trimmed.substring(2) : "/";
            return drive + ":" + rest;
        }
        return trimmed;
    }
}
