import { useCallback, useEffect, useRef, useState } from "react";
import { Link } from "react-router-dom";
import { api } from "../api.js";
import { playHourChime } from "../chime.js";
import { DayIcon } from "../icons.jsx";
import { useSignOut } from "../session.js";
import { addDaysISO, cardStatus, dayTarget, formatDay, formatSpoken, ICONS, liveElapsed, studyShare, todayISO, TONES } from "../time.js";

function fullDay(sheet, weekNumber, day) {
  if (!sheet) return day;
  return sheet.find((item) => item.weekNumber === weekNumber && item.dayIndex === day.dayIndex) || day;
}

const PRINT_TONES = ["violet", "rose", "teal", "violet", "rose", "teal", "violet"];

function slashDate(iso) {
  if (!iso) return "____ / ____ / ________";
  const [year, month, day] = iso.split("-");
  return `${day} / ${month} / ${year}`;
}

function PrintSchedule({ weeks, sheet }) {
  const ordered = [...weeks].sort((a, b) => a.number - b.number);
  const pages = [
    { label: "Weeks 1–2", weeks: ordered.filter((week) => week.number <= 2) },
    { label: "Weeks 3–4", weeks: ordered.filter((week) => week.number >= 3) },
  ];
  return (
    <article className="print-sheet">
      {pages.map((page) => (
        <section className="print-page" key={page.label}>
          <header className="print-banner">
            <div>
              <h1>Weekly Schedule</h1>
              <p>{page.label}</p>
            </div>
            <svg className="print-planet" viewBox="0 0 78 40" aria-hidden="true">
              <ellipse cx="40" cy="20" rx="28" ry="7" fill="none" stroke="#0f9e90" strokeWidth="1.3" />
              <circle cx="40" cy="20" r="9" fill="#6b3fb5" />
              <ellipse cx="40" cy="20" rx="28" ry="7" fill="none" stroke="#c2185b" strokeWidth="1.3" transform="rotate(-16 40 20)" />
            </svg>
          </header>
          <div className="print-rule" aria-hidden="true"><span /><span /><span /></div>
          {page.weeks.map((week) => (
            <section className="print-week" key={week.number}>
              <div className="print-week-head">
                <h2>Week {week.number}</h2>
                <p>
                  From {slashDate(week.startDate)}
                  <span> to {slashDate(week.endDate)}</span>
                  {week.program ? <strong>{`  ·  ${week.program}`}</strong> : null}
                  {week.subject && week.subject.name ? <strong>{`  ·  Parallel ${week.subject.name}`}</strong> : null}
                </p>
              </div>
              <div className="print-days">
                {week.days.map((item) => {
                  const day = fullDay(sheet, week.number, item);
                  const notes = (day.notes || "").trim();
                  const details = Array.isArray(day.details) ? day.details : [];
                  return (
                    <article className={`print-day ${PRINT_TONES[day.dayIndex]}`} key={day.dayIndex}>
                      <h3>{day.dayName}</h3>
                      <div className="print-theme-box">
                        <div className="print-label"><span>Theme</span><i aria-hidden="true" /></div>
                        {day.theme ? <p>{day.theme}{day.category ? ` · ${day.category}` : ""}</p> : null}
                      </div>
                      <div className="print-notes-box">
                        {notes ? <p>{notes}</p> : null}
                        {details.length > 0 && (
                          <ul>
                            {details.map((detail) => (
                              <li key={detail.id} className={detail.done ? "is-done" : ""}>{detail.text}</li>
                            ))}
                          </ul>
                        )}
                      </div>
                    </article>
                  );
                })}
              </div>
            </section>
          ))}
          <p className="print-signoff">One day at a time, one orbit at a time.</p>
        </section>
      ))}
    </article>
  );
}

function weekIsRunning(week) {
  const main = week.days.some((day) => day.running && !day.completed);
  const extra = week.subject && week.subject.days && week.subject.days.some((day) => day.running && !day.completed);
  return main || extra;
}

