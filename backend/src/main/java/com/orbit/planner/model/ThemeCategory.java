package com.orbit.planner.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(name = "orbit_theme_category", uniqueConstraints = @UniqueConstraint(name = "uk_theme_category", columnNames = {"user_id", "theme_key", "category_key"}))
public class ThemeCategory {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "theme_key", nullable = false, length = 500)
    private String themeKey;

    @Column(name = "category_key", nullable = false, length = 80)
    private String categoryKey;

    @Column(name = "category_label", nullable = false, length = 80)
    private String categoryLabel;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    @Column(name = "logged_seconds", nullable = false)
    private double loggedSeconds;

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getThemeKey() {
        return themeKey;
    }

    public void setThemeKey(String themeKey) {
        this.themeKey = themeKey;
    }

    public String getCategoryKey() {
        return categoryKey;
    }

    public void setCategoryKey(String categoryKey) {
        this.categoryKey = categoryKey;
    }

    public String getCategoryLabel() {
        return categoryLabel;
    }

    public void setCategoryLabel(String categoryLabel) {
        this.categoryLabel = categoryLabel;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(int sortOrder) {
        this.sortOrder = sortOrder;
    }

    public double getLoggedSeconds() {
        return loggedSeconds;
    }

    public void setLoggedSeconds(double loggedSeconds) {
        this.loggedSeconds = Math.max(0, loggedSeconds);
    }
}
