import { evaluateRequirement, buildHighlightedHTML } from './rules.js';
import { generateTestScenarios } from './generator.js';
import { loadHistory, saveSnapshot, clearHistory } from './storage.js';
import { exportAsMarkdown, exportAsCSV } from './export.js';

const SAMPLES = {
  vague: 'The portal should allow document upload quickly with appropriate size limits, etc.',
  clear: 'Admin must lock a customer account after 3 failed login attempts and display an unauthorized error message.'
};

const state = {
  analysis: { reqId: 'REQ-101', rawText: '', clarityScore: 0, flags: [] },
  scenarios: [],
  checkedQuestions: new Set(),
  filterType: 'ALL',
  sortAsc: true
};

// DOM Elements
const reqIdInput = document.getElementById('req-id-input');
const reqTextarea = document.getElementById('req-textarea');
const validationMsg = document.getElementById('validation-msg');
const previewEl = document.getElementById('highlighted-preview');
const gaugeEl = document.getElementById('clarity-gauge');
const gaugeScoreEl = document.getElementById('gauge-score');
const gaugeVerdictEl = document.getElementById('gauge-verdict');
const ruleTagsEl = document.getElementById('rule-summary-tags');
const questionsListEl = document.getElementById('questions-list');
const questionsProgressEl = document.getElementById('questions-progress');
const testsTbodyEl = document.getElementById('tests-tbody');
const filterSelect = document.getElementById('filter-type');
const sortBtn = document.getElementById('btn-sort-tests');
const historyDialog = document.getElementById('history-dialog');
const historyListEl = document.getElementById('history-list');
const historyCountEl = document.getElementById('history-count');

function debounce(fn, delay = 150) {
  let timer;
  return (...args) => {
    clearTimeout(timer);
    timer = setTimeout(() => fn(...args), delay);
  };
}

function runAnalysis() {
  const reqId = reqIdInput.value.trim() || 'REQ-101';
  const rawText = reqTextarea.value;
  state.analysis = evaluateRequirement(reqId, rawText);
  state.scenarios = generateTestScenarios(reqId, rawText);
  state.checkedQuestions.clear();
  renderAll();
}

function renderAll() {
  renderHighlighterAndGauge();
  renderQuestions();
  renderTestsTable();
}

function renderHighlighterAndGauge() {
  const { rawText, clarityScore, flags } = state.analysis;
  previewEl.innerHTML = buildHighlightedHTML(rawText);

  gaugeScoreEl.textContent = clarityScore;
  gaugeEl.setAttribute('aria-label', `Clarity score ${clarityScore} out of 100`);

  const deg = Math.round((clarityScore / 100) * 360);
  const color = clarityScore >= 80 ? '#16a34a' : clarityScore >= 50 ? '#ea580c' : '#dc2626';
  gaugeEl.style.setProperty('--gauge-deg', `${deg}deg`);
  gaugeEl.style.setProperty('--gauge-color', rawText.trim() ? color : 'var(--border)');

  if (!rawText.trim()) {
    gaugeVerdictEl.textContent = 'Awaiting requirement text.';
  } else if (clarityScore >= 80) {
    gaugeVerdictEl.textContent = 'Ready for development and QA sign-off.';
  } else if (clarityScore >= 50) {
    gaugeVerdictEl.textContent = 'Moderate ambiguity — confirm bounds before sprint commitment.';
  } else {
    gaugeVerdictEl.textContent = 'High ambiguity — send clarification checklist to client first.';
  }

  ruleTagsEl.innerHTML = flags
    .map((f) => `<li class="badge badge-${f.severity === 'HIGH' ? 'high' : f.severity === 'MEDIUM' ? 'med' : 'low'}">${f.ruleName}</li>`)
    .join('');
}

function renderQuestions() {
  const { flags } = state.analysis;
  questionsProgressEl.textContent = `${state.checkedQuestions.size} / ${flags.length} Resolved`;

  if (flags.length === 0) {
    questionsListEl.innerHTML = '<li class="empty-state">No ambiguities flagged. Requirement is clear.</li>';
    return;
  }

  questionsListEl.innerHTML = flags
    .map((f, idx) => {
      const checked = state.checkedQuestions.has(idx);
      return `
        <li class="check-item ${checked ? 'resolved' : ''}">
          <input type="checkbox" id="q-chk-${idx}" data-idx="${idx}" ${checked ? 'checked' : ''} />
          <label for="q-chk-${idx}">
            <span class="q-meta">[${f.severity}] ${f.ruleName}</span>
            <span class="q-text">${f.question}</span>
          </label>
        </li>`;
    })
    .join('');
}

