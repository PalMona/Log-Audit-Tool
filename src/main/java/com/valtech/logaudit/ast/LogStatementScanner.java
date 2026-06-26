package com.valtech.logaudit.ast;

import com.github.javaparser.ParseResult;
import com.github.javaparser.StaticJavaParser;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.stmt.CatchClause;
import com.github.javaparser.ast.visitor.VoidVisitorAdapter;
import com.valtech.logaudit.model.LogStatement;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Walks a directory tree, parses every .java file using JavaParser,
 * and extracts all slf4j / log4j logging call sites with full context.
 *
 * No application startup or classpath is needed — pure static analysis.
 */
@Slf4j
@Component
public class LogStatementScanner {

    /** All slf4j/log4j method names that represent a logging call */
    private static final Set<String> LOG_METHODS = Set.of(
            "trace", "debug", "info", "warn", "error", "fatal",
            "isTraceEnabled", "isDebugEnabled", "isInfoEnabled", "isWarnEnabled", "isErrorEnabled"
    );

    /** Common logger field names used in Spring Boot projects */
    private static final Set<String> LOGGER_FIELD_NAMES = Set.of(
            "log", "logger", "LOG", "LOGGER", "LOG4J", "log4j"
    );

    /**
     * Entry point: scan all .java files under the given source root.
     *
     * @param sourceRoot path to the Maven/Gradle source root (or project root)
     * @return list of every log statement found, with full context
     */
    public List<LogStatement> scan(Path sourceRoot) throws IOException {
        log.info("Scanning source tree: {}", sourceRoot);

        List<Path> javaFiles = collectJavaFiles(sourceRoot);
        log.info("Found {} .java files to analyse", javaFiles.size());

        List<LogStatement> results = new ArrayList<>();
        for (Path file : javaFiles) {
            try {
                results.addAll(scanFile(file));
            } catch (Exception e) {
                log.warn("Skipping {} — parse error: {}", file, e.getMessage());
            }
        }

        log.info("Extracted {} log statements total", results.size());
        return results;
    }

    // ── File collection ──────────────────────────────────────────────────────

    private List<Path> collectJavaFiles(Path root) throws IOException {
        try (Stream<Path> stream = Files.walk(root)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    // Skip generated sources and test classes (configurable)
                    .filter(p -> !p.toString().contains("/generated/"))
                    .collect(Collectors.toList());
        }
    }

    // ── Single file scanning ─────────────────────────────────────────────────

    private List<LogStatement> scanFile(Path file) throws IOException {
        String source = Files.readString(file);
        List<String> lines = Arrays.asList(source.split("\n", -1));

        CompilationUnit cu = StaticJavaParser.parse(source);

        String fullyQualified = cu.getPackageDeclaration()
                .map(pd -> pd.getNameAsString() + ".")
                .orElse("") + file.getFileName().toString().replace(".java", "");

        List<LogStatement> found = new ArrayList<>();
        cu.accept(new LogVisitor(file.toString(), fullyQualified, lines, found), null);
        return found;
    }

    // ── AST Visitor ──────────────────────────────────────────────────────────

    private static class LogVisitor extends VoidVisitorAdapter<Void> {

        private final String filePath;
        private final String fullyQualifiedClassName;
        private final List<String> sourceLines;
        private final List<LogStatement> results;

        // State tracked as we descend
        private String currentClass = "";
        private String currentMethod = "";
        private int callDepth = 0;

        LogVisitor(String filePath, String fqcn, List<String> sourceLines, List<LogStatement> results) {
            this.filePath = filePath;
            this.fullyQualifiedClassName = fqcn;
            this.sourceLines = sourceLines;
            this.results = results;
        }

        @Override
        public void visit(ClassOrInterfaceDeclaration n, Void arg) {
            String prev = currentClass;
            currentClass = n.getNameAsString();
            super.visit(n, arg);
            currentClass = prev;
        }

        @Override
        public void visit(MethodDeclaration n, Void arg) {
            String prev = currentMethod;
            int prevDepth = callDepth;
            currentMethod = n.getNameAsString();
            callDepth = 0;
            super.visit(n, arg);
            currentMethod = prev;
            callDepth = prevDepth;
        }

        @Override
        public void visit(MethodCallExpr call, Void arg) {
            // Only interested in logger.xxx(...) calls
            if (isLoggingCall(call)) {
                results.add(buildStatement(call));
            }
            callDepth++;
            super.visit(call, arg);
            callDepth--;
        }

        private boolean isLoggingCall(MethodCallExpr call) {
            if (!LOG_METHODS.contains(call.getNameAsString())) return false;

            // Check that the scope is a known logger variable name
            return call.getScope()
                    .map(scope -> LOGGER_FIELD_NAMES.contains(scope.toString()))
                    .orElse(false);
        }

        private LogStatement buildStatement(MethodCallExpr call) {
            int lineNumber = call.getBegin().map(p -> p.line).orElse(-1);
            String level = call.getNameAsString().toUpperCase(Locale.ROOT);

            // Normalise level name from method name
            if (level.equals("FATAL")) level = "ERROR"; // log4j compat

            // Extract message template (first argument)
            String messageTemplate = call.getArguments().isEmpty()
                    ? ""
                    : call.getArgument(0).toString();

            // Extract remaining arguments (after the message template)
            List<String> args = new ArrayList<>();
            for (int i = 1; i < call.getArguments().size(); i++) {
                args.add(call.getArgument(i).toString());
            }

            // Check if we're inside a catch block
            boolean inCatch = call.findAncestor(CatchClause.class).isPresent();
            String caughtVar = call.findAncestor(CatchClause.class)
                    .map(c -> c.getParameter().getNameAsString())
                    .orElse(null);

            // Pull surrounding context (5 lines before and after)
            String context = extractContext(lineNumber, sourceLines);

            // Call flow key: groups logs that participate in the same method chain
            String callFlowKey = fullyQualifiedClassName + "#" + currentMethod;

            return LogStatement.builder()
                    .filePath(filePath)
                    .className(currentClass)
                    .fullyQualifiedClassName(fullyQualifiedClassName)
                    .methodName(currentMethod)
                    .lineNumber(lineNumber)
                    .logLevel(level)
                    .messageTemplate(messageTemplate)
                    .argumentExpressions(args)
                    .rawSourceLine(lineNumber > 0 ? sourceLines.get(lineNumber - 1).trim() : "")
                    .surroundingContext(context)
                    .insideExceptionHandler(inCatch)
                    .caughtExceptionVariable(caughtVar)
                    .callDepth(callDepth)
                    .callFlowKey(callFlowKey)
                    .build();
        }

        private String extractContext(int lineNumber, List<String> lines) {
            if (lineNumber <= 0) return "";
            int from = Math.max(0, lineNumber - 6);        // 5 lines before (0-indexed)
            int to = Math.min(lines.size(), lineNumber + 5); // 5 lines after
            StringBuilder sb = new StringBuilder();
            for (int i = from; i < to; i++) {
                sb.append(String.format("%4d | %s%n", i + 1, lines.get(i)));
            }
            return sb.toString();
        }
    }
}
