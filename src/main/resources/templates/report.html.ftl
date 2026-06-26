<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>Log Audit Report</title>
<style>
  :root {
    --high: #c0392b; --high-bg: #fdf2f2;
    --medium: #d35400; --medium-bg: #fef5ec;
    --low: #7f8c8d; --low-bg: #f4f6f6;
    --ok: #27ae60;
    --border: #dde1e7;
    --mono: 'Courier New', monospace;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif;
         font-size: 14px; color: #2c3e50; background: #f8f9fa; }
  header { background: #1a252f; color: white; padding: 24px 32px; }
  header h1 { font-size: 22px; font-weight: 500; }
  header .sub { color: #95a5a6; font-size: 13px; margin-top: 4px; }

  .stats { display: flex; gap: 16px; padding: 20px 32px; flex-wrap: wrap; }
  .stat-card { background: white; border: 1px solid var(--border); border-radius: 8px;
               padding: 14px 20px; min-width: 130px; }
  .stat-card .val { font-size: 28px; font-weight: 500; }
  .stat-card .lbl { font-size: 12px; color: #7f8c8d; margin-top: 2px; }
  .high .val { color: var(--high); }
  .medium .val { color: var(--medium); }
  .low .val { color: var(--low); }

  .content { padding: 0 32px 40px; }

  .class-section { background: white; border: 1px solid var(--border); border-radius: 8px;
                   margin-bottom: 20px; overflow: hidden; }
  .class-header { background: #ecf0f1; padding: 10px 16px; font-weight: 500;
                  font-size: 13px; border-bottom: 1px solid var(--border); }

  .finding { border-bottom: 1px solid var(--border); padding: 14px 16px; }
  .finding:last-child { border-bottom: none; }

  .finding-header { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
  .badge { font-size: 11px; font-weight: 600; padding: 2px 7px; border-radius: 4px;
           text-transform: uppercase; letter-spacing: 0.04em; }
  .badge-HIGH   { background: var(--high-bg);   color: var(--high);   border: 1px solid #e8b4b0; }
  .badge-MEDIUM { background: var(--medium-bg); color: var(--medium); border: 1px solid #f0cda0; }
  .badge-LOW    { background: var(--low-bg);    color: var(--low);    border: 1px solid #c8cfd0; }

  .location { font-size: 12px; color: #7f8c8d; font-family: var(--mono); }
  .rule-tags { display: flex; gap: 6px; flex-wrap: wrap; margin-bottom: 8px; }
  .tag { font-size: 11px; padding: 2px 6px; border-radius: 3px; border: 1px solid; }
  .tag-dup   { background: #fef9e7; color: #9a7d0a; border-color: #f9e79f; }
  .tag-leak  { background: #fdedec; color: #922b21; border-color: #f5b7b1; }
  .tag-noise { background: #f4ecf7; color: #6c3483; border-color: #d2b4de; }
  .tag-level { background: #eaf4fb; color: #1a5276; border-color: #a9cce3; }
  .tag-qual  { background: #e9f7ef; color: #196f3d; border-color: #a9dfbf; }

  .code-block { background: #f4f6f6; border: 1px solid var(--border); border-radius: 4px;
                padding: 8px 12px; font-family: var(--mono); font-size: 12px;
                margin-bottom: 6px; white-space: pre-wrap; word-break: break-all; }
  .suggestion { background: #eafaf1; border: 1px solid #a9dfbf; }
  .explanation { font-size: 13px; color: #515a5a; line-height: 1.5; }
  .remove-tag { color: #c0392b; font-weight: 600; font-size: 12px; }
</style>
</head>
<body>

<header>
  <h1>Log Audit Report</h1>
  <div class="sub">Generated ${generatedAt} &nbsp;·&nbsp; ${totalScanned} log statements scanned</div>
</header>

<div class="stats">
  <div class="stat-card"><div class="val">${totalIssues}</div><div class="lbl">Total issues</div></div>
  <div class="stat-card high"><div class="val">${highCount}</div><div class="lbl">High severity</div></div>
  <div class="stat-card medium"><div class="val">${mediumCount}</div><div class="lbl">Medium severity</div></div>
  <div class="stat-card low"><div class="val">${lowCount}</div><div class="lbl">Low severity</div></div>
</div>

<div class="content">
<#list byClass?keys as className>
  <div class="class-section">
    <div class="class-header">${className} &nbsp;(${byClass[className]?size} issue<#if byClass[className]?size != 1>s</#if>)</div>

    <#list byClass[className] as f>
    <div class="finding">
      <div class="finding-header">
        <span class="badge badge-${f.overallSeverity}">${f.overallSeverity}</span>
        <span class="location">${f.source.methodName}() · line ${f.source.lineNumber} · ${f.source.logLevel}</span>
      </div>

      <div class="rule-tags">
        <#if f.isDuplicate><span class="tag tag-dup">duplicate</span></#if>
        <#if f.leaksInternalStructure><span class="tag tag-leak">leaks internals</span></#if>
        <#if f.isUnnecessary><span class="tag tag-noise">unnecessary</span></#if>
        <#if f.hasWrongLevel><span class="tag tag-level">wrong level → ${f.recommendedLevel}</span></#if>
        <#if f.hasPoorMessageQuality><span class="tag tag-qual">poor quality</span></#if>
      </div>

      <div class="code-block">${f.source.rawSourceLine}</div>

      <#if f.suggestedReplacement?? && f.suggestedReplacement != "REMOVE">
        <div class="code-block suggestion">✦ ${f.suggestedReplacement}</div>
      <#elseif f.suggestedReplacement?? && f.suggestedReplacement == "REMOVE">
        <div class="remove-tag">✗ Remove this log statement</div>
      </#if>

      <div class="explanation">${f.explanation!""}</div>
    </div>
    </#list>
  </div>
</#list>
</div>

</body>
</html>
