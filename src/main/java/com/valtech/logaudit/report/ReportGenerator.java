package com.valtech.logaudit.report;

import com.valtech.logaudit.model.AuditFinding;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Generates audit reports in CSV, HTML, and console formats.
 * Pure Java — no Freemarker or any template engine.
 * Each format is fully independent; a failure in one does not block the others.
 * CSV is always written first.
 */
@Slf4j
@Component
public class ReportGenerator {

    public void generate(List<AuditFinding> findings, Path outputDir) {
        outputDir.toFile().mkdirs();

        List<AuditFinding> issues = findings.stream()
                .filter(f -> f.getOverallSeverity() != AuditFinding.Severity.OK)
                .sorted(Comparator.comparing(f -> f.getOverallSeverity().name()))
                .collect(Collectors.toList());

        try {
            generateCsv(issues, outputDir);
        } catch (Exception e) {
            log.error("CSV generation failed: {}", e.getMessage(), e);
        }

        try {
            generateHtml(issues, findings.size(), outputDir);
        } catch (Exception e) {
            log.error("HTML generation failed: {}", e.getMessage(), e);
        }

        try {
            printConsoleSummary(issues, findings.size(), outputDir);
        } catch (Exception e) {
            log.error("Console summary failed: {}", e.getMessage());
        }
    }

    // ── CSV ───────────────────────────────────────────────────────────────────

    private void generateCsv(List<AuditFinding> issues, Path outputDir) throws IOException {
        Path outFile = outputDir.resolve("log-audit-report.csv");
        // UTF-8 BOM ensures Excel opens the file with correct encoding on all platforms
        OutputStream os = Files.newOutputStream(outFile);
        os.write(new byte[]{(byte)0xEF, (byte)0xBB, (byte)0xBF}); // BOM
        try (BufferedWriter bw = new BufferedWriter(new OutputStreamWriter(os, StandardCharsets.UTF_8));
             PrintWriter pw = new PrintWriter(bw)) {

            pw.println("Severity,Class,Method,Line,CurrentLevel,Duplicate,Leakage," +
                       "Unnecessary,WrongLevel,RecommendedLevel,PoorQuality,QualityIssues," +
                       "Suggestion,Explanation");

            for (AuditFinding f : issues) {
                pw.printf("\"%s\",\"%s\",\"%s\",%d,\"%s\",%b,%b,%b,%b,\"%s\",%b,\"%s\",\"%s\",\"%s\"%n",
                        f.getOverallSeverity(),
                        f.getSource().getClassName(),
                        f.getSource().getMethodName(),
                        f.getSource().getLineNumber(),
                        f.getSource().getLogLevel(),
                        f.isDuplicate(),
                        f.isLeaksInternalStructure(),
                        f.isUnnecessary(),
                        f.isHasWrongLevel(),
                        nvl(f.getRecommendedLevel()),
                        f.isHasPoorMessageQuality(),
                        f.getQualityIssues() != null ? String.join("|", f.getQualityIssues()) : "",
                        esc(f.getSuggestedReplacement()),
                        esc(f.getExplanation())
                );
            }
        }
        log.info("CSV  report → {}", outFile.toAbsolutePath());
    }

    // ── HTML (pure Java StringBuilder — no template engine) ──────────────────

