package com.valtech.logaudit.model;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * The AI engine's analysis result for one LogStatement.
 * Contains findings across all five rule categories.
 */
@Data
@Builder
public class AuditFinding {

    /** Reference back to the log statement that was analysed */
    private LogStatement source;

    /** Composite severity across all findings: HIGH / MEDIUM / LOW / OK */
    private Severity overallSeverity;

    // ── Rule 1: Duplicate detection ─────────────────────────────────────────

    /** True if this log is semantically equivalent to another log in the same call flow */
    private boolean isDuplicate;

    /** File + line of the other log this duplicates, if isDuplicate is true */
    private String duplicateOf;

    // ── Rule 2: Internal structure leakage ──────────────────────────────────

    /** True if the log exposes internal package paths, class names, or full stack traces */
    private boolean leaksInternalStructure;

    /** Description of what is being leaked */
    private String leakageDetail;

    // ── Rule 3: Noise / unnecessary logs ────────────────────────────────────

    /** True if the log adds no diagnostic value and can be removed */
    private boolean isUnnecessary;

    /** Reason the log is considered noise */
    private String unnecessaryReason;

    // ── Rule 4: Log level correctness ───────────────────────────────────────

    /** True if the log level is wrong for the context */
    private boolean hasWrongLevel;

    /** The current level used in code */
    private String currentLevel;

    /** The level the AI recommends */
    private String recommendedLevel;

    /** Reason for the level recommendation */
    private String levelReason;

    // ── Rule 5: Message quality / clarity ───────────────────────────────────

    /** True if the message is vague, missing method name, or logs unnecessary parameters */
    private boolean hasPoorMessageQuality;

    /** Specific issues: MISSING_METHOD_NAME, EXCESSIVE_PARAMS, VAGUE_MESSAGE, etc. */
    private List<String> qualityIssues;

    // ── Suggested fix ───────────────────────────────────────────────────────

    /** AI-generated replacement log statement. Null if the log should be removed. */
    private String suggestedReplacement;

    /** Human-readable explanation of all changes suggested */
    private String explanation;

    public enum Severity {
        HIGH, MEDIUM, LOW, OK
    }
}