function DayCard({ day, to, today, now, skew, tone }) {
  const elapsed = liveElapsed(day, now, skew);
  const target = dayTarget(day);
  const state = cardStatus(day, now, skew);
  const isToday = day.date === today;
  return (
    <Link className={`day ${tone}${isToday ? " today" : ""}`} to={to}>
      {isToday && <span className="today-chip">Today</span>}
      <div className="day-head">
        <div className="day-name">
          {day.dayName}
          <span className="day-date">{formatDay(day.date) || "Set a start date"}</span>
          <span className={`day-status ${state.kind}`}>{state.text}</span>
        </div>
        <DayIcon kind={ICONS[day.dayIndex]} />
      </div>
      <div className="box">
        <span className="box-label">Theme</span>
        <p className={day.theme ? "preview" : "preview empty"}>
          {day.theme || "Open to set the theme"}
          {day.category ? <span className="day-category">{day.category}</span> : null}
        </p>
      </div>
      <StudyBar elapsed={elapsed} target={target} />
      {day.detailCount > 0 && (
        <p className="detail-count">{day.detailCount === 1 ? "1 detail" : `${day.detailCount} details`}</p>
      )}
    </Link>
  );
}

function StudyBar({ elapsed, target }) {
  const share = studyShare(elapsed, target);
  return (
    <div className="hours" role="img" aria-label={`${formatSpoken(elapsed)} of ${formatSpoken(target)}`}>
      <span className="hour">
        <span style={{ width: `${share * 100}%` }} />
      </span>
    </div>
  );
}

function mergeWeeks(prev, incoming) {
  if (!prev || prev.length === 0) return incoming;
  return incoming.map((next) => {
    const local = prev.find((week) => week.number === next.number);
    if (!local) return next;
    const active = document.activeElement ? document.activeElement.id : "";
    if (!active.startsWith(`week-${next.number}-`)) return next;
    return {
      ...next,
      program: local.program,
      startDate: local.startDate,
      endDate: local.endDate,
      days: next.days.map((day, index) => ({
        ...day,
        date: local.days[index] ? local.days[index].date : day.date,
      })),
    };
  });
}

