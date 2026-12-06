package com.orbit.planner.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import org.hibernate.annotations.DynamicUpdate;

@Entity
@DynamicUpdate
@Table(name = "orbit_subject_day", uniqueConstraints = @UniqueConstraint(name = "uk_subject_day", columnNames = {"user_id", "week_number", "day_index"}))
public class SubjectDay {
    public static final double DEFAULT_TARGET_SECONDS = 3 * 60 * 60;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "week_number", nullable = false)
    private int weekNumber;

    @Column(name = "day_index", nullable = false)
    private int dayIndex;

    @Column(nullable = false, length = 4000)
    private String theme = "";

    @Column(nullable = false, length = 80)
    private String category = "";

    @Column(name = "elapsed_seconds", nullable = false)
    private double elapsedSeconds;

    @Column(name = "kept_seconds", nullable = false)
    private double keptSeconds;

    @Column(name = "target_seconds", nullable = false)
    private double targetSeconds = DEFAULT_TARGET_SECONDS;

    @Column(nullable = false)
    private boolean running;

    @Column(name = "running_since")
    private Instant runningSince;

    @Column(nullable = false)
    private boolean completed;

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public int getWeekNumber() {
        return weekNumber;
    }

    public void setWeekNumber(int weekNumber) {
        this.weekNumber = weekNumber;
    }

    public int getDayIndex() {
        return dayIndex;
    }

    public void setDayIndex(int dayIndex) {
        this.dayIndex = dayIndex;
    }

    public String getTheme() {
        return theme == null ? "" : theme;
    }

    public void setTheme(String theme) {
        this.theme = theme == null ? "" : theme;
    }

    public String getCategory() {
        return category == null ? "" : category;
    }

    public void setCategory(String category) {
        this.category = category == null ? "" : category;
    }

    public double getElapsedSeconds() {
        return elapsedSeconds;
    }

    public void setElapsedSeconds(double elapsedSeconds) {
        this.elapsedSeconds = elapsedSeconds;
    }

    public double getKeptSeconds() {
        return keptSeconds;
    }

    public void setKeptSeconds(double keptSeconds) {
        this.keptSeconds = Math.max(0, keptSeconds);
    }

    public double getTargetSeconds() {
        return targetSeconds > 0 ? targetSeconds : DEFAULT_TARGET_SECONDS;
    }

    public void setTargetSeconds(double targetSeconds) {
        this.targetSeconds = targetSeconds;
    }

    public boolean isRunning() {
        return running;
    }

    public void setRunning(boolean running) {
        this.running = running;
    }

    public Instant getRunningSince() {
        return runningSince;
    }

    public void setRunningSince(Instant runningSince) {
        this.runningSince = runningSince;
    }

    public boolean isCompleted() {
        return completed;
    }

    public void setCompleted(boolean completed) {
        this.completed = completed;
    }
}
