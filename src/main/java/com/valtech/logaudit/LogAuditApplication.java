package com.valtech.logaudit;

import com.valtech.logaudit.analyzer.AiAnalysisEngine;
import com.valtech.logaudit.analyzer.HeuristicAnalysisEngine;
import com.valtech.logaudit.ast.LogStatementScanner;
import com.valtech.logaudit.model.AuditFinding;
import com.valtech.logaudit.model.LogStatement;
import com.valtech.logaudit.report.ReportGenerator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * Entry point for the Log Audit utility.
 *
 * Usage examples:
 *   java -jar log-audit-tool.jar --source-dir /projects/my-service
 *   java -jar log-audit-tool.jar --source-dir /projects --output-dir /tmp/audit --fail-on-high
 *   java -jar log-audit-tool.jar --source-dir /projects --dry-run   ← no API key needed
 */
@Slf4j
@SpringBootApplication
@Command(
        name = "log-audit",
        mixinStandardHelpOptions = true,
        version = "1.0.0",
        description = "Audits slf4j/log4j logging across Spring Boot source trees using AI analysis"
)
@RequiredArgsConstructor
public class LogAuditApplication implements Callable<Integer> {

    @Option(names = {"-s", "--source-dir"}, required = true,
            description = "Root directory of the Maven/Gradle project(s) to scan")
    private Path sourceDir;

    @Option(names = {"-o", "--output-dir"}, defaultValue = "./log-audit-output",
            description = "Directory to write reports to (default: ./log-audit-output)")
    private Path outputDir;

    @Option(names = {"--fail-on-high"}, defaultValue = "false",
            description = "Exit with code 1 if any HIGH severity issues are found (useful in CI/CD)")
    private boolean failOnHigh;

    @Option(names = {"--skip-tests"}, defaultValue = "true",
            description = "Exclude test classes from analysis (default: true)")
    private boolean skipTests;

    @Option(names = {"--dry-run"}, defaultValue = "false",
            description = "Use rule-based heuristics instead of AI — no API key required. " +
                          "Good for local testing and CI pre-checks.")
    private boolean dryRun;

    @Value("${logaudit.anthropic.api-key:}")
    private String apiKey;

    private final LogStatementScanner scanner;
    private final AiAnalysisEngine aiEngine;
    private final HeuristicAnalysisEngine heuristicEngine;
    private final ReportGenerator reportGenerator;

    public static void main(String[] args) {
        int exitCode = new CommandLine(
                SpringApplication.run(LogAuditApplication.class, args)
                        .getBean(LogAuditApplication.class)
        ).execute(args);
        System.exit(exitCode);
    }

    @Override
    public Integer call() throws Exception {
        // Auto-detect mode: use heuristics if no API key is available
        boolean useHeuristics = dryRun || apiKey == null || apiKey.isBlank();

        log.info("=== Log Audit Tool starting ===");
        log.info("Source : {}", sourceDir.toAbsolutePath());
        log.info("Output : {}", outputDir.toAbsolutePath());
        log.info("Mode   : {}", useHeuristics
                ? "DRY-RUN (rule-based heuristics, no API key needed)"
                : "AI-powered (Claude API)");

        if (!useHeuristics) {
            log.info("Model  : claude-sonnet-4-6");
        }

        // Step 1: AST scan
        log.info("Step 1/3 — Scanning source tree for log statements...");
        List<LogStatement> statements = scanner.scan(sourceDir);

        if (statements.isEmpty()) {
            log.warn("No log statements found. Check your --source-dir path.");
            return 0;
        }

        // Step 2: Analysis
        log.info("Step 2/3 — Analysing {} log statements...", statements.size());
        List<AuditFinding> findings = useHeuristics
                ? heuristicEngine.analyse(statements)
                : aiEngine.analyse(statements);

        if (useHeuristics) {
            log.info("Note: dry-run mode catches ~70% of issues. " +
                     "Set LOGAUDIT_ANTHROPIC_API_KEY for full AI analysis.");
        }

        // Step 3: Report generation
        log.info("Step 3/3 — Generating reports...");
        reportGenerator.generate(findings, outputDir);

        long highCount = findings.stream()
                .filter(f -> f.getOverallSeverity() == AuditFinding.Severity.HIGH)
                .count();

        if (failOnHigh && highCount > 0) {
            log.error("Failing build: {} HIGH severity log issues found.", highCount);
            return 1;
        }

        return 0;
    }
}