export default function Board({ username }) {
  const signOut = useSignOut();
  const [weeks, setWeeks] = useState([]);
  const [skew, setSkew] = useState(0);
  const [now, setNow] = useState(() => Date.now());
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState("");
  const [status, setStatus] = useState("Saved on this computer.");
  const [page, setPage] = useState(() => (localStorage.getItem("orbit-page") === "1" ? 1 : 0));
  const [sheet, setSheet] = useState(null);
  const [printing, setPrinting] = useState(false);
  const [printToken, setPrintToken] = useState(0);
  const [cue, setCue] = useState("");
  const [subjectWeek, setSubjectWeek] = useState(0);
  const [subjectName, setSubjectName] = useState("");
  const [subjectMode, setSubjectMode] = useState("add");
  const [parallelOpen, setParallelOpen] = useState({});
  const chosePage = useRef(localStorage.getItem("orbit-page") != null);
  const programTimers = useRef({});
  const printRequest = useRef(0);
  const chimed = useRef(new Set());
  const primed = useRef(new Set());

  const reloadSilent = useCallback(async () => {
    try {
      const data = await api.board();
      setSkew(data.skew || 0);
      setWeeks((prev) => mergeWeeks(prev, data.weeks));
      setError("");
    } catch {
      /* keep the board that's already on screen */
    }
  }, []);

  useEffect(() => {
    let stop = false;
    let timer;
    async function load() {
      try {
        const data = await api.board();
        if (stop) return;
        setSkew(data.skew || 0);
        setWeeks(data.weeks);
        setError("");
        setLoading(false);
      } catch {
        if (stop) return;
        setLoading(false);
        setError("The planner is starting. If this stays, open Docker Desktop and wait until it is running.");
        timer = setTimeout(load, 2000);
      }
    }
    load();
    return () => {
      stop = true;
      clearTimeout(timer);
    };
  }, []);

  useEffect(() => {
    if (chosePage.current || weeks.length === 0) return;
    const today = todayISO();
    const hit = weeks.find((week) => week.startDate && week.endDate && week.startDate <= today && today <= week.endDate);
    if (hit) setPage(hit.number > 2 ? 1 : 0);
    chosePage.current = true;
  }, [weeks]);

  const anyRunning = weeks.some(weekIsRunning);

  useEffect(() => {
    if (!anyRunning) return undefined;
    const tick = setInterval(() => setNow(Date.now()), 250);
    const poll = setInterval(() => { reloadSilent(); }, 5000);
    return () => {
      clearInterval(tick);
      clearInterval(poll);
    };
  }, [anyRunning, reloadSilent]);

  useEffect(() => {
    if (!anyRunning) return undefined;
    let notice = "";
    for (const week of weeks) {
      const tracks = [
        ...week.days.map((day) => ({
          day,
          key: `${week.number}-${day.dayIndex}`,
          label: day.theme || day.dayName,
        })),
        ...((week.subject && week.subject.days) || []).map((day) => ({
          day,
          key: `subject-${week.number}-${day.dayIndex}`,
          label: day.theme || day.dayName,
        })),
      ];
      for (const track of tracks) {
        const day = track.day;
        if (!day.running || day.completed) continue;
        const key = track.key;
        const left = dayTarget(day) - liveElapsed(day, now, skew);
        if (left > 0.05) {
          primed.current.add(key);
          chimed.current.delete(key);
          continue;
        }
        if (chimed.current.has(key) || !primed.current.has(key)) {
          chimed.current.add(key);
          continue;
        }
        chimed.current.add(key);
        if (!notice) playHourChime();
        notice = `${track.label} · study time is in`;
      }
    }
    if (!notice) return undefined;
    setCue(notice);
    const hide = setTimeout(() => setCue(""), 4000);
    return () => clearTimeout(hide);
  }, [anyRunning, weeks, now, skew]);

  function loadSheet() {
    const ordered = [...weeks].sort((a, b) => a.number - b.number);
    return Promise.all(ordered.flatMap((week) => week.days.map((day) => api.day(week.number, day.dayIndex))));
  }

  useEffect(() => {
    if (loading || weeks.length === 0) return undefined;
    let cancel = false;
    loadSheet().then((days) => {
      if (!cancel) setSheet(days);
    }).catch(() => {});
    return () => {
      cancel = true;
    };
  }, [loading, weeks.length]);

  useEffect(() => {
    if (!printToken) return undefined;
    let second = 0;
    const first = requestAnimationFrame(() => {
      second = requestAnimationFrame(() => window.print());
    });
    function done() {
      setPrinting(false);
      setPrintToken(0);
      setStatus("Saved on this computer.");
    }
    window.addEventListener("afterprint", done);
    return () => {
      cancelAnimationFrame(first);
      cancelAnimationFrame(second);
      window.removeEventListener("afterprint", done);
    };
  }, [printToken]);

  async function printSchedule() {
    if (printing || weeks.length === 0) return;
    const request = printRequest.current + 1;
    printRequest.current = request;
    setPrinting(true);
    setStatus("Preparing the PDF…");
    try {
      const days = await loadSheet();
      if (printRequest.current !== request) return;
      setSheet(days);
      setPrintToken(request);
    } catch (err) {
      if (printRequest.current !== request) return;
      setPrinting(false);
      setStatus(err.message || "Could not prepare the PDF.");
    }
  }

  function selectPage(next) {
    setPage(next);
    localStorage.setItem("orbit-page", String(next));
    chosePage.current = true;
  }

  async function saveWeek(number, body) {
    setStatus("Saving…");
    try {
      const saved = await api.updateWeek(number, body);
      setWeeks((prev) => prev.map((week) => {
        if (week.number !== number) return week;
        const active = document.activeElement ? document.activeElement.id : "";
        if (active === `week-${number}-program`) return { ...saved, program: week.program };
        return saved;
      }));
      setStatus("Saved on this computer.");
    } catch (err) {
      setStatus(err.message || "Could not save.");
    }
  }

  function changeStart(week, value) {
    if (!value) return;
    const endDate = addDaysISO(value, 6);
    setWeeks((prev) => prev.map((item) => (item.number === week.number ? {
      ...item,
      startDate: value,
      endDate,
      days: item.days.map((day) => ({ ...day, date: addDaysISO(value, day.dayIndex) })),
    } : item)));
    saveWeek(week.number, { startDate: value, endDate, program: week.program || "" });
  }

  function changeEnd(week, value) {
    if (!value) return;
    setWeeks((prev) => prev.map((item) => (item.number === week.number ? { ...item, endDate: value } : item)));
    saveWeek(week.number, { startDate: week.startDate, endDate: value, program: week.program || "" });
  }

  function applySavedWeek(saved) {
    setWeeks((prev) => prev.map((item) => {
      if (item.number !== saved.number) return item;
      const active = document.activeElement ? document.activeElement.id : "";
      if (active === `week-${saved.number}-program`) return { ...saved, program: item.program };
      return saved;
    }));
  }

  function openSubject(week, mode) {
    setSubjectWeek(week.number);
    setSubjectMode(mode);
    setSubjectName(mode === "rename" && week.subject ? week.subject.name : "");
  }

  async function submitSubject(event, week) {
    event.preventDefault();
    const name = subjectName.trim();
    if (!name) return;
    setStatus("Saving…");
    try {
      const saved = subjectMode === "rename"
        ? await api.renameSubject(week.number, name)
        : await api.addSubject(week.number, name);
      applySavedWeek(saved);
      setSubjectWeek(0);
      setParallelOpen((prev) => ({ ...prev, [saved.number]: true }));
      setStatus("Saved on this computer.");
    } catch (err) {
      setStatus(err.message || "Could not save that subject.");
    }
  }

  async function removeSubject(week) {
    const name = week.subject && week.subject.name ? week.subject.name : "this subject";
    if (!window.confirm(`Remove ${name} from this week? Hours already studied stay on the ${name} plan.`)) return;
    setStatus("Saving…");
    try {
      const saved = await api.removeSubject(week.number);
      applySavedWeek(saved);
      if (subjectWeek === week.number) setSubjectWeek(0);
      setStatus("Saved on this computer.");
    } catch (err) {
      setStatus(err.message || "Could not remove that subject.");
    }
  }

  function changeProgram(week, value) {
    setWeeks((prev) => prev.map((item) => (item.number === week.number ? { ...item, program: value } : item)));
    clearTimeout(programTimers.current[week.number]);
    programTimers.current[week.number] = setTimeout(() => {
      saveWeek(week.number, {
        startDate: week.startDate,
        endDate: week.endDate,
        program: value,
      });
    }, 450);
  }

  const today = todayISO();

  function toggleParallel(number) {
    setParallelOpen((prev) => ({ ...prev, [number]: !prev[number] }));
  }

  const onPage = [...weeks]
    .sort((a, b) => a.number - b.number)
    .filter((week) => (page === 0 ? week.number <= 2 : week.number >= 3));
  const visible = onPage;

  return (
    <>
      <header className="mast">
        <div className="mast-text">
          <p className="eyebrow">Four weeks · Monday to Sunday</p>
          <h1>Weekly Orbit Planner</h1>
          <p className="sub">Open a day and set how long you want to study. Four hours is the start. The bar fills with the share of that goal you have studied.</p>
        </div>
        <div className="emblem-wrap">
          <Link className="emblem-button" to="/plan" aria-label="Open plan">
            <img className="emblem" src="/logo.png" alt="" />
          </Link>
        </div>
      </header>

      <div className="toolbar">
        <div className="tabs" role="tablist" aria-label="Pages">
          <button type="button" className="tab" role="tab" aria-selected={page === 0} onClick={() => selectPage(0)}>Weeks 1–2</button>
          <button type="button" className="tab" role="tab" aria-selected={page === 1} onClick={() => selectPage(1)}>Weeks 3–4</button>
        </div>
        <button type="button" className="tab print-btn" onClick={printSchedule} disabled={printing || loading || weeks.length === 0}>
          {printing ? "Preparing…" : "Save PDF"}
        </button>
      </div>

      {cue && <p className="hour-cue" role="status">{cue}.</p>}
      {error && <p className="banner" role="alert">{error}</p>}
      {loading && <p className="loading">Opening the orbit…</p>}

      {!loading && visible.length > 0 && (
        <main className="board">
          {visible.map((week) => (
            <section key={week.number} aria-labelledby={`w${week.number}-title`}>
              <div className="week-head">
                <span className="week-pill" id={`w${week.number}-title`}>Week {week.number}</span>
                <div className="range">
                  <label>
                    From
                    <input id={`week-${week.number}-from`} type="date" value={week.startDate || ""} onChange={(event) => changeStart(week, event.target.value)} />
                  </label>
                  <label>
                    to
                    <input id={`week-${week.number}-to`} type="date" value={week.endDate || ""} onChange={(event) => changeEnd(week, event.target.value)} />
                  </label>
                </div>
                {subjectWeek === week.number ? (
                  <form className="subject-form" onSubmit={(event) => submitSubject(event, week)}>
                    <input
                      id={`week-${week.number}-subject`}
                      value={subjectName}
                      maxLength={500}
                      placeholder="Name this row, for example Preparation for interview"
                      aria-label={`Subject for week ${week.number}`}
                      onChange={(event) => setSubjectName(event.target.value)}
                      autoFocus
                    />
                    <button type="submit" className="subject-btn is-set" disabled={!subjectName.trim()}>
                      {subjectMode === "rename" ? "Save" : "Add"}
                    </button>
                    <button type="button" className="subject-btn" onClick={() => setSubjectWeek(0)}>Cancel</button>
                  </form>
                ) : week.subject && week.subject.name ? (
                  <div className="subject-set">
                    <button
                      type="button"
                      className={`subject-btn is-set${parallelOpen[week.number] ? " is-open" : ""}`}
                      aria-expanded={Boolean(parallelOpen[week.number])}
                      aria-label={parallelOpen[week.number] ? `Hide ${week.subject.name}` : `Show ${week.subject.name}`}
                      onClick={() => toggleParallel(week.number)}
                    >
                      {week.subject.name}
                    </button>
                    <button type="button" className="subject-text" onClick={() => openSubject(week, "rename")}>Rename</button>
                    <button type="button" className="subject-text" onClick={() => removeSubject(week)}>Remove</button>
                  </div>
                ) : (
                  <button
                    type="button"
                    className="subject-btn"
                    aria-label={`Add a subject for week ${week.number}`}
                    onClick={() => openSubject(week, "add")}
                  >
                    +
                  </button>
                )}
              </div>
              <label className="program">
                <span>Program</span>
                <input
                  id={`week-${week.number}-program`}
                  value={week.program || ""}
                  maxLength={500}
                  placeholder="Name this week's orbit"
                  onChange={(event) => changeProgram(week, event.target.value)}
                />
              </label>
              <div className="days">
                {week.days.map((day) => (
                  <DayCard
                    key={day.dayIndex}
                    day={day}
                    to={`/day/${week.number}/${day.dayIndex}`}
                    today={today}
                    now={now}
                    skew={skew}
                    tone={TONES[day.dayIndex]}
                  />
                ))}
              </div>
              {week.subject && week.subject.name && parallelOpen[week.number] && (
                <div className="parallel">
                  <p className="parallel-label">
                    <span>{week.subject.name}</span>
                    <em>Each day has its own subject. Open a day to name it. Hours count on that subject in the plan.</em>
                  </p>
                  <div className="days">
                    {(week.subject.days || []).map((day) => (
                      <DayCard
                        key={day.dayIndex}
                        day={day}
                        to={`/subject/${week.number}/${day.dayIndex}`}
                        today={today}
                        now={now}
                        skew={skew}
                        tone="subject-day"
                      />
                    ))}
                  </div>
                </div>
              )}
            </section>
          ))}
        </main>
      )}

      {weeks.length > 0 && <PrintSchedule weeks={weeks} sheet={sheet} />}

      <footer className="foot">
        <span role="status">{status}</span>
        <span className="foot-user">{username}</span>
        <button type="button" className="tab sign-out" onClick={signOut}>Sign out</button>
        <em>One day at a time, one orbit at a time.</em>
      </footer>
    </>
  );
}
