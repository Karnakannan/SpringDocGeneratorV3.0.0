# SpringDoc Generator v3.0.0

Adaptive static analysis documentation generator for:
1. **Pure Spring Boot REST Projects** (`SPRING_BOOT_REST`)
2. **Pure Apache Camel Spring Boot Projects** (`APACHE_CAMEL_SPRING_BOOT` — XML DSL, Java `RouteBuilder` DSL, and Camel `rest()` DSL)
3. **Hybrid Spring Boot + Apache Camel Projects** (`HYBRID_SPRING_BOOT_CAMEL`)
4. **Empty / Generic Java Projects** (`GENERIC_JAVA` — gracefully produces baseline OpenAPI artifacts without failing)

## Automatic Architecture Detection
When `POST /api/docs/generate` is called, **SpringDoc Generator** inspects `pom.xml`, `build.gradle(.kts)`, Java ASTs, and XML resources to classify the target project (`ProjectArchitectureType`) and generate tailored artifacts:
- `openapi.json` & `openapi.yaml` — Always generated; includes Spring MVC REST endpoints, Camel REST DSL endpoints, DTO schemas, and `x-camel-*` vendor extensions.
- `api-report.html` — Generated whenever REST endpoints exist (or baseline report for non-Camel projects).
- `integration-report.html` — Generated whenever Apache Camel (XML DSL or Java `RouteBuilder` DSL) is present, documenting route inventory, `direct`/`seda`/`vm` chains, external system dependencies, and end-to-end flows.

## Running & Testing
```bash
mvn test
mvn spring-boot:run
```

```bash
curl -X POST http://localhost:8080/api/docs/generate \
  -H "Content-Type: application/json" \
  -d '{"sourcePath": "./sample-target-project"}'
```
