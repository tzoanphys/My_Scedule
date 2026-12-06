package com.orbit.planner.service;

import com.orbit.planner.ClockMath;
import com.orbit.planner.api.ApiTypes.CategoryView;
import com.orbit.planner.api.ApiTypes.PlanCheckpointView;
import com.orbit.planner.api.ApiTypes.PlanThemeView;
import com.orbit.planner.model.ThemeCategory;
import com.orbit.planner.model.Achievement;
import com.orbit.planner.model.DayEntry;
import com.orbit.planner.model.HistoryDay;
import com.orbit.planner.model.HistoryWeek;
import com.orbit.planner.model.PlanCheckpoint;
import com.orbit.planner.model.PlannerUser;
import com.orbit.planner.model.SubjectDay;
import com.orbit.planner.model.ThemePlan;
import com.orbit.planner.model.WeekEntry;
import com.orbit.planner.repo.AchievementRepository;
import com.orbit.planner.repo.DayRepository;
import com.orbit.planner.repo.HistoryDayRepository;
import com.orbit.planner.repo.HistoryWeekRepository;
import com.orbit.planner.repo.PlanCheckpointRepository;
import com.orbit.planner.repo.SubjectDayRepository;
import com.orbit.planner.repo.ThemePlanRepository;
import com.orbit.planner.repo.WeekRepository;
import com.orbit.planner.web.CurrentAccount;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@Transactional
public class PlanService {
    private static final String[] NAMES = {
            "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"
    };

    private final ThemePlanRepository plans;
    private final PlanCheckpointRepository checkpoints;
    private final DayRepository days;
    private final HistoryDayRepository historyDays;
    private final HistoryWeekRepository historyWeeks;
    private final WeekRepository weeks;
    private final AchievementRepository achievements;
    private final SubjectDayRepository subjectDays;
    private final CategoryService categories;
    private final CurrentAccount accounts;

    public PlanService(ThemePlanRepository plans, PlanCheckpointRepository checkpoints, DayRepository days,
                       HistoryDayRepository historyDays, HistoryWeekRepository historyWeeks, WeekRepository weeks,
                       AchievementRepository achievements, SubjectDayRepository subjectDays, CategoryService categories,
                       CurrentAccount accounts) {
        this.plans = plans;
        this.checkpoints = checkpoints;
        this.days = days;
        this.historyDays = historyDays;
        this.historyWeeks = historyWeeks;
        this.weeks = weeks;
        this.achievements = achievements;
        this.subjectDays = subjectDays;
        this.categories = categories;
        this.accounts = accounts;
    }

    public List<PlanThemeView> list() {
        PlannerUser user = accounts.require();
        return views(user.getId());
    }

    public PlanThemeView rename(String fromRaw, String toRaw) {
        PlannerUser user = accounts.require();
        String fromLabel = clean(fromRaw);
        if (fromLabel.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a theme first.");
        }
        String toLabel = clean(toRaw);
        if (toLabel.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a theme first.");
        }
        if (toLabel.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That theme name is too long for a plan.");
        }
        String fromKey = key(fromLabel);
        String toKey = key(toLabel);
        Long userId = user.getId();
        if (!owns(userId, fromKey)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That theme is not in your diary.");
        }
        if (!fromKey.equals(toKey) && owns(userId, toKey)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have a theme with that name.");
        }
        ThemePlan plan = plans.findByUserIdAndThemeKey(userId, fromKey).orElse(null);
        if (fromLabel.equals(toLabel)) {
            if (plan != null) {
                return view(userId, plan);
            }
            return view(userId, fromLabel, null, places(userId), studied(userId));
        }
        if (plan != null) {
            plan.setThemeKey(toKey);
            plan.setThemeLabel(toLabel);
        }
        categories.retitleTheme(userId, fromKey, toKey);
        for (DayEntry day : days.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            if (sameSubject(day.getTheme(), fromKey)) {
                day.setTheme(toLabel);
            }
        }
        for (HistoryDay day : historyDays.findByUserId(userId)) {
            if (sameSubject(day.getTheme(), fromKey)) {
                day.setTheme(toLabel);
            }
        }
        for (Achievement achievement : achievements.findByUserIdOrderByDayDateAscFinishedAtAsc(userId)) {
            if (sameSubject(achievement.getTheme(), fromKey)) {
                achievement.setTheme(toLabel);
            }
        }
        for (SubjectDay day : subjectDays.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            if (sameSubject(day.getTheme(), fromKey)) {
                day.setTheme(toLabel);
            }
        }
        plans.flush();
        if (plan != null) {
            return view(userId, plan);
        }
        return view(userId, toLabel, null, places(userId), studied(userId));
    }

