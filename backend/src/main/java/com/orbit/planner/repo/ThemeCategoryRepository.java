package com.orbit.planner.repo;

import com.orbit.planner.model.ThemeCategory;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ThemeCategoryRepository extends JpaRepository<ThemeCategory, Long> {
    List<ThemeCategory> findByUserIdOrderByThemeKeyAscSortOrderAscIdAsc(Long userId);

    List<ThemeCategory> findByUserIdAndThemeKeyOrderBySortOrderAscIdAsc(Long userId, String themeKey);

    Optional<ThemeCategory> findByIdAndUserId(Long id, Long userId);

    Optional<ThemeCategory> findByUserIdAndThemeKeyAndCategoryKey(Long userId, String themeKey, String categoryKey);

    @Query("select coalesce(max(c.sortOrder), 0) from ThemeCategory c where c.userId = ?1 and c.themeKey = ?2")
    int maxSortOrder(Long userId, String themeKey);
}
