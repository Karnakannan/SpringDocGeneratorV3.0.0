package com.example.springdocgen;

import com.example.springdocgen.builder.OpenApiSpecBuilder;
import com.example.springdocgen.dto.GenerateRequest;
import com.example.springdocgen.dto.GenerateResponse;
import com.example.springdocgen.model.*;
import com.example.springdocgen.parser.SourceScannerEngine;
import com.example.springdocgen.service.DocGenerationService;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class StaticAnalyzerIntegrationTest {

    @Autowired
    private SourceScannerEngine scannerEngine;

    @Autowired
    private OpenApiSpecBuilder specBuilder;

    @Autowired
    private DocGenerationService generationService;

    @Test
    void shouldDetectHybridSpringBootAndCamelProject() throws Exception {
        Path samplePath = Paths.get("sample-target-project");
        ScanResult result = scannerEngine.scanProject(samplePath);

        assertEquals(ProjectArchitectureType.HYBRID_SPRING_BOOT_CAMEL, result.frameworkProfile().architectureType());
        assertTrue(result.frameworkProfile().hasSpringWeb());
        assertTrue(result.frameworkProfile().hasApacheCamel());
        assertEquals(2, result.controllers().size());
        assertEquals(3, result.camelAnalysis().routes().size());

        CamelRouteChain orderChain = result.camelAnalysis().resolvedChainsByEntryUri().get("direct:create-order");
        assertNotNull(orderChain);
        assertEquals(List.of("direct:create-order", "direct:publish-order", "kafka:orders"), orderChain.fullFlow());

        OpenAPI openAPI = specBuilder.build(result);
        PathItem camelOrderPath = openAPI.getPaths().get("/api/v1/camel-orders");
        assertNotNull(camelOrderPath);
        Operation postOp = camelOrderPath.getPost();
        assertEquals("createOrderRoute", postOp.getExtensions().get("x-camel-route-id"));
        assertEquals("kafka:orders", postOp.getExtensions().get("x-camel-destination"));
    }

    @Test
    void shouldHandlePureSpringBootProjectWithoutCamel(@TempDir Path pureSpringDir, @TempDir Path tempOut) throws Exception {
        Files.writeString(pureSpringDir.resolve("pom.xml"), "<project><dependencies><dependency><artifactId>spring-boot-starter-web</artifactId></dependency></dependencies></project>");
        Path javaDir = pureSpringDir.resolve("src/main/java/com/demo");
        Files.createDirectories(javaDir);
        Files.writeString(javaDir.resolve("PingController.java"),
                "package com.demo; import org.springframework.web.bind.annotation.*; @RestController @RequestMapping(\"/ping\") public class PingController { @GetMapping public String ping() { return \"pong\"; } }");

        GenerateResponse resp = generationService.generate(new GenerateRequest(pureSpringDir.toString(), tempOut.toString()));
        assertTrue(resp.success());
        assertEquals("SPRING_BOOT_REST", resp.detectedFramework());
        assertTrue(resp.hasSpringRest());
        assertFalse(resp.hasApacheCamel());
        assertEquals(1, resp.totalControllers());
        assertEquals(1, resp.totalApis());
        assertEquals(0, resp.totalCamelRoutes());
        assertNotNull(resp.htmlReport());
        assertNull(resp.integrationReport());
        assertTrue(Files.exists(tempOut.resolve("api-report.html")));
        assertFalse(Files.exists(tempOut.resolve("integration-report.html")));
    }

    @Test
    void shouldHandlePureApacheCamelProjectWithoutSpringRest(@TempDir Path pureCamelDir, @TempDir Path tempOut) throws Exception {
        Files.writeString(pureCamelDir.resolve("pom.xml"), "<project><dependencies><dependency><artifactId>camel-spring-boot-starter</artifactId></dependency></dependencies></project>");
        Path camelDir = pureCamelDir.resolve("src/main/resources/camel");
        Files.createDirectories(camelDir);
        Files.writeString(camelDir.resolve("file-to-kafka.xml"),
                "<camelContext xmlns=\"http://camel.apache.org/schema/spring\"><route id=\"fileIngestRoute\"><from uri=\"file:/data/inbox\"/><unmarshal><csv/></unmarshal><to uri=\"kafka:raw-events\"/></route></camelContext>");

        GenerateResponse resp = generationService.generate(new GenerateRequest(pureCamelDir.toString(), tempOut.toString()));
        assertTrue(resp.success());
        assertEquals("APACHE_CAMEL_SPRING_BOOT", resp.detectedFramework());
        assertFalse(resp.hasSpringRest());
        assertTrue(resp.hasApacheCamel());
        assertEquals(0, resp.totalControllers());
        assertEquals(1, resp.totalCamelRoutes());
        assertNull(resp.htmlReport());
        assertNotNull(resp.integrationReport());
        assertTrue(Files.exists(tempOut.resolve("openapi.json")));
        assertTrue(Files.exists(tempOut.resolve("openapi.yaml")));
        assertTrue(Files.exists(tempOut.resolve("integration-report.html")));
        assertFalse(Files.exists(tempOut.resolve("api-report.html")));
    }
}
