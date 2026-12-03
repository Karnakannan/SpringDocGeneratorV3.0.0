package com.example.springdocgen.parser;

import com.example.springdocgen.model.FrameworkProfile;
import com.example.springdocgen.model.ProjectArchitectureType;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;

@Component
public class ProjectFrameworkDetector {

    public FrameworkProfile detect(
            Path projectRoot,
            boolean discoveredControllers,
            boolean discoveredCamelRoutes
    ) {
        String buildTool = "UNKNOWN";
        String buildContent = "";
        Set<String> starters = new LinkedHashSet<>();

        Path pom = projectRoot.resolve("pom.xml");
        Path gradle = projectRoot.resolve("build.gradle");
        Path gradleKts = projectRoot.resolve("build.gradle.kts");

        try {
            if (Files.isRegularFile(pom)) {
                buildTool = "MAVEN";
                buildContent = Files.readString(pom, StandardCharsets.UTF_8);
            } else if (Files.isRegularFile(gradle)) {
                buildTool = "GRADLE";
                buildContent = Files.readString(gradle, StandardCharsets.UTF_8);
            } else if (Files.isRegularFile(gradleKts)) {
                buildTool = "GRADLE_KTS";
                buildContent = Files.readString(gradleKts, StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {
        }

        if (buildContent.contains("spring-boot-starter-webflux")) {
            starters.add("spring-boot-starter-webflux");
        }
        if (buildContent.contains("spring-boot-starter-web")) {
            starters.add("spring-boot-starter-web");
        }
        if (buildContent.contains("camel-spring-boot-starter") || buildContent.contains("org.apache.camel")) {
            starters.add("camel-spring-boot-starter");
        }

        boolean hasSpringWeb = discoveredControllers
                || starters.contains("spring-boot-starter-web")
                || starters.contains("spring-boot-starter-webflux");

        boolean hasApacheCamel = discoveredCamelRoutes
                || starters.contains("camel-spring-boot-starter");

        ProjectArchitectureType archType;
        if (hasSpringWeb && hasApacheCamel) {
            archType = ProjectArchitectureType.HYBRID_SPRING_BOOT_CAMEL;
        } else if (hasApacheCamel) {
            archType = ProjectArchitectureType.APACHE_CAMEL_SPRING_BOOT;
        } else if (hasSpringWeb) {
            archType = ProjectArchitectureType.SPRING_BOOT_REST;
        } else {
            archType = ProjectArchitectureType.GENERIC_JAVA;
        }

        return new FrameworkProfile(archType, hasSpringWeb, hasApacheCamel, buildTool, starters);
    }
}