    public PlanThemeView addTheme(String theme) {
        PlannerUser user = accounts.require();
        String label = label(theme);
        String key = key(label);
        ThemePlan plan = plans.findByUserIdAndThemeKey(user.getId(), key).orElseGet(() -> {
            ThemePlan created = new ThemePlan();
            created.setUserId(user.getId());
            created.setThemeKey(key);
            created.setThemeLabel(label);
            created.setPlanText("");
            return plans.save(created);
        });
        return view(user.getId(), plan);
    }

    public PlanThemeView save(String theme, String planText) {
        PlannerUser user = accounts.require();
        String label = label(theme);
        ThemePlan plan = ensure(user.getId(), label);
        plan.setPlanText(limit(planText, 8000));
        plans.save(plan);
        return view(user.getId(), plan);
    }

    public PlanThemeView logStudy(String theme, Double seconds, String category) {
        PlannerUser user = accounts.require();
        if (seconds == null || !Double.isFinite(seconds) || seconds < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That study time is not a real duration.");
        }
        long whole = (long) Math.floor(seconds);
        if (whole > 24L * 60L * 60L) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "One sitting can add at most 24 hours.");
        }
        ThemePlan plan = ensure(user.getId(), label(theme));
        if (whole > 0) {
            plan.setLoggedSeconds(plan.getLoggedSeconds() + whole);
            plans.save(plan);
            String chosen = clean(category);
            if (!chosen.isEmpty()) {
                String accepted = categories.accepted(user.getId(), plan.getThemeLabel(), chosen);
                if (accepted.isEmpty()) {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That category is not on this theme.");
                }
                categories.addLogged(user.getId(), plan.getThemeLabel(), accepted, whole);
            }
        }
        return view(user.getId(), plan);
    }

    public PlanThemeView addCategory(String theme, String name) {
        PlannerUser user = accounts.require();
        String label = label(theme);
        ThemePlan plan = ensure(user.getId(), label);
        categories.add(user.getId(), key(label), name);
        return view(user.getId(), plan);
    }

    public PlanThemeView deleteCategory(long id) {
        PlannerUser user = accounts.require();
        String themeKey = categories.remove(user.getId(), id);
        ThemePlan plan = plans.findByUserIdAndThemeKey(user.getId(), themeKey).orElse(null);
        if (plan != null) {
            return view(user.getId(), plan);
        }
        String label = known(user.getId()).getOrDefault(themeKey, themeKey);
        return view(user.getId(), label, null, places(user.getId()), studied(user.getId()));
    }

    public PlanThemeView addCheckpoint(String theme, String text, String date) {
        PlannerUser user = accounts.require();
        String written = clean(text);
        if (written.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Write an aim first.");
        }
        if (written.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That aim is too long.");
        }
        ThemePlan plan = ensure(user.getId(), label(theme));
        PlanCheckpoint checkpoint = new PlanCheckpoint();
        checkpoint.setPlanId(plan.getId());
        checkpoint.setUserId(user.getId());
        checkpoint.setText(written);
        checkpoint.setDone(false);
        checkpoint.setAimOn(aimDate(date));
        checkpoint.setSortOrder(checkpoints.maxSortOrder(plan.getId(), user.getId()) + 1);
        checkpoints.save(checkpoint);
        return view(user.getId(), plan);
    }

    public PlanThemeView updateCheckpoint(long id, String text, Boolean done, String date) {
        PlannerUser user = accounts.require();
        PlanCheckpoint checkpoint = checkpoints.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That aim is gone."));
        if (text != null) {
            String written = clean(text);
            if (written.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "An aim needs a few words.");
            }
            if (written.length() > 500) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That aim is too long.");
            }
            checkpoint.setText(written);
        }
        if (done != null) {
            checkpoint.setDone(done);
        }
        checkpoint.setAimOn(aimDate(date));
        checkpoints.save(checkpoint);
        ThemePlan plan = plans.findByIdAndUserId(checkpoint.getPlanId(), user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That plan is gone."));
        return view(user.getId(), plan);
    }

    public PlanThemeView deleteCheckpoint(long id) {
        PlannerUser user = accounts.require();
        PlanCheckpoint checkpoint = checkpoints.findByIdAndUserId(id, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That checkpoint is gone."));
        ThemePlan plan = plans.findByIdAndUserId(checkpoint.getPlanId(), user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That plan is gone."));
        checkpoints.delete(checkpoint);
        return view(user.getId(), plan);
    }

    private ThemePlan ensure(Long userId, String label) {
        String key = key(label);
        if (!known(userId).containsKey(key) && plans.findByUserIdAndThemeKey(userId, key).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "That theme is not in your diary.");
        }
        return plans.findByUserIdAndThemeKey(userId, key).orElseGet(() -> {
            ThemePlan created = new ThemePlan();
            created.setUserId(userId);
            created.setThemeKey(key);
            created.setThemeLabel(label);
            created.setPlanText("");
            return plans.save(created);
        });
    }

    private List<PlanThemeView> views(Long userId) {
        Map<String, String> names = known(userId);
        Map<String, List<String>> where = places(userId);
        Map<String, Double> studied = studied(userId);
        Map<String, List<ThemeCategory>> grouped = categories.grouped(userId);
        Map<String, Map<String, Double>> counted = categoryTime(userId);
        for (ThemePlan plan : plans.findByUserId(userId)) {
            names.putIfAbsent(plan.getThemeKey(), plan.getThemeLabel());
        }
        List<String> keys = new ArrayList<>(names.keySet());
        keys.sort(Comparator.comparing(key -> names.get(key), String.CASE_INSENSITIVE_ORDER));
        List<PlanThemeView> result = new ArrayList<>();
        for (String key : keys) {
            ThemePlan plan = plans.findByUserIdAndThemeKey(userId, key).orElse(null);
            result.add(view(userId, names.get(key), plan, where, studied, grouped, counted));
        }
        return result;
    }

    private PlanThemeView view(Long userId, ThemePlan plan) {
        return view(userId, plan.getThemeLabel(), plan, places(userId), studied(userId));
    }

    private PlanThemeView view(Long userId, String label, ThemePlan plan, Map<String, List<String>> where, Map<String, Double> studied) {
        return view(userId, label, plan, where, studied, categories.grouped(userId), categoryTime(userId));
    }

    private PlanThemeView view(Long userId, String label, ThemePlan plan, Map<String, List<String>> where, Map<String, Double> studied,
                               Map<String, List<ThemeCategory>> grouped, Map<String, Map<String, Double>> counted) {
        List<PlanCheckpointView> items = new ArrayList<>();
        if (plan != null && plan.getId() != null) {
            for (PlanCheckpoint checkpoint : checkpoints.findByPlanIdAndUserIdOrderBySortOrderAscIdAsc(plan.getId(), userId)) {
                items.add(new PlanCheckpointView(
                        checkpoint.getId(),
                        checkpoint.getText(),
                        checkpoint.isDone(),
                        checkpoint.getSortOrder(),
                        checkpoint.getAimOn()));
            }
            items.sort(Comparator
                    .comparing((PlanCheckpointView item) -> item.date() == null)
                    .thenComparing(PlanCheckpointView::date, Comparator.nullsLast(Comparator.naturalOrder()))
                    .thenComparingInt(PlanCheckpointView::sortOrder)
                    .thenComparingLong(PlanCheckpointView::id));
        }
        int done = 0;
        for (PlanCheckpointView item : items) {
            if (item.done()) {
                done++;
            }
        }
        String text = plan == null || plan.getPlanText() == null ? "" : plan.getPlanText();
        double seconds = studied.getOrDefault(key(label), 0.0);
        return new PlanThemeView(
                label,
                text,
                done,
                items.size() - done,
                seconds,
                where.getOrDefault(key(label), List.of()),
                items,
                categoryViews(label, grouped, counted));
    }

    private List<CategoryView> categoryViews(String label, Map<String, List<ThemeCategory>> grouped, Map<String, Map<String, Double>> counted) {
        String themeKey = key(label);
        Map<String, Double> bucket = counted.getOrDefault(themeKey, Map.of());
        List<CategoryView> rows = new ArrayList<>();
        for (ThemeCategory category : grouped.getOrDefault(themeKey, List.of())) {
            double seconds = bucket.getOrDefault(category.getCategoryKey(), 0.0) + Math.max(0, category.getLoggedSeconds());
            rows.add(new CategoryView(category.getId(), category.getCategoryLabel(), seconds));
        }
        return rows;
    }

    private Map<String, String> known(Long userId) {
        Map<String, String> names = new LinkedHashMap<>();
        for (DayEntry day : days.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            remember(names, day.getTheme());
        }
        for (HistoryDay day : historyDays.findByUserId(userId)) {
            remember(names, day.getTheme());
        }
        for (SubjectDay day : subjectDays.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            remember(names, day.getTheme());
        }
        return names;
    }

    private Map<String, Double> studied(Long userId) {
        Map<String, Double> totals = new LinkedHashMap<>();
        for (DayEntry day : days.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            addStudied(totals, day.getTheme(), counted(day));
        }
        for (SubjectDay day : subjectDays.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            addStudied(totals, day.getTheme(), counted(day));
        }
        HashSet<LocalDate> currentStarts = new HashSet<>();
        for (WeekEntry week : weeks.findByUserId(userId)) {
            if (week.getStartDate() != null) {
                currentStarts.add(week.getStartDate());
            }
        }
        Map<Long, LocalDate> archivedStarts = new HashMap<>();
        for (HistoryWeek week : historyWeeks.findByUserIdOrderByStartDateAsc(userId)) {
            archivedStarts.put(week.getId(), week.getStartDate());
        }
        for (HistoryDay day : historyDays.findByUserId(userId)) {
            LocalDate start = archivedStarts.get(day.getHistoryWeekId());
            if (start != null && currentStarts.contains(start)) {
                continue;
            }
            addStudied(totals, day.getTheme(), Math.max(0, day.getElapsedSeconds()));
        }
        for (ThemePlan plan : plans.findByUserId(userId)) {
            addStudied(totals, plan.getThemeLabel(), plan.getLoggedSeconds());
        }
        return totals;
    }

    private double counted(DayEntry day) {
        return counted(day.getElapsedSeconds(), day.getKeptSeconds(), day.getTargetSeconds(), day.isRunning(), day.getRunningSince());
    }

    private double counted(SubjectDay day) {
        return counted(day.getElapsedSeconds(), day.getKeptSeconds(), day.getTargetSeconds(), day.isRunning(), day.getRunningSince());
    }

    private double counted(double elapsedSeconds, double keptSeconds, double targetSeconds, boolean running, Instant runningSince) {
        double elapsed = Math.max(0, elapsedSeconds);
        if (running && runningSince != null) {
            long gapMillis = Duration.between(runningSince, Instant.now()).toMillis();
            elapsed = ClockMath.advance(elapsed, true, gapMillis, targetSeconds).elapsed();
        }
        return ClockMath.credited(elapsed, keptSeconds, targetSeconds);
    }

    private void addStudied(Map<String, Double> totals, String theme, double seconds) {
        String label = clean(theme);
        if (!label.isEmpty() && seconds > 0) {
            totals.merge(key(label), seconds, Double::sum);
        }
    }

    private Map<String, Map<String, Double>> categoryTime(Long userId) {
        Map<String, Map<String, Double>> totals = new LinkedHashMap<>();
        for (DayEntry day : days.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            addCategoryTime(totals, day.getTheme(), day.getCategory(), counted(day));
        }
        for (SubjectDay day : subjectDays.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            addCategoryTime(totals, day.getTheme(), day.getCategory(), counted(day));
        }
        HashSet<LocalDate> currentStarts = new HashSet<>();
        for (WeekEntry week : weeks.findByUserId(userId)) {
            if (week.getStartDate() != null) {
                currentStarts.add(week.getStartDate());
            }
        }
        Map<Long, LocalDate> archivedStarts = new HashMap<>();
        for (HistoryWeek week : historyWeeks.findByUserIdOrderByStartDateAsc(userId)) {
            archivedStarts.put(week.getId(), week.getStartDate());
        }
        for (HistoryDay day : historyDays.findByUserId(userId)) {
            LocalDate start = archivedStarts.get(day.getHistoryWeekId());
            if (start != null && currentStarts.contains(start)) {
                continue;
            }
            addCategoryTime(totals, day.getTheme(), day.getCategory(), Math.max(0, day.getElapsedSeconds()));
        }
        return totals;
    }

    private void addCategoryTime(Map<String, Map<String, Double>> totals, String theme, String category, double seconds) {
        String themeLabel = clean(theme);
        String categoryLabel = clean(category);
        if (themeLabel.isEmpty() || categoryLabel.isEmpty() || seconds <= 0) {
            return;
        }
        totals.computeIfAbsent(key(themeLabel), ignored -> new LinkedHashMap<>())
                .merge(key(categoryLabel), seconds, Double::sum);
    }

    private Map<String, List<String>> places(Long userId) {
        Map<String, List<String>> found = new LinkedHashMap<>();
        for (DayEntry day : days.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            String label = clean(day.getTheme());
            if (label.isEmpty() || day.getDayIndex() < 0 || day.getDayIndex() >= NAMES.length) {
                continue;
            }
            found.computeIfAbsent(key(label), ignored -> new ArrayList<>())
                    .add("Week " + day.getWeekNumber() + " · " + NAMES[day.getDayIndex()]);
        }
        for (SubjectDay day : subjectDays.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            String label = clean(day.getTheme());
            if (label.isEmpty() || day.getDayIndex() < 0 || day.getDayIndex() >= NAMES.length) {
                continue;
            }
            found.computeIfAbsent(key(label), ignored -> new ArrayList<>())
                    .add("Week " + day.getWeekNumber() + " · " + NAMES[day.getDayIndex()] + " · parallel");
        }
        return found;
    }

    private boolean owns(Long userId, String themeKey) {
        if (plans.findByUserIdAndThemeKey(userId, themeKey).isPresent()) {
            return true;
        }
        if (known(userId).containsKey(themeKey)) {
            return true;
        }
        for (Achievement achievement : achievements.findByUserIdOrderByDayDateAscFinishedAtAsc(userId)) {
            if (sameSubject(achievement.getTheme(), themeKey)) {
                return true;
            }
        }
        return false;
    }

    private boolean sameSubject(String stored, String themeKey) {
        String label = clean(stored);
        return !label.isEmpty() && themeKey.equals(key(label));
    }

    private void remember(Map<String, String> names, String raw) {
        String label = clean(raw);
        if (!label.isEmpty()) {
            names.putIfAbsent(key(label), label);
        }
    }

    private LocalDate aimDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a real date.");
        }
    }

    private String label(String raw) {
        String label = clean(raw);
        if (label.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose a theme first.");
        }
        if (label.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That theme name is too long for a plan.");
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

    private String limit(String raw, int max) {
        String text = raw == null ? "" : raw;
        if (text.length() > max) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That plan is too long.");
        }
        return text;
    }
}
