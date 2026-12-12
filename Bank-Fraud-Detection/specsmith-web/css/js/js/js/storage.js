const STORAGE_KEY = 'specsmith_web_history_v1';

export function loadHistory() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    return raw ? JSON.parse(raw) : [];
  } catch {
    return [];
  }
}

export function saveSnapshot(entry) {
  const history = loadHistory();
  const updated = [
    { ...entry, savedAt: new Date().toLocaleString() },
    ...history.filter((item) => item.reqId !== entry.reqId || item.rawText !== entry.rawText)
  ].slice(0, 20);
  localStorage.setItem(STORAGE_KEY, JSON.stringify(updated));
  return updated;
}

export function clearHistory() {
  localStorage.removeItem(STORAGE_KEY);
  return [];
}