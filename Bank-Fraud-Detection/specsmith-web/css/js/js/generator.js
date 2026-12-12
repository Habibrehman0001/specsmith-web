export function generateTestScenarios(reqId, rawText) {
  const text = rawText.trim();
  if (!text) return [];

  const lower = text.toLowerCase();
  const numMatch = text.match(/\b(\d+)\b/);

  const negativeFocus = lower.includes('upload') || lower.includes('file')
    ? 'unsupported file extension or corrupted payload'
    : lower.includes('login') || lower.includes('password') || lower.includes('auth')
      ? 'unauthorized role or invalid credentials'
      : 'missing mandatory fields or malformed input';

  const boundaryFocus = numMatch
    ? `exact limit N=${numMatch[1]} and N+1 overflow`
    : 'zero/empty input and maximum payload threshold (pending clarification)';

  return [
    {
      testId: `${reqId}-TC01`,
      reqId,
      type: 'POSITIVE',
      title: 'Verify standard end-to-end execution with valid inputs',
      expected: `System completes action successfully and persists state per ${reqId}.`
    },
    {
      testId: `${reqId}-TC02`,
      reqId,
      type: 'NEGATIVE',
      title: `Verify error handling on ${negativeFocus}`,
      expected: 'System rejects execution, logs audit trail, and returns clear validation feedback.'
    },
    {
      testId: `${reqId}-TC03`,
      reqId,
      type: 'BOUNDARY',
      title: `Verify boundary behavior at ${boundaryFocus}`,
      expected: 'System accepts valid threshold limit and gracefully blocks out-of-range values.'
    }
  ];
}