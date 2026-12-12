export const AMBIGUITY_RULES = [
  {
    id: 'VAGUE_TERM',
    name: 'Vague Qualifier / Subjective Term',
    severity: 'HIGH',
    penalty: 25,
    highlightClass: 'hl-high',
    pattern: /\b(quickly|fast|seamlessly|efficiently|user-friendly|intuitive|robust|scalable|etc\.?|and so on|appropriate|timely)\b/gi,
    evaluate(text) {
      const matches = [...text.matchAll(this.pattern)].map((m) => m[0]);
      if (matches.length === 0) return null;
      const unique = [...new Set(matches.map((m) => m.toLowerCase()))];
      return {
        ruleId: this.id,
        ruleName: this.name,
        severity: this.severity,
        penalty: this.penalty,
        matched: unique.join(', '),
        question: `What are the exact measurable SLAs, latency thresholds, or complete enumerated list replacing "${unique.join(', ')}"?`
      };
    }
  },
  {
    id: 'MISSING_ACTOR',
    name: 'Missing Persona / Actor',
    severity: 'HIGH',
    penalty: 25,
    pattern: /\b(user|admin|administrator|customer|client|manager|analyst|system|service|api|applicant|employee|portal)\b/i,
    evaluate(text) {
      if (this.pattern.test(text)) return null;
      return {
        ruleId: this.id,
        ruleName: this.name,
        severity: this.severity,
        penalty: this.penalty,
        matched: 'No explicit actor',
        question: 'Which specific user role(s) or backend service is authorized to initiate and view this action?'
      };
    }
  },
  {
    id: 'MISSING_QUANTIFIER',
    name: 'Unquantified Constraint / Boundary',
    severity: 'MEDIUM',
    penalty: 15,
    highlightClass: 'hl-med',
    pattern: /\b(upload|file|password|limit|maximum|minimum|retry|attempt|timeout|session|batch|records|size|length)\b/gi,
    numberPattern: /\b\d+\b/,
    evaluate(text) {
      const keywordMatches = [...text.matchAll(this.pattern)].map((m) => m[0]);
      if (keywordMatches.length > 0 && !this.numberPattern.test(text)) {
        return {
          ruleId: this.id,
          ruleName: this.name,
          severity: this.severity,
          penalty: this.penalty,
          matched: [...new Set(keywordMatches)].join(', '),
          question: 'What are the exact minimum, maximum, and default numeric limits (e.g., max MB, character length, retry count)?'
        };
      }
      return null;
    }
  },
  {
    id: 'MISSING_ERROR_PATH',
    name: 'Missing Exception / Failure Path',
    severity: 'LOW',
    penalty: 10,
    pattern: /\b(fail|error|invalid|reject|exception|fallback|timeout|unauthorized|denied)\b/i,
    evaluate(text) {
      if (this.pattern.test(text)) return null;
      return {
        ruleId: this.id,
        ruleName: this.name,
        severity: this.severity,
        penalty: this.penalty,
        matched: 'Happy-path only',
        question: 'What error message, HTTP status, or rollback behavior should occur when validation fails or a dependency times out?'
      };
    }
  }
];

export function evaluateRequirement(reqId, rawText, rules = AMBIGUITY_RULES) {
  const trimmed = rawText.trim();
  if (!trimmed) {
    return { reqId, rawText: '', clarityScore: 0, flags: [] };
  }

  const flags = rules
    .map((rule) => rule.evaluate(trimmed))
    .filter(Boolean);

  const totalPenalty = flags.reduce((sum, f) => sum + f.penalty, 0);
  const clarityScore = Math.max(10, 100 - totalPenalty);

  return { reqId, rawText: trimmed, clarityScore, flags };
}

export function buildHighlightedHTML(rawText) {
  if (!rawText.trim()) return 'Start typing above to inspect inline ambiguity flags...';

  // Escape HTML first to prevent XSS
  let safe = rawText
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;');

  const vagueRule = AMBIGUITY_RULES.find((r) => r.id === 'VAGUE_TERM');
  const quantRule = AMBIGUITY_RULES.find((r) => r.id === 'MISSING_QUANTIFIER');

  safe = safe.replace(vagueRule.pattern, (match) =>
    `<mark class="hl-high" title="Vague subjective term">${match}</mark>`
  );

  if (!quantRule.numberPattern.test(rawText)) {
    safe = safe.replace(quantRule.pattern, (match) =>
      `<mark class="hl-med" title="Constraint missing numeric bound">${match}</mark>`
    );
  }

  return safe;
}