function renderTestsTable() {
  let list = [...state.scenarios];
  if (state.filterType !== 'ALL') {
    list = list.filter((s) => s.type === state.filterType);
  }
  list.sort((a, b) =>
    state.sortAsc ? a.testId.localeCompare(b.testId) : b.testId.localeCompare(a.testId)
  );

  if (list.length === 0) {
    testsTbodyEl.innerHTML = '<tr><td colspan="4" class="empty-state">No matching test scenarios.</td></tr>';
    return;
  }

  testsTbodyEl.innerHTML = list
    .map(
      (s) => `
      <tr>
        <td><strong>${s.testId}</strong></td>
        <td><span class="type-pill type-${s.type}">${s.type}</span></td>
        <td>${s.title}</td>
        <td>${s.expected}</td>
      </tr>`
    )
    .join('');
}

function renderHistoryDialog() {
  const items = loadHistory();
  historyCountEl.textContent = items.length;

  if (items.length === 0) {
    historyListEl.innerHTML = '<p class="empty-state">No saved snapshots yet.</p>';
    return;
  }

  historyListEl.innerHTML = items
    .map(
      (item, idx) => `
      <div class="history-entry">
        <div>
          <strong>${item.reqId}</strong> (Score: ${item.clarityScore}/100) — <small>${item.savedAt}</small>
          <div style="font-size:0.84rem;margin-top:0.2rem;">${item.rawText}</div>
        </div>
        <button type="button" class="btn btn-sm btn-primary" data-load-idx="${idx}">Load</button>
      </div>`
    )
    .join('');
}

// Event Listeners
reqTextarea.addEventListener('input', debounce(runAnalysis, 120));
reqIdInput.addEventListener('input', debounce(runAnalysis, 150));

document.querySelectorAll('[data-sample]').forEach((btn) => {
  btn.addEventListener('click', () => {
    reqTextarea.value = SAMPLES[btn.dataset.sample];
    validationMsg.textContent = '';
    runAnalysis();
  });
});

document.getElementById('btn-clear').addEventListener('click', () => {
  reqTextarea.value = '';
  validationMsg.textContent = '';
  runAnalysis();
});

document.getElementById('req-form').addEventListener('submit', (e) => {
  e.preventDefault();
  if (!reqTextarea.value.trim()) {
    validationMsg.textContent = 'Please enter a business requirement before saving.';
    reqTextarea.focus();
    return;
  }
  validationMsg.textContent = '';
  saveSnapshot(state.analysis);
  renderHistoryDialog();
});

questionsListEl.addEventListener('change', (e) => {
  if (e.target.matches('input[type="checkbox"]')) {
    const idx = Number(e.target.dataset.idx);
    if (e.target.checked) state.checkedQuestions.add(idx);
    else state.checkedQuestions.delete(idx);
    renderQuestions();
  }
});

filterSelect.addEventListener('change', (e) => {
  state.filterType = e.target.value;
  renderTestsTable();
});

sortBtn.addEventListener('click', () => {
  state.sortAsc = !state.sortAsc;
  sortBtn.textContent = `Sort: ID ${state.sortAsc ? '↑' : '↓'}`;
  renderTestsTable();
});

// Exports & Theme
document.getElementById('btn-export-md').addEventListener('click', () => {
  if (!state.analysis.rawText) return;
  exportAsMarkdown(state.analysis, state.scenarios, state.checkedQuestions);
});

document.getElementById('btn-export-csv').addEventListener('click', () => {
  if (!state.scenarios.length) return;
  exportAsCSV(state.scenarios);
});

document.getElementById('btn-print').addEventListener('click', () => window.print());

document.getElementById('btn-theme').addEventListener('click', () => {
  const root = document.documentElement;
  const next = root.dataset.theme === 'dark' ? 'light' : 'dark';
  root.dataset.theme = next;
  document.getElementById('theme-icon').textContent = next === 'dark' ? '☀️' : '🌙';
});

// History Modal
document.getElementById('btn-history').addEventListener('click', () => {
  renderHistoryDialog();
  historyDialog.showModal();
});

document.getElementById('btn-close-dialog').addEventListener('click', () => historyDialog.close());

historyListEl.addEventListener('click', (e) => {
  if (e.target.matches('[data-load-idx]')) {
    const item = loadHistory()[Number(e.target.dataset.loadIdx)];
    if (item) {
      reqIdInput.value = item.reqId;
      reqTextarea.value = item.rawText;
      runAnalysis();
      historyDialog.close();
    }
  }
});

document.getElementById('btn-clear-history').addEventListener('click', () => {
  clearHistory();
  renderHistoryDialog();
});

// Boot with initial sample
reqTextarea.value = SAMPLES.vague;
renderHistoryDialog();
runAnalysis();