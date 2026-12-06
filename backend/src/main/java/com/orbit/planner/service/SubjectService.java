package com.orbit.planner.service;

import com.orbit.planner.ClockMath;
import com.orbit.planner.api.ApiTypes.BoardDay;
import com.orbit.planner.api.ApiTypes.SubjectDayView;
import com.orbit.planner.api.ApiTypes.WeekSubjectView;
import com.orbit.planner.model.PlannerUser;
import com.orbit.planner.model.SubjectDay;
import com.orbit.planner.model.ThemePlan;
import com.orbit.planner.model.WeekEntry;
import com.orbit.planner.model.WeekSubject;
import com.orbit.planner.repo.SubjectDayRepository;
import com.orbit.planner.repo.ThemePlanRepository;
import com.orbit.planner.repo.WeekRepository;
import com.orbit.planner.repo.WeekSubjectRepository;
import com.orbit.planner.web.CurrentAccount;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class SubjectService {
    private static final String[] NAMES = {
            "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"
    };

    private final WeekSubjectRepository subjects;
    private final SubjectDayRepository days;
    private final WeekRepository weeks;
    private final ThemePlanRepository plans;
    private final CategoryService categories;
    private final CurrentAccount accounts;

    public SubjectService(WeekSubjectRepository subjects, SubjectDayRepository days, WeekRepository weeks,
                          ThemePlanRepository plans, CategoryService categories, CurrentAccount accounts) {
        this.subjects = subjects;
        this.days = days;
        this.weeks = weeks;
        this.plans = plans;
        this.categories = categories;
        this.accounts = accounts;
    }

    public WeekSubjectView view(Long userId, int weekNumber, LocalDate start) {
        WeekSubject subject = subjects.findByUserIdAndWeekNumber(userId, weekNumber).orElse(null);
        if (subject == null || clean(subject.getSubject()).isEmpty()) {
            return null;
        }
        List<BoardDay> list = new ArrayList<>();
        for (int dayIndex = 0; dayIndex < 7; dayIndex++) {
            SubjectDay day = ensureDay(userId, weekNumber, dayIndex);
            list.add(new BoardDay(
                    weekNumber,
                    dayIndex,
                    NAMES[dayIndex],
                    start == null ? null : start.plusDays(dayIndex),
                    day.getTheme(),
                    day.getCategory(),
                    day.getTargetSeconds(),
                    day.getElapsedSeconds(),
                    day.isRunning(),
                    day.getRunningSince(),
                    day.isCompleted(),
                    0));
        }
        return new WeekSubjectView(subject.getSubject(), list);
    }

    public String name(Long userId, int weekNumber) {
        return subjects.findByUserIdAndWeekNumber(userId, weekNumber)
                .map(WeekSubject::getSubject)
                .map(this::clean)
                .orElse("");
    }

    public synchronized void add(int weekNumber, String raw) {
        PlannerUser user = accounts.require();
        int week = checkWeek(weekNumber);
        requireWeek(user.getId(), week);
        String label = label(raw);
        if (subjects.findByUserIdAndWeekNumber(user.getId(), week).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This week already has a subject.");
        }
        WeekSubject subject = new WeekSubject();
        subject.setUserId(user.getId());
        subject.setWeekNumber(week);
        subject.setSubject(label);
        subjects.save(subject);
        for (int dayIndex = 0; dayIndex < 7; dayIndex++) {
            SubjectDay day = new SubjectDay();
            day.setUserId(user.getId());
            day.setWeekNumber(week);
            day.setDayIndex(dayIndex);
            day.setTargetSeconds(SubjectDay.DEFAULT_TARGET_SECONDS);
            days.save(day);
        }
    }

    public synchronized void rename(int weekNumber, String raw) {
        PlannerUser user = accounts.require();
        int week = checkWeek(weekNumber);
        WeekSubject subject = subjects.findByUserIdAndWeekNumber(user.getId(), week)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This week has no extra subject."));
        String label = label(raw);
        subject.setSubject(label);
        subjects.save(subject);
    }

    public synchronized void remove(int weekNumber) {
        PlannerUser user = accounts.require();
        int week = checkWeek(weekNumber);
        if (subjects.findByUserIdAndWeekNumber(user.getId(), week).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "This week has no extra subject.");
        }
        archiveSlot(user.getId(), week);
    }

    public synchronized SubjectDayView updateTheme(int weekNumber, int dayIndex, String theme, String category) {
        SubjectDay entry = owned(weekNumber, dayIndex);
        if (theme != null) {
            entry.setTheme(themeText(theme));
        }
        if (category != null || theme != null) {
            String raw = category != null ? category : entry.getCategory();
            entry.setCategory(categories.accepted(entry.getUserId(), entry.getTheme(), raw));
        }
        days.save(entry);
        return toView(requireSubject(entry.getUserId(), entry.getWeekNumber()), entry);
    }

    public SubjectDayView day(int weekNumber, int dayIndex) {
        PlannerUser user = accounts.require();
        return toView(requireSubject(user.getId(), checkWeek(weekNumber)), loadDay(user.getId(), checkWeek(weekNumber), dayIndex));
    }

    public synchronized SubjectDayView start(int weekNumber, int dayIndex) {
        SubjectDay entry = owned(weekNumber, dayIndex);
        if (entry.isCompleted()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "This day is already complete. Reset the timer to count again.");
        }
        applyElapsed(entry);
        double target = entry.getTargetSeconds();
        if (entry.isCompleted() || entry.getElapsedSeconds() >= target) {
            entry.setCompleted(true);
            entry.setElapsedSeconds(Math.min(entry.getElapsedSeconds(), target));
            entry.setRunning(false);
            entry.setRunningSince(null);
            days.save(entry);
            return toView(requireSubject(entry.getUserId(), entry.getWeekNumber()), entry);
        }
        if (!entry.isRunning()) {
            entry.setRunning(true);
            entry.setRunningSince(Instant.now());
        }
        days.save(entry);
        return toView(requireSubject(entry.getUserId(), entry.getWeekNumber()), entry);
    }

    public synchronized SubjectDayView pause(int weekNumber, int dayIndex) {
        SubjectDay entry = owned(weekNumber, dayIndex);
        applyElapsed(entry);
        settle(entry);
        entry.setRunning(false);
        entry.setRunningSince(null);
        days.save(entry);
        return toView(requireSubject(entry.getUserId(), entry.getWeekNumber()), entry);
    }

    public synchronized SubjectDayView reset(int weekNumber, int dayIndex) {
        SubjectDay entry = owned(weekNumber, dayIndex);
        applyElapsed(entry);
        double finished = Math.min(entry.getTargetSeconds(), Math.max(0, entry.getElapsedSeconds()));
        entry.setKeptSeconds(entry.getKeptSeconds() + finished);
        entry.setElapsedSeconds(0);
        entry.setRunning(false);
        entry.setRunningSince(null);
        entry.setCompleted(false);
        days.save(entry);
        return toView(requireSubject(entry.getUserId(), entry.getWeekNumber()), entry);
    }

    public synchronized SubjectDayView sync(int weekNumber, int dayIndex) {
        SubjectDay entry = owned(weekNumber, dayIndex);
        if (entry.isRunning() && entry.getRunningSince() != null && entry.getId() != null) {
            advanceRunning(entry.getId());
            entry = loadDay(entry.getUserId(), entry.getWeekNumber(), entry.getDayIndex());
        }
        return toView(requireSubject(entry.getUserId(), entry.getWeekNumber()), entry);
    }

    public synchronized SubjectDayView setElapsed(int weekNumber, int dayIndex, double seconds) {
        if (Double.isNaN(seconds) || seconds < -0.001) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Studied time cannot be negative.");
        }
        SubjectDay entry = owned(weekNumber, dayIndex);
        double target = entry.getTargetSeconds();
        double clamped = Math.max(0, Math.min(target, seconds));
        boolean done = clamped >= target;
        entry.setElapsedSeconds(done ? target : clamped);
        entry.setCompleted(done);
        if (done) {
            entry.setRunning(false);
            entry.setRunningSince(null);
        } else if (entry.isRunning()) {
            entry.setRunningSince(Instant.now());
        }
        days.save(entry);
        return toView(requireSubject(entry.getUserId(), entry.getWeekNumber()), entry);
    }

    public synchronized SubjectDayView setTarget(int weekNumber, int dayIndex, double seconds) {
        if (Double.isNaN(seconds) || seconds < 15 * 60 - 0.001 || seconds > 24 * 60 * 60 + 0.001) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a study goal from 15 minutes up to 24 hours.");
        }
        SubjectDay entry = owned(weekNumber, dayIndex);
        applyElapsed(entry);
        double target = Math.max(15 * 60, Math.min(24 * 60 * 60, seconds));
        entry.setTargetSeconds(target);
        if (entry.getElapsedSeconds() > target) {
            entry.setElapsedSeconds(target);
        }
        settle(entry);
        days.save(entry);
        return toView(requireSubject(entry.getUserId(), entry.getWeekNumber()), entry);
    }

    public synchronized void tick() {
        List<Long> runningIds = new ArrayList<>();
        for (SubjectDay entry : days.findByRunningTrue()) {
            if (entry.getId() != null) {
                runningIds.add(entry.getId());
            }
        }
        for (Long id : runningIds) {
            advanceRunning(id);
        }
    }

    public void archiveSlot(Long userId, int weekNumber) {
        WeekSubject subject = subjects.findByUserIdAndWeekNumber(userId, weekNumber).orElse(null);
        if (subject == null) {
            days.deleteAll(days.findByUserIdAndWeekNumberOrderByDayIndexAsc(userId, weekNumber));
            days.flush();
            return;
        }
        for (SubjectDay day : days.findByUserIdAndWeekNumberOrderByDayIndexAsc(userId, weekNumber)) {
            applyElapsed(day);
            day.setRunning(false);
            day.setRunningSince(null);
            double credited = ClockMath.credited(day.getElapsedSeconds(), day.getKeptSeconds(), day.getTargetSeconds());
            keepOnPlan(userId, day.getTheme(), credited);
            categories.addLogged(userId, day.getTheme(), day.getCategory(), credited);
        }
        days.deleteAll(days.findByUserIdAndWeekNumberOrderByDayIndexAsc(userId, weekNumber));
        days.flush();
        subjects.delete(subject);
        subjects.flush();
    }

    public void moveSlot(Long userId, int from, int to) {
        WeekSubject subject = subjects.findByUserIdAndWeekNumber(userId, from).orElse(null);
        List<SubjectDay> rows = days.findByUserIdAndWeekNumberOrderByDayIndexAsc(userId, from);
        if (subject == null && rows.isEmpty()) {
            return;
        }
        if (subject != null) {
            subject.setWeekNumber(to);
            subjects.save(subject);
        }
        for (SubjectDay day : rows) {
            day.setWeekNumber(to);
            days.save(day);
        }
        subjects.flush();
        days.flush();
    }

    private SubjectDay owned(int weekNumber, int dayIndex) {
        PlannerUser user = accounts.require();
        int week = checkWeek(weekNumber);
        requireSubject(user.getId(), week);
        return loadDay(user.getId(), week, dayIndex);
    }

    private WeekSubject requireSubject(Long userId, int weekNumber) {
        return subjects.findByUserIdAndWeekNumber(userId, weekNumber)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "This week has no extra subject."));
    }

    private WeekEntry requireWeek(Long userId, int weekNumber) {
        return weeks.findByUserIdAndWeekNumber(userId, weekNumber)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That week is not on the planner yet."));
    }

    private SubjectDay loadDay(Long userId, int weekNumber, int dayIndex) {
        if (dayIndex < 0 || dayIndex > 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Day must be Monday through Sunday");
        }
        return days.findByUserIdAndWeekNumberAndDayIndex(userId, weekNumber, dayIndex)
                .orElseGet(() -> ensureDay(userId, weekNumber, dayIndex));
    }

    private SubjectDay ensureDay(Long userId, int weekNumber, int dayIndex) {
        return days.findByUserIdAndWeekNumberAndDayIndex(userId, weekNumber, dayIndex).orElseGet(() -> {
            SubjectDay created = new SubjectDay();
            created.setUserId(userId);
            created.setWeekNumber(weekNumber);
            created.setDayIndex(dayIndex);
            created.setTargetSeconds(SubjectDay.DEFAULT_TARGET_SECONDS);
            return days.save(created);
        });
    }

    private SubjectDayView toView(WeekSubject subject, SubjectDay entry) {
        WeekEntry week = weeks.findByUserIdAndWeekNumber(entry.getUserId(), entry.getWeekNumber()).orElse(null);
        LocalDate date = week == null || week.getStartDate() == null
                ? null
                : week.getStartDate().plusDays(entry.getDayIndex());
        return new SubjectDayView(
                entry.getWeekNumber(),
                entry.getDayIndex(),
                NAMES[entry.getDayIndex()],
                date,
                clean(subject.getSubject()),
                entry.getTheme(),
                entry.getCategory(),
                entry.getTargetSeconds(),
                entry.getElapsedSeconds(),
                entry.getKeptSeconds(),
                entry.isRunning(),
                entry.getRunningSince(),
                entry.isCompleted(),
                Instant.now());
    }

    private void settle(SubjectDay entry) {
        double target = entry.getTargetSeconds();
        if (entry.getElapsedSeconds() > target) {
            entry.setElapsedSeconds(target);
        }
        boolean done = entry.getElapsedSeconds() >= target - 0.001;
        entry.setCompleted(done);
        if (done) {
            entry.setRunning(false);
            entry.setRunningSince(null);
        }
    }

    private void applyElapsed(SubjectDay entry) {
        if (!entry.isRunning() || entry.getRunningSince() == null) {
            return;
        }
        long gapMillis = Duration.between(entry.getRunningSince(), Instant.now()).toMillis();
        ClockMath.Result result = ClockMath.advance(entry.getElapsedSeconds(), true, gapMillis, entry.getTargetSeconds());
        entry.setElapsedSeconds(result.elapsed());
        if (result.completed()) {
            entry.setCompleted(true);
        }
        if (!result.running()) {
            entry.setRunning(false);
            entry.setRunningSince(null);
        } else if (result.continueRun()) {
            entry.setRunning(true);
            entry.setRunningSince(Instant.now());
        }
    }

    private void advanceRunning(Long id) {
        SubjectDay entry = days.findById(id).orElse(null);
        if (entry == null || !entry.isRunning() || entry.getRunningSince() == null) {
            return;
        }
        Instant expected = entry.getRunningSince();
        long gapMillis = Duration.between(expected, Instant.now()).toMillis();
        ClockMath.Result result = ClockMath.advance(entry.getElapsedSeconds(), true, gapMillis, entry.getTargetSeconds());
        Instant since = expected;
        if (!result.running()) {
            since = null;
        } else if (result.continueRun()) {
            since = Instant.now();
        }
        days.advanceClock(id, expected, result.elapsed(), result.running(), since, result.completed());
    }

    private void keepOnPlan(Long userId, String label, double seconds) {
        String cleaned = clean(label);
        if (cleaned.isEmpty() || seconds <= 0) {
            return;
        }
        String themeKey = key(cleaned);
        ThemePlan plan = plans.findByUserIdAndThemeKey(userId, themeKey).orElseGet(() -> {
            ThemePlan created = new ThemePlan();
            created.setUserId(userId);
            created.setThemeKey(themeKey);
            created.setThemeLabel(cleaned);
            created.setPlanText("");
            return plans.save(created);
        });
        plan.setLoggedSeconds(plan.getLoggedSeconds() + seconds);
        plans.save(plan);
    }

    private int checkWeek(int weekNumber) {
        if (weekNumber < 1 || weekNumber > 4) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Week must be 1 to 4");
        }
        return weekNumber;
    }

    private String themeText(String raw) {
        String text = raw == null ? "" : raw;
        if (text.length() > 4000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Theme is too long");
        }
        return text;
    }

    private String label(String raw) {
        String label = clean(raw);
        if (label.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name this subject first.");
        }
        if (label.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That subject name is too long.");
        }
        return label;
    }

    private String clean(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().replaceAll("\\s+", " ");
    }

    private String key(String label) {
        return label.toLowerCase(Locale.ROOT);
    }
}
