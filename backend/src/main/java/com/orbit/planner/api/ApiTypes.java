package com.orbit.planner.api;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class ApiTypes {
    private ApiTypes() {
    }

    public record WeekUpdate(LocalDate startDate, LocalDate endDate, String program) {
    }

    public record DayUpdate(String theme, String notes, String category) {
    }

    public record DetailCreate(String text) {
    }

    public record DetailUpdate(String text, Boolean done) {
    }

    public record ElapsedRequest(Double elapsedSeconds, Double targetSeconds) {
    }

    public record RemainingWrite(Double remainingSeconds) {
    }

    public record AuthRequest(String username, String password) {
    }

    public record DetailView(long id, String text, boolean done, int sortOrder) {
    }

    public record DayView(
            int weekNumber,
            int dayIndex,
            String dayName,
            LocalDate date,
            String weekProgram,
            String theme,
            String category,
            String notes,
            double targetSeconds,
            double elapsedSeconds,
            double keptSeconds,
            boolean running,
            Instant runningSince,
            boolean completed,
            Instant serverNow,
            List<DetailView> details
    ) {
    }

    public record BoardDay(
            int weekNumber,
            int dayIndex,
            String dayName,
            LocalDate date,
            String theme,
            String category,
            double targetSeconds,
            double elapsedSeconds,
            boolean running,
            Instant runningSince,
            boolean completed,
            int detailCount
    ) {
    }

    public record WeekSubjectView(String name, List<BoardDay> days) {
    }

    public record WeekView(
            int number,
            LocalDate startDate,
            LocalDate endDate,
            String program,
            List<BoardDay> days,
            WeekSubjectView subject
    ) {
    }

    public record SubjectWrite(String subject) {
    }

    public record SubjectDayView(
            int weekNumber,
            int dayIndex,
            String dayName,
            LocalDate date,
            String subject,
            String theme,
            String category,
            double targetSeconds,
            double elapsedSeconds,
            double keptSeconds,
            boolean running,
            Instant runningSince,
            boolean completed,
            Instant serverNow
    ) {
    }

    public record BoardView(Instant serverNow, List<WeekView> weeks) {
    }

    public record AchievementView(
            int weekNumber,
            int dayIndex,
            String dayName,
            LocalDate date,
            String theme,
            Instant finishedAt
    ) {
    }

    public record HistoryDetailView(String text, boolean done) {
    }

    public record HistoryDayView(
            int dayIndex,
            String dayName,
            LocalDate date,
            String theme,
            String category,
            String notes,
            boolean completed,
            List<HistoryDetailView> details,
            Double remainingSeconds
    ) {
    }

    public record PlanWrite(String theme, String plan) {
    }

    public record ThemeRename(String from, String to) {
    }

    public record StudyLog(String theme, Double seconds, String category) {
    }

    public record CategoryWrite(String theme, String name) {
    }

    public record CheckpointCreate(String theme, String text, String date) {
    }

    public record CheckpointUpdate(String text, Boolean done, String date) {
    }

    public record PlanCheckpointView(long id, String text, boolean done, int sortOrder, LocalDate date) {
    }

    public record CategoryView(long id, String name, double studiedSeconds) {
    }

    public record PlanThemeView(
            String theme,
            String plan,
            int doneCount,
            int openCount,
            double studiedSeconds,
            List<String> days,
            List<PlanCheckpointView> checkpoints,
            List<CategoryView> categories
    ) {
    }

    public record HistoryWeekView(
            int weekNumber,
            LocalDate startDate,
            LocalDate endDate,
            String program,
            List<HistoryDayView> days
    ) {
    }
}
