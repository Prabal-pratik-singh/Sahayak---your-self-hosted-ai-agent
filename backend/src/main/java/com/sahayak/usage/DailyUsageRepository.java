package com.sahayak.usage;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;

public interface DailyUsageRepository extends JpaRepository<DailyUsage, Long> {

    Optional<DailyUsage> findByUserIdAndDay(Long userId, LocalDate day);

    /**
     * Increments in the database rather than read-modify-write, so two messages
     * sent at the same moment can't both read the same count and each store
     * "one more" — which would hand out a free extra message every time.
     */
    @Modifying
    @Query("update DailyUsage u set u.used = u.used + 1 where u.userId = :userId and u.day = :day")
    int increment(@Param("userId") Long userId, @Param("day") LocalDate day);

    void deleteByDayBefore(LocalDate day);
}
