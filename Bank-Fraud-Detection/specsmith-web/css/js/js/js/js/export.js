function triggerDownload(filename, content, mimeType) {
  const blob = new Blob([content], { type: mimeType });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

export function exportAsMarkdown(analysis, scenarios, checkedSet) {
  const lines = [
    `# SpecSmith Requirement Analysis: ${analysis.reqId}`,
    `- **Clarity Score:** ${analysis.clarityScore}/100`,
    `- **Requirement:** "${analysis.rawText}"`,
    '',
    '## Client Clarification Questions',
    ...(analysis.flags.length
      ? analysis.flags.map((f, idx) => `- [${checkedSet.has(idx) ? 'x' : ' '}] **[${f.severity}]** ${f.question}`)
      : ['- None. Requirement is unambiguous.']),
    '',
    '## Generated Test Scenarios',
    '| Test ID | Type | Scenario | Expected Outcome |',
    '| :--- | :--- | :--- | :--- |',
    ...scenarios.map((s) => `| ${s.testId} | ${s.type} | ${s.title} | ${s.expected} |`)
  ];

  triggerDownload(`${analysis.reqId}_SpecSmith.md`, lines.join('\n'), 'text/markdown;charset=utf-8');
}

export function exportAsCSV(scenarios) {
  const escapeCsv = (val) => `"${String(val).replace(/"/g, '""')}"`;
  const rows = [
    ['Test ID', 'Requirement ID', 'Type', 'Scenario Title', 'Expected Outcome'].join(','),
    ...scenarios.map((s) =>
      [s.testId, s.reqId, s.type, s.title, s.expected].map(escapeCsv).join(',')
    )
  ];

  triggerDownload('SpecSmith_Test_Scenarios.csv', rows.join('\n'), 'text/csv;charset=utf-8');
}