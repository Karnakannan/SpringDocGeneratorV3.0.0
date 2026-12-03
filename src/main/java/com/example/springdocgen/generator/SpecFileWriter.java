package com.example.springdocgen.generator;

import io.swagger.v3.core.util.Json;
import io.swagger.v3.core.util.Yaml;
import io.swagger.v3.oas.models.OpenAPI;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
public class SpecFileWriter {

    public void writeJson(OpenAPI openAPI, Path targetFile) throws IOException {
        Files.createDirectories(targetFile.getParent());
        String jsonContent = Json.pretty(openAPI);
        Files.writeString(targetFile, jsonContent, StandardCharsets.UTF_8);
    }

    public void writeYaml(OpenAPI openAPI, Path targetFile) throws IOException {
        Files.createDirectories(targetFile.getParent());
        String yamlContent = Yaml.pretty(openAPI);
        Files.writeString(targetFile, yamlContent, StandardCharsets.UTF_8);
    }
}
