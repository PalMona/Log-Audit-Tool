package com.valtech.logaudit.model;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Represents a single log statement extracted from source code by the AST scanner.
 * This is the core unit of analysis passed to the AI engine.
 */
@Data
@Builder
public class LogStatement {

    /** Absolute path to the source file */
    private String filePath;

    /** Simple class name (e.g. OrderService) */
    private String className;

    /** Fully qualified class name */
    private String fullyQualifiedClassName;

    /** Enclosing method name */
    private String methodName;

    /** Line number in the source file */
    private int lineNumber;

    /** The slf4j/log4j level: TRACE, DEBUG, INFO, WARN, ERROR */
    private String logLevel;

    /** The raw log message template as written in source, e.g. "Processing order {}" */
    private String messageTemplate;

    /** The argument expressions passed to the log call, e.g. ["orderId", "order.getStatus()"] */
    private List<String> argumentExpressions;

    /** Full source line as written in code */
    private String rawSourceLine;

    /**
     * The surrounding code context: up to 5 lines before and 5 lines after this log statement.
     * Used by the AI to understand intent and call flow.
     */
    private String surroundingContext;

    /**
     * Whether this log call is inside a catch/finally block.
     * Key signal for log-level correctness (exceptions should be ERROR).
     */
    private boolean insideExceptionHandler;

    /**
     * The exception variable name if inside a catch block, e.g. "e" or "ex".
     * Null if not in an exception handler.
     */
    private String caughtExceptionVariable;

    /**
     * Call depth within the method — helps identify duplicate logging across
     * a chain of delegating calls (e.g. controller → service → repository).
     */
    private int callDepth;

    /**
     * Unique key for grouping logs from the same logical call flow.
     * Derived from class + method + call depth during AST traversal.
     */
    private String callFlowKey;
}