    private void generateHtml(List<AuditFinding> issues, int totalScanned, Path outputDir)
            throws IOException {

        Map<String, List<AuditFinding>> byClass = issues.stream()
                .collect(Collectors.groupingBy(
                        f -> f.getSource().getClassName(),
                        LinkedHashMap::new,
                        Collectors.toList()));

        long high   = countBy(issues, AuditFinding.Severity.HIGH);
        long medium = countBy(issues, AuditFinding.Severity.MEDIUM);
        long low    = countBy(issues, AuditFinding.Severity.LOW);
        String now  = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));

        StringBuilder sb = new StringBuilder(64 * 1024);

        // ── head ──
        sb.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n")
          .append("<meta charset=\"UTF-8\"/>\n")
          .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"/>\n")
          .append("<title>Log Audit Report</title>\n")
          .append("<style>\n")
          .append(":root{--high:#c0392b;--high-bg:#fdf2f2;--medium:#d35400;")
          .append("--medium-bg:#fef5ec;--low:#7f8c8d;--low-bg:#f4f6f6;")
          .append("--border:#dde1e7;--mono:'Courier New',monospace;}\n")
          .append("*{box-sizing:border-box;margin:0;padding:0;}\n")
          .append("body{font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif;")
          .append("font-size:14px;color:#2c3e50;background:#f8f9fa;}\n")
          .append("header{background:#1a252f;color:white;padding:24px 32px;}\n")
          .append("header h1{font-size:22px;font-weight:500;}\n")
          .append("header .sub{color:#95a5a6;font-size:13px;margin-top:4px;}\n")
          .append(".stats{display:flex;gap:16px;padding:20px 32px;flex-wrap:wrap;}\n")
          .append(".stat-card{background:white;border:1px solid var(--border);border-radius:8px;")
          .append("padding:14px 20px;min-width:130px;}\n")
          .append(".stat-card .val{font-size:28px;font-weight:500;}\n")
          .append(".stat-card .lbl{font-size:12px;color:#7f8c8d;margin-top:2px;}\n")
          .append(".high .val{color:var(--high);}.medium .val{color:var(--medium);}")
          .append(".low .val{color:var(--low);}\n")
          .append(".content{padding:0 32px 40px;}\n")
          .append(".class-section{background:white;border:1px solid var(--border);")
          .append("border-radius:8px;margin-bottom:20px;overflow:hidden;}\n")
          .append(".class-header{background:#ecf0f1;padding:10px 16px;font-weight:500;")
          .append("font-size:13px;border-bottom:1px solid var(--border);}\n")
          .append(".finding{border-bottom:1px solid var(--border);padding:14px 16px;}\n")
          .append(".finding:last-child{border-bottom:none;}\n")
          .append(".finding-header{display:flex;align-items:center;gap:10px;margin-bottom:8px;}\n")
          .append(".badge{font-size:11px;font-weight:600;padding:2px 7px;border-radius:4px;")
          .append("text-transform:uppercase;letter-spacing:.04em;}\n")
          .append(".badge-HIGH{background:var(--high-bg);color:var(--high);border:1px solid #e8b4b0;}\n")
          .append(".badge-MEDIUM{background:var(--medium-bg);color:var(--medium);border:1px solid #f0cda0;}\n")
          .append(".badge-LOW{background:var(--low-bg);color:var(--low);border:1px solid #c8cfd0;}\n")
          .append(".location{font-size:12px;color:#7f8c8d;font-family:var(--mono);}\n")
          .append(".rule-tags{display:flex;gap:6px;flex-wrap:wrap;margin-bottom:8px;}\n")
          .append(".tag{font-size:11px;padding:2px 6px;border-radius:3px;border:1px solid;}\n")
          .append(".tag-dup{background:#fef9e7;color:#9a7d0a;border-color:#f9e79f;}\n")
          .append(".tag-leak{background:#fdedec;color:#922b21;border-color:#f5b7b1;}\n")
          .append(".tag-noise{background:#f4ecf7;color:#6c3483;border-color:#d2b4de;}\n")
          .append(".tag-level{background:#eaf4fb;color:#1a5276;border-color:#a9cce3;}\n")
          .append(".tag-qual{background:#e9f7ef;color:#196f3d;border-color:#a9dfbf;}\n")
          .append(".code-block{background:#f4f6f6;border:1px solid var(--border);border-radius:4px;")
          .append("padding:8px 12px;font-family:var(--mono);font-size:12px;margin-bottom:6px;")
          .append("white-space:pre-wrap;word-break:break-all;}\n")
          .append(".suggestion{background:#eafaf1;border:1px solid #a9dfbf;}\n")
          .append(".explanation{font-size:13px;color:#515a5a;line-height:1.5;margin-top:6px;}\n")
          .append(".remove-tag{color:#c0392b;font-weight:600;font-size:12px;margin-bottom:6px;display:block;}\n")
          .append(".ok-banner{text-align:center;padding:48px 32px;color:#27ae60;font-size:18px;}\n")
          .append("</style>\n</head>\n<body>\n");

        // ── header ──
        sb.append("<header>\n")
          .append("  <h1>Log Audit Report</h1>\n")
          .append("  <div class=\"sub\">Generated ").append(h(now))
          .append(" &nbsp;&middot;&nbsp; ").append(totalScanned)
          .append(" log statements scanned</div>\n</header>\n");

        // ── stats bar ──
        sb.append("<div class=\"stats\">\n")
          .append(statCard("", issues.size(), "Total issues"))
          .append(statCard("high", high, "High severity"))
          .append(statCard("medium", medium, "Medium severity"))
          .append(statCard("low", low, "Low severity"))
          .append("</div>\n");

        sb.append("<div class=\"content\">\n");

        if (issues.isEmpty()) {
            sb.append("<div class=\"ok-banner\">&#10003; No issues found &mdash; all logs look good!</div>\n");
        } else {
            for (Map.Entry<String, List<AuditFinding>> entry : byClass.entrySet()) {
                String cls = entry.getKey();
                List<AuditFinding> clsIssues = entry.getValue();

                sb.append("<div class=\"class-section\">\n")
                  .append("  <div class=\"class-header\">").append(h(cls))
                  .append(" &nbsp;(").append(clsIssues.size()).append(" issue")
                  .append(clsIssues.size() != 1 ? "s" : "").append(")</div>\n");

                for (AuditFinding f : clsIssues) {
                    sb.append(renderFinding(f));
                }

                sb.append("</div>\n");
            }
        }

        sb.append("</div>\n</body>\n</html>\n");

        Path outFile = outputDir.resolve("log-audit-report.html");
        Files.writeString(outFile, sb.toString(), StandardCharsets.UTF_8);
        log.info("HTML report → {}", outFile.toAbsolutePath());
    }

    private String renderFinding(AuditFinding f) {
        StringBuilder s = new StringBuilder();
        String sev = f.getOverallSeverity().name();

        s.append("  <div class=\"finding\">\n");

        // header row
        s.append("    <div class=\"finding-header\">\n")
         .append("      <span class=\"badge badge-").append(sev).append("\">").append(sev).append("</span>\n")
         .append("      <span class=\"location\">")
         .append(h(f.getSource().getMethodName())).append("()")
         .append(" &middot; line ").append(f.getSource().getLineNumber())
         .append(" &middot; ").append(h(f.getSource().getLogLevel()))
         .append("</span>\n    </div>\n");

        // rule tags
        s.append("    <div class=\"rule-tags\">\n");
        if (f.isDuplicate())
            s.append("      <span class=\"tag tag-dup\">duplicate</span>\n");
        if (f.isLeaksInternalStructure())
            s.append("      <span class=\"tag tag-leak\">leaks internals</span>\n");
        if (f.isUnnecessary())
            s.append("      <span class=\"tag tag-noise\">unnecessary</span>\n");
        if (f.isHasWrongLevel())
            s.append("      <span class=\"tag tag-level\">wrong level &rarr; ")
             .append(h(f.getRecommendedLevel())).append("</span>\n");
        if (f.isHasPoorMessageQuality())
            s.append("      <span class=\"tag tag-qual\">poor quality</span>\n");
        s.append("    </div>\n");

        // original line
        if (f.getSource().getRawSourceLine() != null && !f.getSource().getRawSourceLine().isBlank()) {
            s.append("    <div class=\"code-block\">").append(h(f.getSource().getRawSourceLine()))
             .append("</div>\n");
        }

        // suggestion
        String suggestion = f.getSuggestedReplacement();
        if (suggestion != null && !suggestion.isBlank()) {
            if ("REMOVE".equalsIgnoreCase(suggestion)) {
                s.append("    <span class=\"remove-tag\">&#10007; Remove this log statement</span>\n");
            } else {
                s.append("    <div class=\"code-block suggestion\">&#10022; ")
                 .append(h(suggestion)).append("</div>\n");
            }
        }

        // explanation
        if (f.getExplanation() != null && !f.getExplanation().isBlank()) {
            s.append("    <div class=\"explanation\">").append(h(f.getExplanation()))
             .append("</div>\n");
        }

        s.append("  </div>\n");
        return s.toString();
    }

    // ── Console ───────────────────────────────────────────────────────────────

    private void printConsoleSummary(List<AuditFinding> issues, int totalScanned, Path outputDir) {
        System.out.println("\n╔══════════════════════════════════════════════════════╗");
        System.out.println("║           LOG AUDIT — SUMMARY                       ║");
        System.out.println("╚══════════════════════════════════════════════════════╝");
        System.out.printf("  Total log statements scanned : %d%n", totalScanned);
        System.out.printf("  Issues found                 : %d%n", issues.size());
        System.out.printf("  ├─ HIGH severity             : %d%n", countBy(issues, AuditFinding.Severity.HIGH));
        System.out.printf("  ├─ MEDIUM severity           : %d%n", countBy(issues, AuditFinding.Severity.MEDIUM));
        System.out.printf("  └─ LOW severity              : %d%n", countBy(issues, AuditFinding.Severity.LOW));
        System.out.println();
        System.out.printf("  Duplicates                   : %d%n", issues.stream().filter(AuditFinding::isDuplicate).count());
        System.out.printf("  Internal leakage             : %d%n", issues.stream().filter(AuditFinding::isLeaksInternalStructure).count());
        System.out.printf("  Unnecessary noise            : %d%n", issues.stream().filter(AuditFinding::isUnnecessary).count());
        System.out.printf("  Wrong log level              : %d%n", issues.stream().filter(AuditFinding::isHasWrongLevel).count());
        System.out.printf("  Poor message quality         : %d%n", issues.stream().filter(AuditFinding::isHasPoorMessageQuality).count());
        System.out.println();
        issues.stream()
                .filter(f -> f.getOverallSeverity() == AuditFinding.Severity.HIGH)
                .limit(5)
                .forEach(f -> System.out.printf("  [HIGH] %s:%d — %s%n",
                        f.getSource().getClassName(),
                        f.getSource().getLineNumber(),
                        trunc(f.getExplanation(), 70)));
        System.out.println();
        System.out.printf("  Reports saved to: %s%n%n", outputDir.toAbsolutePath());
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private String statCard(String cssClass, long val, String label) {
        String cls = cssClass.isBlank() ? "stat-card" : "stat-card " + cssClass;
        return "  <div class=\"" + cls + "\"><div class=\"val\">" + val +
               "</div><div class=\"lbl\">" + label + "</div></div>\n";
    }

    /** HTML-escape user content to prevent broken markup */
    private String h(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    private String esc(String s) {
        return s == null ? "" : s.replace("\"", "'").replace("\n", " ").replace("\r", "");
    }

    private String nvl(String s) {
        return s == null ? "" : s;
    }

    private long countBy(List<AuditFinding> findings, AuditFinding.Severity severity) {
        return findings.stream().filter(f -> f.getOverallSeverity() == severity).count();
    }

    private String trunc(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
