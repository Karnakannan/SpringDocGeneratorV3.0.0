package com.example.springdocgen.generator;

import com.example.springdocgen.model.*;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

@Component
public class IntegrationReportGenerator {

    public void generateIntegrationReport(ScanResult scanResult, Path targetFile) throws IOException {
        Files.createDirectories(targetFile.getParent());
        CamelAnalysisResult camel = scanResult.camelAnalysis() != null
                ? scanResult.camelAnalysis()
                : CamelAnalysisResult.empty();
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
                  <title>%s - Apache Camel Integration Landscape Report</title>
                  <style>
                    body { font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; margin: 0; padding: 24px; background: #f8fafc; color: #0f172a; }
                    .header { background: #0f172a; color: #fff; padding: 24px; border-radius: 8px; margin-bottom: 24px; }
                    .stats { display: flex; gap: 16px; margin-top: 12px; flex-wrap: wrap; }
                    .stat-box { background: #1e293b; padding: 8px 16px; border-radius: 6px; font-size: 14px; border: 1px solid #334155; }
                    .section { background: #fff; border: 1px solid #e2e8f0; border-radius: 8px; padding: 20px; margin-bottom: 24px; }
                    .pill { display: inline-block; background: #e0f2fe; color: #0369a1; border: 1px solid #bae6fd; padding: 4px 12px; border-radius: 999px; font-weight: 600; font-size: 13px; margin: 4px 6px 4px 0; }
                    table { width: 100%%; border-collapse: collapse; margin-top: 12px; font-size: 13px; }
                    th, td { border: 1px solid #e2e8f0; padding: 10px; text-align: left; vertical-align: top; }
                    th { background: #f1f5f9; }
                    code { background: #f1f5f9; padding: 2px 6px; border-radius: 4px; font-size: 13px; }
                    .flow-card { background: #f8fafc; border: 1px solid #cbd5e1; border-radius: 6px; padding: 16px; margin-bottom: 14px; font-family: ui-monospace, SFMono-Regular, Menlo, monospace; font-size: 13px; }
                    .flow-step { padding: 4px 0; }
                    .arrow { color: #2563eb; font-weight: bold; padding-left: 16px; }
                  </style>
                </head>
                <body>
                  <div class="header">
                    <h1>%s — Enterprise Integration Landscape</h1>
                    <div class="stats">
                      <div class="stat-box">Detected Architecture: <strong>%s</strong></div>
                      <div class="stat-box">Camel Routes (XML + Java): <strong>%d</strong></div>
                      <div class="stat-box">REST-to-Camel Mappings: <strong>%d</strong></div>
                      <div class="stat-box">External Systems: <strong>%d</strong></div>
                    </div>
                  </div>
                """.formatted(
                escape(scanResult.projectName()),
                escape(scanResult.projectName()),
                escape(arch),
                camel.routes().size(),
                camel.restMappings().size(),
                camel.detectedExternalSystems().size()
        ));

        html.append("<div class='section'><h2>System Dependencies</h2>");
        if (camel.detectedExternalSystems().isEmpty()) {
            html.append("<p>No external integration systems detected.</p>");
        } else {
            html.append("<div>");
            for (String sys : camel.detectedExternalSystems()) {
                html.append("<span class='pill'>").append(escape(sys)).append("</span>");
            }
            html.append("</div>");
        }
        html.append("</div>");

        html.append("<div class='section'><h2>Route Inventory</h2>");
        if (camel.routes().isEmpty()) {
            html.append("<p>No Apache Camel XML or Java DSL routes discovered in this project.</p>");
        } else {
            html.append("<table><tr><th>Route ID</th><th>DSL Type</th><th>Source</th><th>Destination</th><th>Processing Steps</th><th>Definition File</th></tr>");
            for (CamelRouteMetadata r : camel.routes()) {
                html.append("<tr>")
                        .append("<td><strong>").append(escape(r.routeId())).append("</strong></td>")
                        .append("<td><code>").append(escape(r.routeType())).append("</code></td>")
                        .append("<td><code>").append(escape(r.source())).append("</code></td>")
                        .append("<td><code>").append(escape(String.join(", ", r.allDestinations()))).append("</code></td>")
                        .append("<td>").append(r.processingSteps().isEmpty() ? "-" : escape(String.join(" -> ", r.processingSteps()))).append("</td>")
                        .append("<td><code>").append(escape(r.sourceFile())).append("</code></td>")
                        .append("</tr>");
            }
            html.append("</table>");
        }
        html.append("</div>");

        html.append("<div class='section'><h2>End-to-End Route Flow</h2>");
        if (!camel.restMappings().isEmpty()) {
            for (RestToCamelMapping m : camel.restMappings()) {
                html.append("<div class='flow-card'>");
                html.append("<div class='flow-step'><strong>").append(escape(m.httpMethod())).append(" ")
                        .append(escape(m.api())).append("</strong> (Route: ").append(escape(m.camelRoute())).append(")</div>");
                for (String hop : m.fullFlow()) {
                    html.append("<div class='arrow'>|<br/>V</div>");
                    html.append("<div class='flow-step'>").append(escape(hop)).append("</div>");
                }
                if (!m.externalSystems().isEmpty()) {
                    html.append("<div class='arrow'>|<br/>V</div>");
                    html.append("<div class='flow-step'><strong>External Systems: ")
                            .append(escape(String.join(", ", m.externalSystems()))).append("</strong></div>");
                }
                html.append("</div>");
            }
        }

        for (CamelRouteChain chain : camel.resolvedChainsByEntryUri().values()) {
            boolean alreadyShownInRest = camel.restMappings().stream()
                    .anyMatch(m -> m.entryUri().equals(chain.entryPoint()));
            if (alreadyShownInRest) continue;

            html.append("<div class='flow-card'>");
            html.append("<div class='flow-step'><strong>Route Entry: ").append(escape(chain.entryRouteId())).append("</strong></div>");
            for (int i = 0; i < chain.fullFlow().size(); i++) {
                if (i > 0) {
                    html.append("<div class='arrow'>|<br/>V</div>");
                }
                html.append("<div class='flow-step'>").append(escape(chain.fullFlow().get(i))).append("</div>");
            }
            html.append("</div>");
        }
        html.append("</div>");

        html.append("</body></html>");
        Files.writeString(targetFile, html.toString(), StandardCharsets.UTF_8);
    }

    private String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
