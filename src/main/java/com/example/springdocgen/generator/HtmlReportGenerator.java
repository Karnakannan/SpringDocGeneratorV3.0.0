package com.example.springdocgen.generator;

import com.example.springdocgen.model.*;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
public class HtmlReportGenerator {

    public void generateHtml(ScanResult scanResult, Path targetFile) throws IOException {
        Files.createDirectories(targetFile.getParent());
        String arch = scanResult.frameworkProfile() != null
                ? scanResult.frameworkProfile().architectureType().name()
                : "UNKNOWN";

        StringBuilder html = new StringBuilder();
        html.append("""
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>%s - API Documentation Report</title>
                  <style>
                    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; margin: 0; padding: 24px; background: #f8fafc; color: #0f172a; }
                    .header { background: #1e293b; color: #fff; padding: 24px; border-radius: 8px; margin-bottom: 24px; }
                    .stats { display: flex; gap: 16px; margin-top: 12px; flex-wrap: wrap; }
                    .stat-box { background: #334155; padding: 8px 16px; border-radius: 6px; font-size: 14px; }
                    .controller { background: #fff; border: 1px solid #e2e8f0; border-radius: 8px; padding: 20px; margin-bottom: 24px; }
                    .endpoint { border: 1px solid #cbd5e1; border-radius: 6px; padding: 14px; margin-top: 12px; background: #fcfcfd; }
                    .badge { display: inline-block; padding: 3px 10px; border-radius: 4px; font-weight: 700; font-size: 12px; color: #fff; margin-right: 10px; }
                    .GET { background: #2563eb; } .POST { background: #16a34a; } .PUT { background: #d97706; }
                    .DELETE { background: #dc2626; } .PATCH { background: #7c3aed; }
                    table { width: 100%%; border-collapse: collapse; margin-top: 10px; font-size: 13px; }
                    th, td { border: 1px solid #e2e8f0; padding: 8px; text-align: left; }
                    th { background: #f1f5f9; }
                    code { background: #f1f5f9; padding: 2px 6px; border-radius: 4px; font-size: 13px; }
                  </style>
                </head>
                <body>
                  <div class="header">
                    <h1>%s — Static API Report</h1>
                    <div class="stats">
                      <div class="stat-box">Architecture: <strong>%s</strong></div>
                      <div class="stat-box">Controllers: <strong>%d</strong></div>
                      <div class="stat-box">Endpoints: <strong>%d</strong></div>
                      <div class="stat-box">DTO Schemas: <strong>%d</strong></div>
                      <div class="stat-box">Camel Routes: <strong>%d</strong></div>
                    </div>
                  </div>
                """.formatted(
                escape(scanResult.projectName()),
                escape(scanResult.projectName()),
                escape(arch),
                scanResult.controllers().size(),
                scanResult.totalEndpoints(),
                scanResult.dtos().size(),
                scanResult.camelAnalysis() != null ? scanResult.camelAnalysis().routes().size() : 0
        ));

        if (scanResult.controllers().isEmpty()) {
            html.append("<div class='controller'><h2>No REST Controllers Detected</h2>")
                .append("<p>Detected architecture: <code>")
                .append(escape(arch))
                .append("</code>. No Spring MVC or Camel REST DSL endpoints were found.</p></div>");
        }

        for (ControllerMetadata ctrl : scanResult.controllers()) {
            html.append("<div class='controller'>");
            html.append("<h2>").append(escape(ctrl.className())).append(" <code>")
                    .append(escape(ctrl.basePath())).append("</code></h2>");
            html.append("<p><strong>Package:</strong> <code>").append(escape(ctrl.packageName())).append("</code></p>");
            if (!ctrl.description().isBlank()) {
                html.append("<p>").append(escape(ctrl.description())).append("</p>");
            }

            for (ApiEndpointMetadata ep : ctrl.endpoints()) {
                html.append("<div class='endpoint'>");
                html.append("<div><span class='badge ").append(ep.httpMethod()).append("'>")
                        .append(ep.httpMethod()).append("</span><strong><code>")
                        .append(escape(ep.fullUrl())).append("</code></strong> — ")
                        .append(escape(ep.summary())).append("</div>");

                if (!ep.parameters().isEmpty()) {
                    html.append("<table><tr><th>Parameter</th><th>In</th><th>Type</th><th>Required</th><th>Default</th><th>Description</th></tr>");
                    for (ParameterMetadata p : ep.parameters()) {
                        html.append("<tr><td><code>").append(escape(p.name())).append("</code></td>")
                                .append("<td>").append(escape(p.location())).append("</td>")
                                .append("<td><code>").append(escape(p.dataType())).append("</code></td>")
                                .append("<td>").append(p.required()).append("</td>")
                                .append("<td>").append(p.defaultValue() != null ? escape(p.defaultValue()) : "-").append("</td>")
                                .append("<td>").append(escape(p.description())).append("</td></tr>");
                    }
                    html.append("</table>");
                }

                if (ep.requestBodyType() != null) {
                    html.append("<p><strong>Request Body:</strong> <code>").append(escape(ep.requestBodyType())).append("</code></p>");
                }
                if (!ep.invokedCamelUris().isEmpty()) {
                    html.append("<p><strong>Invoked Camel Routes:</strong> <code>")
                            .append(escape(String.join(", ", ep.invokedCamelUris()))).append("</code></p>");
                }
                html.append("<p><strong>Response:</strong> <code>").append(escape(ep.response().rawReturnType()))
                        .append("</code> (Default HTTP ").append(ep.response().defaultStatusCode()).append(")</p>");
                html.append("</div>");
            }
            html.append("</div>");
        }

        html.append("</body></html>");
        Files.writeString(targetFile, html.toString(), StandardCharsets.UTF_8);
    }

    private String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
