async function request(path, options = {}) {
  const response = await fetch(path, {
    ...options,
    credentials: "include",
    headers: {
      ...(options.body ? { "Content-Type": "application/json" } : {}),
      ...(options.headers || {}),
    },
  });
  const text = await response.text();
  let data = null;
  if (text) {
    try {
      data = JSON.parse(text);
    } catch {
      data = null;
    }
  }
  if (!response.ok) {
    if (response.status === 401 && !options.quietAuth) {
      window.dispatchEvent(new Event("orbit-signed-out"));
    }
    const error = new Error(data && data.error ? data.error : `Request failed (${response.status})`);
    error.status = response.status;
    throw error;
  }
  if (data && typeof data === "object" && data.serverNow) {
    data.skew = Date.parse(data.serverNow) - Date.now();
  }
  return data;
}

export const api = {
  me: () => request("/api/me", { quietAuth: true }),
  register: (username, password) => request("/api/register", { method: "POST", body: JSON.stringify({ username, password }) }),
  login: (username, password) => request("/api/login", { method: "POST", body: JSON.stringify({ username, password }) }),
  logout: () => request("/api/logout", { method: "POST", body: "{}", quietAuth: true }),
  board: () => request("/api/board"),
  achievements: () => request("/api/achievements"),
  history: () => request("/api/history"),
  historyRemaining: (startDate, dayIndex, remainingSeconds) => request(`/api/history/${startDate}/days/${dayIndex}/remaining`, {
    method: "POST",
    body: JSON.stringify({ remainingSeconds }),
  }),
  plans: () => request("/api/plans"),
  addTheme: (theme) => request("/api/plans/themes", { method: "POST", body: JSON.stringify({ theme }) }),
  renameTheme: (from, to) => request("/api/plans/rename", { method: "PUT", body: JSON.stringify({ from, to }) }),
  savePlan: (theme, plan) => request("/api/plans", { method: "PUT", body: JSON.stringify({ theme, plan }) }),
  logStudy: (theme, seconds, category) => request("/api/plans/study", {
    method: "POST",
    body: JSON.stringify({ theme, seconds, category: category || "" }),
  }),
  addCategory: (theme, name) => request("/api/plans/categories", { method: "POST", body: JSON.stringify({ theme, name }) }),
  deleteCategory: (id) => request(`/api/plans/categories/${id}`, { method: "DELETE" }),
  addCheckpoint: (theme, text, date) => request("/api/plans/checkpoints", { method: "POST", body: JSON.stringify({ theme, text, date }) }),
  updateCheckpoint: (id, body) => request(`/api/plans/checkpoints/${id}`, { method: "PUT", body: JSON.stringify(body) }),
  deleteCheckpoint: (id) => request(`/api/plans/checkpoints/${id}`, { method: "DELETE" }),
  updateWeek: (week, body) => request(`/api/weeks/${week}`, { method: "PUT", body: JSON.stringify(body) }),
  addSubject: (week, subject) => request(`/api/weeks/${week}/subject`, { method: "POST", body: JSON.stringify({ subject }) }),
  renameSubject: (week, subject) => request(`/api/weeks/${week}/subject`, { method: "PUT", body: JSON.stringify({ subject }) }),
  removeSubject: (week) => request(`/api/weeks/${week}/subject`, { method: "DELETE" }),
  subjectDay: (week, day) => request(`/api/weeks/${week}/subject/days/${day}`),
  updateSubjectDay: (week, day, body) => request(`/api/weeks/${week}/subject/days/${day}`, { method: "PUT", body: JSON.stringify(body) }),
  subjectTimer: (week, day, action) => request(`/api/weeks/${week}/subject/days/${day}/timer/${action}`, { method: "POST", body: "{}" }),
  subjectElapsed: (week, day, elapsedSeconds) => request(`/api/weeks/${week}/subject/days/${day}/timer/elapsed`, {
    method: "POST",
    body: JSON.stringify({ elapsedSeconds }),
  }),
  subjectGoal: (week, day, targetSeconds) => request(`/api/weeks/${week}/subject/days/${day}/timer/goal`, {
    method: "POST",
    body: JSON.stringify({ targetSeconds }),
  }),
  day: (week, day) => request(`/api/days/${week}/${day}`),
  updateDay: (week, day, body) => request(`/api/days/${week}/${day}`, { method: "PUT", body: JSON.stringify(body) }),
  timer: (week, day, action) => request(`/api/days/${week}/${day}/timer/${action}`, { method: "POST", body: "{}" }),
  elapsed: (week, day, elapsedSeconds) => request(`/api/days/${week}/${day}/timer/elapsed`, {
    method: "POST",
    body: JSON.stringify({ elapsedSeconds }),
  }),
  goal: (week, day, targetSeconds) => request(`/api/days/${week}/${day}/timer/goal`, {
    method: "POST",
    body: JSON.stringify({ targetSeconds }),
  }),
  addDetail: (week, day, text) => request(`/api/days/${week}/${day}/details`, {
    method: "POST",
    body: JSON.stringify({ text }),
  }),
  updateDetail: (id, body) => request(`/api/details/${id}`, { method: "PUT", body: JSON.stringify(body) }),
  deleteDetail: (id) => request(`/api/details/${id}`, { method: "DELETE" }),
};

export function saveHistoryKeepalive(startDate, day, remainingSeconds) {
  fetch(`/api/history/${startDate}/days/${day}/remaining`, {
    method: "POST",
    keepalive: true,
    credentials: "include",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ remainingSeconds }),
  }).catch(() => {});
}

export function saveDayKeepalive(week, day, body) {
  fetch(`/api/days/${week}/${day}`, {
    method: "PUT",
    keepalive: true,
    credentials: "include",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  }).catch(() => {});
}
