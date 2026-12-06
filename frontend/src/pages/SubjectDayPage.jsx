import { useEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { api } from "../api.js";
import { CategorySelect, keepCategory, useThemeCatalog } from "../categories.jsx";
import { playHourChime } from "../chime.js";
import { DAYS, dayTarget, formatClock, formatDay, formatSpoken, formatStudied, liveElapsed, studyShare } from "../time.js";
import { themePath } from "./PlanPage.jsx";
import { useSignOut } from "../session.js";

export default function SubjectDayPage() {
  const params = useParams();
  const signOut = useSignOut();
  const week = Number(params.week);
  const index = Number(params.day);
  const valid = Number.isInteger(week) && week >= 1 && week <= 4
    && Number.isInteger(index) && index >= 0 && index <= 6;

  const [day, setDay] = useState(null);
  const [error, setError] = useState("");
  const [status, setStatus] = useState("Saved on this computer.");
  const [now, setNow] = useState(() => Date.now());
  const [busy, setBusy] = useState(false);
  const [goalDraft, setGoalDraft] = useState(null);
  const [cue, setCue] = useState(false);

  const mounted = useRef(true);
  const finishRef = useRef(false);
  const heardRef = useRef("");
  const goalTimer = useRef(null);
  const goalDraftRef = useRef(null);
  const clockGen = useRef(0);
  const pullRef = useRef(() => {});
  const themes = useThemeCatalog();
  const themesRef = useRef(themes);
  themesRef.current = themes;
  const dayRef = useRef(null);
  const themeDirty = useRef(false);
  const themeTimer = useRef(null);
  const themeVersion = useRef(0);

  function withTheme(saved) {
    if (!themeDirty.current || !dayRef.current) return saved;
    return { ...saved, theme: dayRef.current.theme, category: dayRef.current.category || "" };
  }

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  useEffect(() => {
    clearTimeout(goalTimer.current);
    goalDraftRef.current = null;
    setGoalDraft(null);
    setError("");
    window.scrollTo(0, 0);
    return () => clearTimeout(goalTimer.current);
  }, [week, index]);

  useEffect(() => {
    document.title = valid ? `${DAYS[index]} · Subject` : "Weekly Orbit Planner";
    return () => { document.title = "Weekly Orbit Planner"; };
  }, [valid, index]);

  useEffect(() => {
    if (!valid) return undefined;
    let stop = false;
    let timer;
    async function load() {
      try {
        const data = await api.subjectDay(week, index);
        if (stop) return;
        setDay(data);
        dayRef.current = data;
        setError("");
        setStatus("Saved on this computer.");
      } catch (err) {
        if (stop) return;
        setError(err.message || "This subject day could not be opened.");
        timer = setTimeout(load, 2000);
      }
    }
    setDay(null);
    load();
    return () => {
      stop = true;
      clearTimeout(timer);
    };
  }, [valid, week, index]);

  useEffect(() => {
    if (!day?.running) return undefined;
    const id = setInterval(() => setNow(Date.now()), 250);
    return () => clearInterval(id);
  }, [day?.running]);

  useEffect(() => {
    if (!valid) return undefined;
    const id = setInterval(() => pullRef.current(), 4000);
    return () => clearInterval(id);
  }, [valid, week, index]);

  useEffect(() => {
    if (!day) return undefined;
    function onVisible() {
      if (document.visibilityState !== "visible") return;
      pullRef.current();
    }
    document.addEventListener("visibilitychange", onVisible);
    return () => document.removeEventListener("visibilitychange", onVisible);
  }, [day, week, index]);

  useEffect(() => {
    if (!day?.running || day.completed) {
      finishRef.current = false;
      return undefined;
    }
    const elapsedNow = liveElapsed(day, now, day.skew || 0);
    const primed = `subject-${week}-${index}`;
    if ((dayTarget(day) - elapsedNow) > 0.05) {
      finishRef.current = false;
      heardRef.current = primed;
      return undefined;
    }
    if (finishRef.current) return undefined;
    finishRef.current = true;
    if (heardRef.current === primed) {
      playHourChime();
      setCue(true);
    }
    const hide = setTimeout(() => setCue(false), 4000);
    const gen = clockGen.current;
    api.subjectTimer(week, index, "sync")
      .then((saved) => {
        if (saved.running && !saved.completed) finishRef.current = false;
        if (!mounted.current || gen !== clockGen.current) return;
        const next = withTheme(saved);
        setDay(next);
        dayRef.current = next;
      })
      .catch(() => { finishRef.current = false; });
    return () => clearTimeout(hide);
  }, [day, now, week, index]);

  function acceptClock(gen, saved) {
    if (gen !== clockGen.current) return;
    clockGen.current += 1;
    const next = withTheme(saved);
    setDay(next);
    dayRef.current = next;
    setStatus("Saved on this computer.");
  }

  function patchSubject(partial) {
    themeDirty.current = true;
    const version = ++themeVersion.current;
    setDay((prev) => {
      if (!prev) return prev;
      const next = { ...prev, ...partial };
      dayRef.current = next;
      return next;
    });
    setStatus("Saving…");
    clearTimeout(themeTimer.current);
    const requestedWeek = week;
    const requestedIndex = index;
    themeTimer.current = setTimeout(async () => {
      const current = dayRef.current;
      try {
        const saved = await api.updateSubjectDay(requestedWeek, requestedIndex, {
          theme: current.theme ?? "",
          category: current.category ?? "",
        });
        if (version !== themeVersion.current) return;
        themeDirty.current = false;
        if (!mounted.current) return;
        setDay(saved);
        dayRef.current = saved;
        setStatus("Saved on this computer.");
      } catch (err) {
        if (!mounted.current || version !== themeVersion.current) return;
        setStatus(err.message || "Could not save.");
      }
    }, 450);
  }

  useEffect(() => {
    if (themes == null || !dayRef.current) return;
    const current = dayRef.current;
    const fit = keepCategory(themes, current.theme, current.category);
    if (fit === (current.category || "")) return;
    patchSubject({ category: fit });
  }, [themes, day?.theme]);

  async function runTimer(action) {
    const gen = ++clockGen.current;
    setBusy(true);
    setError("");
    try {
      const saved = await api.subjectTimer(week, index, action);
      if (!mounted.current) return;
      acceptClock(gen, saved);
    } catch (err) {
      if (!mounted.current) return;
      setError(err.message || "The timer could not be updated.");
    } finally {
      if (mounted.current) setBusy(false);
    }
  }

  async function bump(delta) {
    if (!day) return;
    const target = dayTarget(day);
    const elapsed = liveElapsed(day, Date.now(), day.skew || 0);
    const seconds = Math.max(0, Math.min(target, elapsed + delta));
    const gen = ++clockGen.current;
    setBusy(true);
    setError("");
    try {
      const saved = await api.subjectElapsed(week, index, seconds);
      if (!mounted.current) return;
      acceptClock(gen, saved);
    } catch (err) {
      if (!mounted.current) return;
      setError(err.message || "The time could not be changed.");
    } finally {
      if (mounted.current) setBusy(false);
    }
  }

  function goalSeconds(draft, fallback) {
    const source = draft || {
      hours: String(Math.floor(fallback / 3600)),
      minutes: String(Math.floor((fallback % 3600) / 60)),
    };
    let wholeHours = Math.max(0, Math.floor(Number(source.hours) || 0));
    let wholeMinutes = Math.max(0, Math.min(59, Math.floor(Number(source.minutes) || 0)));
    if (wholeHours >= 24) {
      wholeHours = 24;
      wholeMinutes = 0;
    }
    return wholeHours * 3600 + wholeMinutes * 60;
  }

  function commitGoal(draft, reportShort) {
    const current = dayRef.current;
    if (!current) return;
    const seconds = goalSeconds(draft, dayTarget(current));
    if (seconds < 15 * 60) {
      if (reportShort) setError("The study goal needs at least 15 minutes.");
      return;
    }
    if (Math.abs(seconds - dayTarget(current)) < 0.5) {
      setError("");
      return;
    }
    const gen = ++clockGen.current;
    setError("");
    setDay((prev) => {
      if (!prev) return prev;
      const studied = Math.min(Number(prev.elapsedSeconds) || 0, seconds);
      const next = {
        ...prev,
        targetSeconds: seconds,
        elapsedSeconds: studied,
        completed: studied >= seconds,
        running: studied >= seconds ? false : prev.running,
      };
      dayRef.current = next;
      return next;
    });
    api.subjectGoal(week, index, seconds)
      .then((saved) => {
        if (!mounted.current) return;
        acceptClock(gen, saved);
        setGoalDraft((pending) => {
          if (!pending) return null;
          return Math.abs(goalSeconds(pending, seconds) - seconds) < 0.5 ? null : pending;
        });
      })
      .catch((err) => {
        if (!mounted.current || gen !== clockGen.current) return;
        setGoalDraft(null);
        goalDraftRef.current = null;
        setError(err.message || "The study goal could not be changed.");
        pullRef.current();
      });
  }

  function queueGoal(draft) {
    goalDraftRef.current = draft;
    clearTimeout(goalTimer.current);
    goalTimer.current = setTimeout(() => commitGoal(draft, false), 400);
  }

  function applyGoal(event) {
    if (event && event.preventDefault) event.preventDefault();
    clearTimeout(goalTimer.current);
    commitGoal(goalDraftRef.current, true);
  }

  function resetTimer() {
    const name = day && day.theme && day.theme.trim() ? day.theme.trim() : "this subject";
    if (!window.confirm(`Reset the countdown on this day? The timer stops. Minutes already studied stay on ${name} in the plan.`)) return;
    runTimer("reset");
  }

  goalDraftRef.current = goalDraft;
  pullRef.current = () => {
    const gen = clockGen.current;
    api.subjectTimer(week, index, "sync")
      .then((saved) => {
        if (!mounted.current || gen !== clockGen.current) return;
        const next = withTheme(saved);
        setDay(next);
        dayRef.current = next;
      })
      .catch(() => {});
  };

  if (!valid) {
    return (
      <>
        <p className="banner">That day is not on this planner.</p>
        <Link className="back" to="/">Back to the board</Link>
      </>
    );
  }

  if (!day) {
    return (
      <>
        <div className="day-top">
          <Link className="back" to="/">← Board</Link>
        </div>
        {error ? <p className="banner" role="alert">{error}</p> : <p className="loading">Opening this subject…</p>}
      </>
    );
  }

  const savedTarget = dayTarget(day);
  const chosenTarget = goalSeconds(goalDraft, savedTarget);
  const target = chosenTarget >= 15 * 60 ? chosenTarget : savedTarget;
  const elapsed = liveElapsed({ ...day, targetSeconds: target }, now, day.skew || 0);
  const kept = Math.max(0, Number(day.keptSeconds) || 0);
  const remaining = Math.max(0, target - elapsed);
  const share = studyShare(elapsed, target);
  const goalHours = goalDraft ? goalDraft.hours : String(Math.floor(savedTarget / 3600));
  const goalMinutes = goalDraft ? goalDraft.minutes : String(Math.floor((savedTarget % 3600) / 60));
  const subject = (day.theme || "").trim() || "this subject";

  return (
    <div className="page-day subject-day-page">
      <div className="day-top">
        <Link className="back" to="/">← Board</Link>
        <button type="button" className="tab sign-out" onClick={signOut}>Sign out</button>
        <Link className="emblem-button" to="/plan" aria-label="Open plan">
          <img className="mark" src="/logo.png" alt="" />
        </Link>
      </div>
      <p className="eyebrow">Week {week} · Parallel subject</p>
      <h1>{day.dayName}</h1>
      <p className="sub">{formatDay(day.date)}{(day.theme || "").trim() ? ` · ${(day.theme || "").trim()}` : ""}</p>

      {day.completed && (
        <div className="complete-banner">
          <div>
            <strong>{subject} is in for this day</strong>
            <p>This study goal counts on the {subject} plan.</p>
          </div>
        </div>
      )}

      {cue && <p className="hour-cue" role="status">Study time is in.</p>}
      <div className="day-grid">
        <section className="panel timer-panel">
          <p className="box-label">Countdown</p>
          <div
            className={`ring${day.running ? " is-run" : ""}${day.completed ? " is-done" : ""}`}
            style={{ "--p": share * 100 }}
            role="timer"
            aria-label={day.completed ? `${subject} complete` : `${formatClock(remaining)} remaining`}
          >
            <div className="ring-hole">
              <div className="clock">{day.completed ? "00:00:00" : formatClock(remaining)}</div>
              <div className="clock-sub">{day.completed ? "Complete" : "Remaining"}</div>
            </div>
          </div>
          <p className="worked">{formatStudied(elapsed)} studied of {formatStudied(target)}</p>
          <div className="study-meter" role="img" aria-label={`${formatStudied(elapsed)} of ${formatStudied(target)}`}>
            <span style={{ width: `${share * 100}%` }} />
          </div>
          {kept > 0 && (
            <p className="hint">{formatSpoken(kept)} from an earlier countdown on this day stay with {subject}.</p>
          )}
          <div className="actions">
            {day.running ? (
              <button type="button" className="btn" onClick={() => runTimer("pause")} disabled={busy}>Pause</button>
            ) : (
              <button type="button" className="btn primary" onClick={() => runTimer("start")} disabled={busy || day.completed}>
                {elapsed > 0 && !day.completed ? "Resume" : "Start"}
              </button>
            )}
            <button type="button" className="btn" onClick={() => bump(15 * 60)} disabled={busy || day.completed}>+15 min</button>
            <button type="button" className="btn" onClick={() => bump(-15 * 60)} disabled={busy || elapsed < 1}>−15 min</button>
            {!day.completed && (
              <button type="button" className="btn" onClick={resetTimer} disabled={busy}>Reset</button>
            )}
            {!day.completed && (
              <button type="button" className="btn" onClick={() => runTimer("pause")} disabled={busy || !day.running}>Stop</button>
            )}
          </div>
          {error && <p className="banner" role="alert">{error}</p>}
          <p className="hint">A new day starts at 3 hours. Change the goal below if this day needs a different length. The minutes count on this day's subject in the plan.</p>
          <form
            className="adjust-row time-set"
            onSubmit={applyGoal}
            onBlur={(event) => {
              if (event.currentTarget.contains(event.relatedTarget)) return;
              applyGoal();
            }}
          >
            <p className="box-label">Study goal</p>
            <label>
              Hours
              <input
                type="number"
                min="0"
                max="24"
                value={goalHours}
                onChange={(event) => {
                  const next = { hours: event.target.value, minutes: goalMinutes };
                  setGoalDraft(next);
                  queueGoal(next);
                }}
              />
            </label>
            <label>
              Minutes
              <input
                type="number"
                min="0"
                max="59"
                value={goalMinutes}
                onChange={(event) => {
                  const next = { hours: goalHours, minutes: event.target.value };
                  setGoalDraft(next);
                  queueGoal(next);
                }}
              />
            </label>
            <button type="submit" className="btn" disabled={busy}>Set</button>
          </form>
        </section>

        <div className="stack">
          <section className="box theme-box">
            <label className="box-label" htmlFor="theme">Subject</label>
            <textarea
              id="theme"
              rows={2}
              maxLength={4000}
              placeholder="Today's subject, for example Coding"
              value={day.theme || ""}
              onChange={(event) => {
                const theme = event.target.value;
                patchSubject({ theme, category: keepCategory(themesRef.current, theme, day.category) });
              }}
            />
            <CategorySelect
              theme={day.theme}
              category={day.category}
              themes={themes}
              onChange={(category) => patchSubject({ category })}
            />
            <p className="hint">Each day in this row can have its own subject. The hours count on that subject in the plan.</p>
            {(day.theme || "").trim() && (
              <Link className="back" to={themePath((day.theme || "").trim())}>Open the {(day.theme || "").trim()} plan</Link>
            )}
          </section>
        </div>
      </div>

      <footer className="foot">
        <span role="status">{status}</span>
        <em>One day at a time, one orbit at a time.</em>
      </footer>
    </div>
  );
}
