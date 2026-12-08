import { useEffect, useRef, useState } from "react";
import { Link, useParams } from "react-router-dom";
import { api, saveHistoryKeepalive } from "../api.js";
import { playHourChime } from "../chime.js";
import { useSignOut } from "../session.js";
import { formatClock, formatDay, formatSpoken } from "../time.js";

function leftNow(anchor, fallback) {
  if (!anchor) return fallback;
  return anchor.remaining - (Date.now() - anchor.at) / 1000;
}

export default function HistoryClockPage() {
  const params = useParams();
  const startDate = params.startDate || "";
  const dayIndex = Number(params.day);
  const valid = /^\d{4}-\d{2}-\d{2}$/.test(startDate) && Number.isInteger(dayIndex) && dayIndex >= 0 && dayIndex <= 6;
  const signOut = useSignOut();

  const [day, setDay] = useState(null);
  const [remaining, setRemaining] = useState(0);
  const [full, setFull] = useState(0);
  const [running, setRunning] = useState(false);
  const [error, setError] = useState("");
  const [missing, setMissing] = useState(false);
  const [done, setDone] = useState(false);
  const [closing, setClosing] = useState(false);

  const remainingRef = useRef(0);
  const runningRef = useRef(false);
  const anchorRef = useRef(null);
  const doneRef = useRef(false);
  const heardRef = useRef(false);
  const finishingRef = useRef(false);
  const chainRef = useRef(Promise.resolve());
  const persistRef = useRef(() => Promise.resolve());
  const completeRef = useRef(() => {});
  const mounted = useRef(true);

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  useEffect(() => {
    document.title = day ? `${day.dayName} · Orbit` : "Weekly Orbit Planner";
    return () => { document.title = "Weekly Orbit Planner"; };
  }, [day]);

  useEffect(() => {
    if (!valid) return undefined;
    let stop = false;
    api.history().then((list) => {
      if (stop) return;
      const week = (list || []).find((item) => item.startDate === startDate);
      const found = week && (week.days || []).find((item) => item.dayIndex === dayIndex);
      if (!found) {
        setMissing(true);
        return;
      }
      const left = Number(found.remainingSeconds) || 0;
      const open = found.completed || left <= 30 ? 0 : left;
      setDay({ ...found, weekNumber: week.weekNumber });
      setFull(open);
      setRemaining(open);
      remainingRef.current = open;
      const finished = open <= 0;
      setDone(finished);
      doneRef.current = finished;
    }).catch((err) => {
      if (!stop) setError(err.message || "This countdown could not be opened.");
    });
    return () => { stop = true; };
  }, [valid, startDate, dayIndex]);

  function markDone() {
    doneRef.current = true;
    runningRef.current = false;
    anchorRef.current = null;
    remainingRef.current = 0;
    if (!mounted.current) return;
    setDone(true);
    setRunning(false);
    setRemaining(0);
  }

  function persist(seconds, force) {
    if (!valid || (doneRef.current && !force)) return Promise.resolve();
    const left = Math.max(0, Number(seconds) || 0);
    const job = chainRef.current.then(async () => {
      const saved = await api.historyRemaining(startDate, dayIndex, left);
      if (saved && saved.completed) {
        markDone();
      }
      return saved;
    }).catch((err) => {
      if (mounted.current) setError(err.message || "The countdown could not be saved.");
    });
    chainRef.current = job.then(() => {}, () => {});
    return job;
  }

  persistRef.current = persist;

  function complete() {
    if (doneRef.current || finishingRef.current) return;
    finishingRef.current = true;
    runningRef.current = false;
    anchorRef.current = null;
    remainingRef.current = 0;
    setRunning(false);
    setRemaining(0);
    setClosing(true);
    if (!heardRef.current) {
      heardRef.current = true;
      playHourChime();
    }
    persistRef.current(0, true).finally(() => {
      finishingRef.current = false;
      if (mounted.current && !doneRef.current) setClosing(false);
    });
  }

  completeRef.current = complete;

  useEffect(() => {
    if (!running) return undefined;
    const id = setInterval(() => {
      const left = leftNow(anchorRef.current, remainingRef.current);
      if (left <= 0.05) {
        completeRef.current();
        return;
      }
      remainingRef.current = left;
      setRemaining(left);
    }, 250);
    return () => clearInterval(id);
  }, [running]);

  useEffect(() => {
    if (!running) return undefined;
    const id = setInterval(() => {
      persistRef.current(Math.max(0, leftNow(anchorRef.current, remainingRef.current)));
    }, 5000);
    return () => clearInterval(id);
  }, [running]);

  useEffect(() => {
    return () => {
      if (!runningRef.current || doneRef.current) return;
      const left = Math.max(0, leftNow(anchorRef.current, remainingRef.current));
      saveHistoryKeepalive(startDate, dayIndex, left);
    };
  }, [startDate, dayIndex]);

  useEffect(() => {
    function leave() {
      if (!runningRef.current || doneRef.current) return;
      const left = Math.max(0, leftNow(anchorRef.current, remainingRef.current));
      saveHistoryKeepalive(startDate, dayIndex, left);
    }
    function onHide() {
      if (document.visibilityState === "hidden") leave();
    }
    window.addEventListener("pagehide", leave);
    document.addEventListener("visibilitychange", onHide);
    return () => {
      window.removeEventListener("pagehide", leave);
      document.removeEventListener("visibilitychange", onHide);
    };
  }, [startDate, dayIndex]);

  function start() {
    if (doneRef.current || remainingRef.current <= 0.05) return;
    anchorRef.current = { remaining: remainingRef.current, at: Date.now() };
    runningRef.current = true;
    setRunning(true);
    setError("");
  }

  function pause() {
    const left = Math.max(0, leftNow(anchorRef.current, remainingRef.current));
    anchorRef.current = null;
    runningRef.current = false;
    remainingRef.current = left;
    setRemaining(left);
    setRunning(false);
    if (left <= 0.05) {
      complete();
      return;
    }
    persist(left);
  }

  if (!valid) {
    return (
      <main className="archive">
        <p className="banner" role="alert">That countdown is not in history.</p>
        <p className="plan-back"><Link to="/history">← History</Link></p>
      </main>
    );
  }

  if (!day) {
    return (
      <main className="archive">
        <div className="day-top">
          <Link className="back" to="/history">← History</Link>
        </div>
        {error || missing ? <p className="banner" role="alert">{error || "That day is not in history."}</p> : <p className="loading">Opening the countdown…</p>}
      </main>
    );
  }

  const share = full > 0 ? Math.max(0, Math.min(1, (full - remaining) / full)) : 1;
  const resumed = full - remaining > 1;

  return (
    <div className="page-day">
      <div className="day-top">
        <Link className="back" to="/history">← History</Link>
        <button type="button" className="tab sign-out" onClick={signOut}>Sign out</button>
      </div>
      <p className="eyebrow">Week {day.weekNumber} · Leftover time</p>
      <h1>{day.dayName}</h1>
      <p className="sub">
        {formatDay(day.date)}
        {day.theme ? ` · ${day.theme}` : ""}
        {day.category ? ` · ${day.category}` : ""}
      </p>

      {done && (
        <div className="complete-banner">
          <div>
            <strong>This leftover time is in</strong>
            <p>The countdown reached the end. This day is finished.</p>
          </div>
        </div>
      )}

      <div className="day-grid">
        <section className="panel timer-panel">
          <p className="box-label">Countdown</p>
          <div
            className={`ring${running ? " is-run" : ""}${done ? " is-done" : ""}`}
            style={{ "--p": share * 100 }}
            role="timer"
            aria-label={done ? "Countdown complete" : `${formatClock(remaining)} remaining`}
          >
            <div className="ring-hole">
              <div className="clock">{done ? "00:00:00" : formatClock(remaining)}</div>
              <div className="clock-sub">{done ? "Complete" : "Remaining"}</div>
            </div>
          </div>
          {full > 0 && (
            <p className="worked">{formatSpoken(Math.max(0, full - remaining))} counted of {formatSpoken(full)} left</p>
          )}
          {!done && (
            <div className="actions">
              {running ? (
                <button type="button" className="btn" onClick={pause}>Pause</button>
              ) : (
                <button
                  type="button"
                  className="btn primary"
                  onClick={remaining <= 0.05 ? complete : start}
                  disabled={closing}
                >
                  {closing ? "Saving…" : remaining <= 0.05 ? "Save" : resumed ? "Resume" : "Start"}
                </button>
              )}
            </div>
          )}
          {error && <p className="banner" role="alert">{error}</p>}
          <p className="hint">This countdown is the time still left on that day. It keeps counting while this page is open. Pause keeps whatever is still left.</p>
        </section>

        {(day.notes || (day.details || []).length > 0) && (
          <section className="panel">
            {day.notes && <p className="history-note">{day.notes}</p>}
            {(day.details || []).length > 0 && (
              <ul className="history-details">
                {day.details.map((detail, index) => (
                  <li key={`${day.dayIndex}-${index}`} className={detail.done ? "is-done" : ""}>
                    <span>{detail.text}</span>
                    {detail.done && <span className="done-mark">Completed</span>}
                  </li>
                ))}
              </ul>
            )}
          </section>
        )}
      </div>
    </div>
  );
}
