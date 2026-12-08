package com.orbit.planner.service;

import com.orbit.planner.ClockMath;
import com.orbit.planner.api.ApiTypes.AchievementView;
import com.orbit.planner.api.ApiTypes.BoardDay;
import com.orbit.planner.api.ApiTypes.BoardView;
import com.orbit.planner.api.ApiTypes.DayView;
import com.orbit.planner.api.ApiTypes.DetailView;
import com.orbit.planner.api.ApiTypes.HistoryDayView;
import com.orbit.planner.api.ApiTypes.HistoryDetailView;
import com.orbit.planner.api.ApiTypes.HistoryWeekView;
import com.orbit.planner.api.ApiTypes.WeekSubjectView;
import com.orbit.planner.api.ApiTypes.WeekView;
import com.orbit.planner.model.Achievement;
import com.orbit.planner.model.DayDetail;
import com.orbit.planner.model.DayEntry;
import com.orbit.planner.model.HistoryDay;
import com.orbit.planner.model.HistoryWeek;
import com.orbit.planner.model.WeekEntry;
import com.orbit.planner.repo.AchievementRepository;
import com.orbit.planner.repo.DayRepository;
import com.orbit.planner.repo.DetailRepository;
import com.orbit.planner.repo.HistoryDayRepository;
import com.orbit.planner.repo.HistoryWeekRepository;
import com.orbit.planner.repo.WeekRepository;
import com.orbit.planner.model.PlannerUser;
import com.orbit.planner.web.CurrentAccount;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class PlannerService {
    private static final LocalDate ORBIT_START = LocalDate.of(2026, 10, 19);
    private static final String[] NAMES = {
            "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"
    };

    private final WeekRepository weeks;
    private final DayRepository days;
    private final DetailRepository details;
    private final HistoryWeekRepository historyWeeks;
    private final HistoryDayRepository historyDays;
    private final AchievementRepository achievements;
    private final CurrentAccount accounts;
    private final SubjectService subjects;
    private final CategoryService categories;
    private final ZoneId zone;

    public PlannerService(WeekRepository weeks, DayRepository days, DetailRepository details,
                          HistoryWeekRepository historyWeeks, HistoryDayRepository historyDays,
                          AchievementRepository achievements, CurrentAccount accounts, SubjectService subjects,
                          CategoryService categories, @Value("${orbit.zone:Europe/Paris}") String zoneId) {
        this.weeks = weeks;
        this.days = days;
        this.details = details;
        this.historyWeeks = historyWeeks;
        this.historyDays = historyDays;
        this.achievements = achievements;
        this.accounts = accounts;
        this.subjects = subjects;
        this.categories = categories;
        ZoneId resolved;
        try {
            resolved = ZoneId.of(zoneId);
        } catch (Exception ex) {
            resolved = ZoneId.systemDefault();
        }
        this.zone = resolved;
    }

    public synchronized void ensureDiary(PlannerUser user) {
        if (weeks.countByUserIdIsNull() > 0 && weeks.countByUserIdIsNotNull() == 0) {
            weeks.claim(user.getId());
            days.claim(user.getId());
            details.claim(user.getId());
        }
        LocalDate monday = ORBIT_START;
        for (int weekNumber = 1; weekNumber <= 4; weekNumber++) {
            if (weeks.findByUserIdAndWeekNumber(user.getId(), weekNumber).isEmpty()) {
                WeekEntry week = new WeekEntry();
                week.setUserId(user.getId());
                week.setWeekNumber(weekNumber);
                LocalDate start = monday.plusWeeks(weekNumber - 1L);
                week.setStartDate(start);
                week.setEndDate(start.plusDays(6));
                week.setProgram("");
                weeks.save(week);
            }
            for (int dayIndex = 0; dayIndex < 7; dayIndex++) {
                if (days.findByUserIdAndWeekNumberAndDayIndex(user.getId(), weekNumber, dayIndex).isEmpty()) {
                    DayEntry day = new DayEntry();
                    day.setUserId(user.getId());
                    day.setWeekNumber(weekNumber);
                    day.setDayIndex(dayIndex);
                    day.setTheme("");
                    day.setNotes("");
                    days.save(day);
                }
            }
        }
        alignToOrbitStart(user.getId());
    }

    private void alignToOrbitStart(Long userId) {
        WeekEntry first = weeks.findByUserIdAndWeekNumber(userId, 1).orElse(null);
        if (first == null || first.getStartDate() == null || !first.getStartDate().isBefore(ORBIT_START)) {
            return;
        }
        long shift = ChronoUnit.DAYS.between(first.getStartDate(), ORBIT_START);
        for (int weekNumber = 1; weekNumber <= 4; weekNumber++) {
            WeekEntry week = weeks.findByUserIdAndWeekNumber(userId, weekNumber).orElse(null);
            if (week == null || week.getStartDate() == null) {
                continue;
            }
            week.setStartDate(week.getStartDate().plusDays(shift));
            if (week.getEndDate() != null) {
                week.setEndDate(week.getEndDate().plusDays(shift));
            }
            weeks.save(week);
        }
    }

    @Scheduled(fixedDelay = 5000, initialDelay = 5000)
    public synchronized void heartbeat() {
        List<Long> runningIds = new ArrayList<>();
        for (DayEntry entry : days.findByRunningTrue()) {
            if (entry.getId() != null) {
                runningIds.add(entry.getId());
            }
        }
        for (Long id : runningIds) {
            advanceRunning(id);
        }
        subjects.tick();
    }

    @Scheduled(fixedDelay = 60000, initialDelay = 15000)
    public synchronized void preservePast() {
        LocalDate today = LocalDate.now(zone);
        java.util.Set<Long> diaryIds = new java.util.HashSet<>();
        for (WeekEntry week : weeks.findByEndDateBefore(today)) {
            if (week.getUserId() != null) {
                diaryIds.add(week.getUserId());
            }
        }
        for (Long userId : diaryIds) {
            for (int guard = 0; guard < 104; guard++) {
                if (!rollFinishedBlock(userId)) {
                    break;
                }
            }
        }
        for (DayEntry entry : days.findByCompletedTrue()) {
            rememberAchievement(entry);
        }
    }

    public List<AchievementView> achievements() {
        Long userId = ownerId();
        preserveUser(userId);
        return achievements.findByUserIdOrderByDayDateAscFinishedAtAsc(userId).stream()
                .map(row -> new AchievementView(
                        row.getWeekNumber(),
                        row.getDayIndex(),
                        row.getDayName(),
                        row.getDayDate(),
                        text(row.getTheme()),
                        row.getFinishedAt()))
                .toList();
    }

    public List<HistoryWeekView> history() {
        Long userId = ownerId();
        preserveUser(userId);
        List<HistoryWeekView> list = new ArrayList<>();
        for (HistoryWeek week : historyWeeks.findByUserIdOrderByStartDateDescWeekNumberDesc(userId)) {
            List<HistoryDayView> stored = new ArrayList<>();
            for (HistoryDay day : historyDays.findByHistoryWeekIdOrderByDayIndexAsc(week.getId())) {
                stored.add(toHistoryDay(day));
            }
            list.add(new HistoryWeekView(
                    week.getWeekNumber(),
                    week.getStartDate(),
                    week.getEndDate(),
                    text(week.getProgram()),
                    stored));
        }
        return list;
    }

    public synchronized HistoryDayView continueHistory(LocalDate startDate, int dayIndex, double remainingSeconds) {
        if (startDate == null || dayIndex < 0 || dayIndex > 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a day from history.");
        }
        if (Double.isNaN(remainingSeconds) || remainingSeconds < -0.001 || remainingSeconds > 24 * 60 * 60) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That remaining time is not a real duration.");
        }
        Long userId = ownerId();
        HistoryWeek week = historyWeeks.findByUserIdAndStartDate(userId, startDate)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That week is not in history."));
        HistoryDay day = historyDays.findByHistoryWeekIdAndDayIndex(week.getId(), dayIndex)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That day is not in history."));
        if (day.getUserId() != null && !userId.equals(day.getUserId())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That day is not in history.");
        }
        if (day.isCompleted()) {
            return toHistoryDay(day);
        }
        Double before = shownLeft(day);
        if (before == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This day has no time left to continue.");
        }
        double after = Math.min(before, Math.max(0, remainingSeconds));
        boolean finished = after <= 30;
        double credited = finished ? before : before - after;
        if (credited > 0) {
            day.setElapsedSeconds(Math.max(0, day.getElapsedSeconds()) + credited);
        }
        if (finished) {
            day.setCompleted(true);
            day.setRemainingSeconds(null);
        } else {
            day.setRemainingSeconds(after);
        }
        historyDays.save(day);
        return toHistoryDay(day);
    }

    public BoardView board() {
        PlannerUser user = accounts.require();
        ensureDiary(user);
        preserveUser(user.getId());
        List<WeekView> list = new ArrayList<>();
        for (int number = 1; number <= 4; number++) {
            list.add(toWeek(loadWeek(number)));
        }
        return new BoardView(Instant.now(), list);
    }

    public WeekView week(int number) {
        return toWeek(loadWeek(number));
    }

    public synchronized WeekView updateWeek(int number, LocalDate startDate, LocalDate endDate, String program) {
        WeekEntry week = loadWeek(number);
        if (program != null) {
            week.setProgram(cleanProgram(program));
        }
        if (startDate != null) {
            week.setStartDate(startDate);
        }
        if (endDate != null) {
            week.setEndDate(endDate);
        } else if (startDate != null && week.getEndDate() == null) {
            week.setEndDate(startDate.plusDays(6));
        }
        weeks.save(week);
        preserveUser(week.getUserId());
        return toWeek(week);
    }

    public DayView day(int week, int day) {
        return toDay(load(week, day));
    }

    public synchronized DayView updateDay(int week, int day, String theme, String notes, String category) {
        DayEntry entry = load(week, day);
        if (theme != null) {
            entry.setTheme(limit(theme, 4000, "Theme"));
        }
        if (notes != null) {
            entry.setNotes(limit(notes, 8000, "Notes"));
        }
        if (category != null || theme != null) {
            String raw = category != null ? category : entry.getCategory();
            entry.setCategory(categories.accepted(entry.getUserId(), entry.getTheme(), raw));
        }
        saveDay(entry);
        return toDay(entry);
    }

    public synchronized DayView start(int week, int day) {
        DayEntry entry = load(week, day);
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
            saveDay(entry);
            return toDay(entry);
        }
        if (!entry.isRunning()) {
            entry.setRunning(true);
            entry.setRunningSince(Instant.now());
        }
        saveDay(entry);
        return toDay(entry);
    }

    public synchronized DayView pause(int week, int day) {
        DayEntry entry = load(week, day);
        applyElapsed(entry);
        settle(entry);
        entry.setRunning(false);
        entry.setRunningSince(null);
        saveDay(entry);
        return toDay(entry);
    }

    public synchronized DayView reset(int week, int day) {
        DayEntry entry = load(week, day);
        applyElapsed(entry);
        double finished = Math.min(entry.getTargetSeconds(), Math.max(0, entry.getElapsedSeconds()));
        entry.setKeptSeconds(entry.getKeptSeconds() + finished);
        entry.setElapsedSeconds(0);
        entry.setRunning(false);
        entry.setRunningSince(null);
        entry.setCompleted(false);
        saveDay(entry);
        return toDay(entry);
    }

    public synchronized DayView sync(int week, int day) {
        DayEntry entry = load(week, day);
        if (entry.isRunning() && entry.getRunningSince() != null && entry.getId() != null) {
            advanceRunning(entry.getId());
            entry = load(week, day);
        }
        return toDay(entry);
    }

    public synchronized DayView setElapsed(int week, int day, double seconds) {
        if (Double.isNaN(seconds) || seconds < -0.001) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Studied time cannot be negative.");
        }
        DayEntry entry = load(week, day);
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
        saveDay(entry);
        return toDay(entry);
    }

    public synchronized DayView setTarget(int week, int day, double seconds) {
        if (Double.isNaN(seconds) || seconds < 15 * 60 - 0.001 || seconds > 24 * 60 * 60 + 0.001) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a study goal from 15 minutes up to 24 hours.");
        }
        DayEntry entry = load(week, day);
        applyElapsed(entry);
        double target = Math.max(15 * 60, Math.min(24 * 60 * 60, seconds));
        entry.setTargetSeconds(target);
        if (entry.getElapsedSeconds() > target) {
            entry.setElapsedSeconds(target);
        }
        settle(entry);
        saveDay(entry);
        return toDay(entry);
    }

    private void settle(DayEntry entry) {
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

    public synchronized DayView addDetail(int week, int day, String text) {
        load(week, day);
        DayDetail detail = new DayDetail();
        detail.setUserId(ownerId());
        detail.setWeekNumber(week);
        detail.setDayIndex(day);
        detail.setText(requireText(text));
        detail.setSortOrder(details.maxSortOrder(ownerId(), week, day) + 1);
        details.saveAndFlush(detail);
        return toDay(load(week, day));
    }

    public synchronized DayView updateDetail(long id, String text, Boolean done) {
        DayDetail detail = details.findByIdAndUserId(id, ownerId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Detail not found"));
        if (text != null) {
            detail.setText(requireText(text));
        }
        if (done != null) {
            detail.setDone(done);
        }
        details.save(detail);
        return toDay(load(detail.getWeekNumber(), detail.getDayIndex()));
    }

    public synchronized DayView deleteDetail(long id) {
        DayDetail detail = details.findByIdAndUserId(id, ownerId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Detail not found"));
        int week = detail.getWeekNumber();
        int day = detail.getDayIndex();
        details.delete(detail);
        details.flush();
        return toDay(load(week, day));
    }

    private void advanceRunning(Long id) {
        DayEntry entry = days.findById(id).orElse(null);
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
        int updated = days.advanceClock(id, expected, result.elapsed(), result.running(), since, result.completed());
        if (updated > 0 && result.completed()) {
            days.findById(id).ifPresent(this::rememberAchievement);
        }
    }

    private void applyElapsed(DayEntry entry) {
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

    private Long ownerId() {
        return accounts.require().getId();
    }

    private WeekEntry loadWeek(int number) {
        if (number < 1 || number > 4) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Week must be 1 to 4");
        }
        Long userId = ownerId();
        return weeks.findByUserIdAndWeekNumber(userId, number).orElseGet(() -> {
            WeekEntry created = new WeekEntry();
            created.setUserId(userId);
            created.setWeekNumber(number);
            created.setProgram("");
            return weeks.save(created);
        });
    }

    private DayEntry load(int week, int day) {
        WeekEntry owner = loadWeek(week);
        if (day < 0 || day > 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Day must be Monday through Sunday");
        }
        return days.findByUserIdAndWeekNumberAndDayIndex(owner.getUserId(), week, day).orElseGet(() -> {
            DayEntry created = new DayEntry();
            created.setUserId(owner.getUserId());
            created.setWeekNumber(week);
            created.setDayIndex(day);
            created.setTheme("");
            created.setNotes("");
            return days.save(created);
        });
    }

    private WeekView toWeek(WeekEntry week) {
        List<BoardDay> list = new ArrayList<>();
        for (int dayIndex = 0; dayIndex < 7; dayIndex++) {
            DayEntry entry = load(week.getWeekNumber(), dayIndex);
            list.add(new BoardDay(
                    entry.getWeekNumber(),
                    entry.getDayIndex(),
                    NAMES[entry.getDayIndex()],
                    dateFor(week, dayIndex),
                    text(entry.getTheme()),
                    text(entry.getCategory()),
                    entry.getTargetSeconds(),
                    entry.getElapsedSeconds(),
                    entry.isRunning(),
                    entry.getRunningSince(),
                    entry.isCompleted(),
                    (int) details.countByUserIdAndWeekNumberAndDayIndex(week.getUserId(), week.getWeekNumber(), dayIndex)
            ));
        }
        WeekSubjectView subject = subjects.view(week.getUserId(), week.getWeekNumber(), week.getStartDate());
        return new WeekView(
                week.getWeekNumber(),
                week.getStartDate(),
                week.getEndDate(),
                text(week.getProgram()),
                list,
                subject
        );
    }

    private DayView toDay(DayEntry entry) {
        WeekEntry week = loadWeek(entry.getWeekNumber());
        List<DetailView> list = details
                .findByUserIdAndWeekNumberAndDayIndexOrderBySortOrderAscIdAsc(entry.getUserId(), entry.getWeekNumber(), entry.getDayIndex())
                .stream()
                .map(detail -> new DetailView(detail.getId(), detail.getText(), detail.isDone(), detail.getSortOrder()))
                .toList();
        return new DayView(
                entry.getWeekNumber(),
                entry.getDayIndex(),
                NAMES[entry.getDayIndex()],
                dateFor(week, entry.getDayIndex()),
                text(week.getProgram()),
                text(entry.getTheme()),
                text(entry.getCategory()),
                text(entry.getNotes()),
                entry.getTargetSeconds(),
                entry.getElapsedSeconds(),
                entry.getKeptSeconds(),
                entry.isRunning(),
                entry.getRunningSince(),
                entry.isCompleted(),
                Instant.now(),
                list
        );
    }

    private void saveDay(DayEntry entry) {
        days.save(entry);
        if (entry.isCompleted()) {
            rememberAchievement(entry);
        }
    }

    private synchronized void preserveUser(Long userId) {
        if (userId == null) {
            return;
        }
        for (int guard = 0; guard < 104; guard++) {
            if (!rollFinishedBlock(userId)) {
                break;
            }
        }
        for (DayEntry entry : days.findByUserIdAndCompletedTrue(userId)) {
            rememberAchievement(entry);
        }
    }

    private void rememberAchievement(DayEntry entry) {
        if (!entry.isCompleted() || entry.getUserId() == null || entry.getDayIndex() < 0 || entry.getDayIndex() > 6) {
            return;
        }
        WeekEntry week = weeks.findByUserIdAndWeekNumber(entry.getUserId(), entry.getWeekNumber()).orElse(null);
        LocalDate start = week == null ? null : week.getStartDate();
        var existing = start == null
                ? achievements.findByUserIdAndWeekNumberAndDayIndexAndWeekStartIsNull(entry.getUserId(), entry.getWeekNumber(), entry.getDayIndex())
                : achievements.findByUserIdAndWeekNumberAndDayIndexAndWeekStart(entry.getUserId(), entry.getWeekNumber(), entry.getDayIndex(), start);
        Achievement row = existing.orElseGet(Achievement::new);
        boolean fresh = row.getId() == null;
        row.setUserId(entry.getUserId());
        row.setWeekNumber(entry.getWeekNumber());
        row.setDayIndex(entry.getDayIndex());
        row.setWeekStart(start);
        row.setDayDate(start == null ? null : start.plusDays(entry.getDayIndex()));
        row.setDayName(NAMES[entry.getDayIndex()]);
        row.setTheme(text(entry.getTheme()));
        if (fresh || row.getFinishedAt() == null) {
            row.setFinishedAt(Instant.now());
        }
        achievements.save(row);
    }

    private void rememberHistory(WeekEntry week) {
        if (week.getUserId() == null || week.getStartDate() == null || week.getEndDate() == null) {
            return;
        }
        if (!week.getEndDate().isBefore(LocalDate.now(zone))) {
            return;
        }
        HistoryWeek stored = historyWeeks.findByUserIdAndStartDate(week.getUserId(), week.getStartDate()).orElseGet(HistoryWeek::new);
        stored.setUserId(week.getUserId());
        stored.setStartDate(week.getStartDate());
        stored.setEndDate(week.getEndDate());
        String program = text(week.getProgram());
        String extra = subjects.name(week.getUserId(), week.getWeekNumber());
        if (!extra.isEmpty()) {
            program = program.isEmpty() ? extra : program + " · " + extra;
        }
        stored.setProgram(program);
        if (stored.getWeekNumber() <= 0) {
            stored.setWeekNumber(week.getWeekNumber());
        }
        stored = historyWeeks.save(stored);
        for (DayEntry entry : days.findByUserIdAndWeekNumberOrderByDayIndexAsc(week.getUserId(), week.getWeekNumber())) {
            if (entry.getDayIndex() < 0 || entry.getDayIndex() > 6) {
                continue;
            }
            HistoryDay day = historyDays.findByHistoryWeekIdAndDayIndex(stored.getId(), entry.getDayIndex()).orElseGet(HistoryDay::new);
            day.setHistoryWeekId(stored.getId());
            day.setUserId(week.getUserId());
            day.setDayIndex(entry.getDayIndex());
            day.setDayName(NAMES[entry.getDayIndex()]);
            day.setDate(week.getStartDate().plusDays(entry.getDayIndex()));
            day.setTheme(text(entry.getTheme()));
            day.setCategory(text(entry.getCategory()));
            day.setNotes(text(entry.getNotes()));
            day.setCompleted(entry.isCompleted());
            day.setElapsedSeconds(Math.max(0, entry.getElapsedSeconds()) + Math.max(0, entry.getKeptSeconds()));
            day.setRemainingSeconds(timeLeft(entry));
            day.setDetailsSnapshot(packDetails(details.findByUserIdAndWeekNumberAndDayIndexOrderBySortOrderAscIdAsc(
                    week.getUserId(), week.getWeekNumber(), entry.getDayIndex())));
            historyDays.save(day);
        }
        numberHistory(week.getUserId());
    }

    private void numberHistory(Long userId) {
        int number = 1;
        for (HistoryWeek stored : historyWeeks.findByUserIdOrderByStartDateAsc(userId)) {
            if (stored.getWeekNumber() != number) {
                stored.setWeekNumber(number);
            }
            number++;
        }
    }

    private boolean rollFinishedBlock(Long userId) {
        LocalDate today = LocalDate.now(zone);
        WeekEntry first = weeks.findByUserIdAndWeekNumber(userId, 1).orElse(null);
        WeekEntry second = weeks.findByUserIdAndWeekNumber(userId, 2).orElse(null);
        if (!weekHasPassed(first, today) || !weekHasPassed(second, today)) {
            return false;
        }
        LocalDate thirdStart = weeks.findByUserIdAndWeekNumber(userId, 3).map(WeekEntry::getStartDate).orElse(null);
        LocalDate fourthStart = weeks.findByUserIdAndWeekNumber(userId, 4).map(WeekEntry::getStartDate).orElse(null);
        LocalDate passedEnd = laterDate(first.getEndDate(), second.getEndDate());
        for (int slot = 1; slot <= 2; slot++) {
            for (DayEntry entry : days.findByUserIdAndWeekNumberOrderByDayIndexAsc(userId, slot)) {
                applyElapsed(entry);
                if (entry.isCompleted()) {
                    rememberAchievement(entry);
                }
            }
        }
        rememberHistory(first);
        rememberHistory(second);
        deleteSlot(userId, 1);
        deleteSlot(userId, 2);
        details.flush();
        days.flush();
        weeks.flush();
        moveSlot(userId, 3, 1);
        moveSlot(userId, 4, 2);
        retitleAchievements(userId, 3, 1, thirdStart);
        retitleAchievements(userId, 4, 2, fourthStart);
        LocalDate next = followingStart(userId, passedEnd);
        if (weeks.findByUserIdAndWeekNumber(userId, 1).isEmpty()) {
            openWeek(userId, 1, next);
            next = next.plusWeeks(1);
        }
        if (weeks.findByUserIdAndWeekNumber(userId, 2).isEmpty()) {
            openWeek(userId, 2, next);
            next = next.plusWeeks(1);
        }
        if (weeks.findByUserIdAndWeekNumber(userId, 3).isEmpty()) {
            openWeek(userId, 3, next);
            next = next.plusWeeks(1);
        }
        if (weeks.findByUserIdAndWeekNumber(userId, 4).isEmpty()) {
            openWeek(userId, 4, next);
        }
        numberHistory(userId);
        return true;
    }

    private boolean weekHasPassed(WeekEntry week, LocalDate today) {
        return week != null && week.getEndDate() != null && week.getEndDate().isBefore(today);
    }

    private void moveSlot(Long userId, int from, int to) {
        WeekEntry week = weeks.findByUserIdAndWeekNumber(userId, from).orElse(null);
        if (week == null) {
            return;
        }
        week.setWeekNumber(to);
        weeks.save(week);
        for (DayEntry day : days.findByUserIdAndWeekNumberOrderByDayIndexAsc(userId, from)) {
            day.setWeekNumber(to);
            days.save(day);
        }
        for (DayDetail detail : details.findByUserIdAndWeekNumber(userId, from)) {
            detail.setWeekNumber(to);
            details.save(detail);
        }
        subjects.moveSlot(userId, from, to);
    }

    private void retitleAchievements(Long userId, int from, int to, LocalDate weekStart) {
        for (Achievement row : achievements.findByUserIdAndWeekNumber(userId, from)) {
            if (weekStart == null) {
                if (row.getWeekStart() != null) {
                    continue;
                }
            } else if (!weekStart.equals(row.getWeekStart())) {
                continue;
            }
            Achievement clash = (weekStart == null
                    ? achievements.findByUserIdAndWeekNumberAndDayIndexAndWeekStartIsNull(userId, to, row.getDayIndex())
                    : achievements.findByUserIdAndWeekNumberAndDayIndexAndWeekStart(userId, to, row.getDayIndex(), weekStart))
                    .orElse(null);
            if (clash != null && !clash.getId().equals(row.getId())) {
                continue;
            }
            row.setWeekNumber(to);
            achievements.save(row);
        }
    }

    private LocalDate followingStart(Long userId, LocalDate fallbackEnd) {
        LocalDate anchor = null;
        for (int slot = 1; slot <= 2; slot++) {
            WeekEntry week = weeks.findByUserIdAndWeekNumber(userId, slot).orElse(null);
            if (week != null) {
                anchor = laterDate(anchor, week.getEndDate());
            }
        }
        if (anchor == null) {
            anchor = fallbackEnd;
        }
        if (anchor == null) {
            anchor = LocalDate.now(zone);
        }
        return anchor.plusDays(1);
    }

    private LocalDate laterDate(LocalDate left, LocalDate right) {
        if (left == null) {
            return right;
        }
        if (right == null || !right.isAfter(left)) {
            return left;
        }
        return right;
    }

    private void deleteSlot(Long userId, int weekNumber) {
        subjects.archiveSlot(userId, weekNumber);
        details.deleteAll(details.findByUserIdAndWeekNumber(userId, weekNumber));
        days.deleteAll(days.findByUserIdAndWeekNumberOrderByDayIndexAsc(userId, weekNumber));
        weeks.findByUserIdAndWeekNumber(userId, weekNumber).ifPresent(weeks::delete);
    }

    private void openWeek(Long userId, int weekNumber, LocalDate start) {
        WeekEntry week = weeks.findByUserIdAndWeekNumber(userId, weekNumber).orElseGet(WeekEntry::new);
        week.setUserId(userId);
        week.setWeekNumber(weekNumber);
        week.setStartDate(start);
        week.setEndDate(start.plusDays(6));
        week.setProgram("");
        weeks.save(week);
        for (int dayIndex = 0; dayIndex < 7; dayIndex++) {
            if (days.findByUserIdAndWeekNumberAndDayIndex(userId, weekNumber, dayIndex).isPresent()) {
                continue;
            }
            DayEntry day = new DayEntry();
            day.setUserId(userId);
            day.setWeekNumber(weekNumber);
            day.setDayIndex(dayIndex);
            day.setTheme("");
            day.setNotes("");
            days.save(day);
        }
    }

    private Double timeLeft(DayEntry entry) {
        if (entry.isCompleted()) {
            return null;
        }
        double target = entry.getTargetSeconds();
        double run = Math.min(target, Math.max(0, entry.getElapsedSeconds()));
        if (run < 60) {
            return null;
        }
        double left = target - run;
        return left > 30 ? left : null;
    }

    private HistoryDayView toHistoryDay(HistoryDay day) {
        return new HistoryDayView(
                day.getDayIndex(),
                day.getDayName(),
                day.getDate(),
                text(day.getTheme()),
                text(day.getCategory()),
                text(day.getNotes()),
                day.isCompleted(),
                unpackDetails(day.getDetailsSnapshot()),
                shownLeft(day));
    }

    private Double shownLeft(HistoryDay day) {
        if (day.isCompleted()) {
            return null;
        }
        if (day.getRemainingSeconds() != null) {
            return day.getRemainingSeconds() > 30 ? day.getRemainingSeconds() : null;
        }
        double studied = Math.max(0, day.getElapsedSeconds());
        if (studied < 60) {
            return null;
        }
        double left = ClockMath.TARGET_SECONDS - studied;
        return left > 30 ? left : null;
    }

    private String packDetails(List<DayDetail> list) {
        StringBuilder out = new StringBuilder();
        for (DayDetail detail : list) {
            if (!out.isEmpty()) {
                out.append('\n');
            }
            out.append(detail.isDone() ? '1' : '0').append('\t').append(text(detail.getText()).replace('\n', ' ').replace('\t', ' '));
        }
        return out.toString();
    }

    private List<HistoryDetailView> unpackDetails(String snapshot) {
        List<HistoryDetailView> list = new ArrayList<>();
        if (snapshot == null || snapshot.isBlank()) {
            return list;
        }
        for (String line : snapshot.split("\n", -1)) {
            int split = line.indexOf('\t');
            if (split < 0) {
                continue;
            }
            list.add(new HistoryDetailView(line.substring(split + 1), line.startsWith("1")));
        }
        return list;
    }

    private LocalDate dateFor(WeekEntry week, int dayIndex) {
        if (week.getStartDate() == null) {
            return null;
        }
        return week.getStartDate().plusDays(dayIndex);
    }

    private String text(String value) {
        return value == null ? "" : value;
    }

    private String limit(String value, int max, String label) {
        if (value.length() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, label + " is too long");
        }
        return value;
    }

    private String cleanProgram(String value) {
        String trimmed = value.trim();
        if (trimmed.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Program is too long");
        }
        return trimmed;
    }

    private String requireText(String text) {
        if (text == null || text.trim().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Detail text is required");
        }
        String trimmed = text.trim();
        if (trimmed.length() > 2000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Detail is too long");
        }
        return trimmed;
    }
}
