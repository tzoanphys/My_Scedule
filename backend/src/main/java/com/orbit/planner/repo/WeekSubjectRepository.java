package com.orbit.planner.repo;

import com.orbit.planner.model.WeekSubject;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WeekSubjectRepository extends JpaRepository<WeekSubject, Long> {
    Optional<WeekSubject> findByUserIdAndWeekNumber(Long userId, int weekNumber);

    List<WeekSubject> findByUserId(Long userId);
}
