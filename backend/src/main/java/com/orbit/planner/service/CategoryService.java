package com.orbit.planner.service;

import com.orbit.planner.model.DayEntry;
import com.orbit.planner.model.HistoryDay;
import com.orbit.planner.model.SubjectDay;
import com.orbit.planner.model.ThemeCategory;
import com.orbit.planner.repo.DayRepository;
import com.orbit.planner.repo.HistoryDayRepository;
import com.orbit.planner.repo.SubjectDayRepository;
import com.orbit.planner.repo.ThemeCategoryRepository;
import java.util.ArrayList;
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
public class CategoryService {
    public static final int MAX_LENGTH = 80;

    private final ThemeCategoryRepository categories;
    private final DayRepository days;
    private final SubjectDayRepository subjectDays;
    private final HistoryDayRepository historyDays;

    public CategoryService(ThemeCategoryRepository categories, DayRepository days, SubjectDayRepository subjectDays,
                           HistoryDayRepository historyDays) {
        this.categories = categories;
        this.days = days;
        this.subjectDays = subjectDays;
        this.historyDays = historyDays;
    }

    public Map<String, List<ThemeCategory>> grouped(Long userId) {
        Map<String, List<ThemeCategory>> grouped = new LinkedHashMap<>();
        for (ThemeCategory row : categories.findByUserIdOrderByThemeKeyAscSortOrderAscIdAsc(userId)) {
            grouped.computeIfAbsent(row.getThemeKey(), ignored -> new ArrayList<>()).add(row);
        }
        return grouped;
    }

    public void add(Long userId, String themeKey, String raw) {
        String label = clean(raw);
        if (label.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Name this category first.");
        }
        if (label.length() > MAX_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "That category name is too long.");
        }
        String categoryKey = key(label);
        if (categories.findByUserIdAndThemeKeyAndCategoryKey(userId, themeKey, categoryKey).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This theme already has that category.");
        }
        ThemeCategory row = new ThemeCategory();
        row.setUserId(userId);
        row.setThemeKey(themeKey);
        row.setCategoryKey(categoryKey);
        row.setCategoryLabel(label);
        row.setSortOrder(categories.maxSortOrder(userId, themeKey) + 1);
        categories.save(row);
    }

    public String remove(Long userId, long id) {
        ThemeCategory row = categories.findByIdAndUserId(id, userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "That category is gone."));
        String themeKey = row.getThemeKey();
        forget(userId, themeKey, row.getCategoryKey());
        categories.delete(row);
        return themeKey;
    }

    public String accepted(Long userId, String themeLabel, String raw) {
        String chosen = clean(raw);
        if (chosen.isEmpty() || userId == null) {
            return "";
        }
        String theme = clean(themeLabel);
        if (theme.isEmpty()) {
            return "";
        }
        return categories.findByUserIdAndThemeKeyAndCategoryKey(userId, key(theme), key(chosen))
                .map(ThemeCategory::getCategoryLabel)
                .orElse("");
    }

    public void addLogged(Long userId, String themeLabel, String categoryLabel, double seconds) {
        if (userId == null || !Double.isFinite(seconds) || seconds <= 0) {
            return;
        }
        String theme = clean(themeLabel);
        String category = clean(categoryLabel);
        if (theme.isEmpty() || category.isEmpty()) {
            return;
        }
        ThemeCategory row = categories.findByUserIdAndThemeKeyAndCategoryKey(userId, key(theme), key(category)).orElse(null);
        if (row == null) {
            return;
        }
        row.setLoggedSeconds(row.getLoggedSeconds() + seconds);
        categories.save(row);
    }

    public void retitleTheme(Long userId, String fromKey, String toKey) {
        if (fromKey == null || toKey == null || fromKey.equals(toKey)) {
            return;
        }
        for (ThemeCategory row : categories.findByUserIdAndThemeKeyOrderBySortOrderAscIdAsc(userId, fromKey)) {
            row.setThemeKey(toKey);
        }
    }

    private void forget(Long userId, String themeKey, String categoryKey) {
        for (DayEntry day : days.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            if (matches(day.getTheme(), themeKey) && matches(day.getCategory(), categoryKey)) {
                day.setCategory("");
            }
        }
        for (SubjectDay day : subjectDays.findByUserIdOrderByWeekNumberAscDayIndexAsc(userId)) {
            if (matches(day.getTheme(), themeKey) && matches(day.getCategory(), categoryKey)) {
                day.setCategory("");
            }
        }
        for (HistoryDay day : historyDays.findByUserId(userId)) {
            if (matches(day.getTheme(), themeKey) && matches(day.getCategory(), categoryKey)) {
                day.setCategory("");
            }
        }
    }

    private boolean matches(String stored, String wantedKey) {
        String label = clean(stored);
        return !label.isEmpty() && wantedKey.equals(key(label));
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
