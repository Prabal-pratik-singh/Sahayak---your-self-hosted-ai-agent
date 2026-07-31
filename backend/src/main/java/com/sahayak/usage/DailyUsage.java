package com.sahayak.usage;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.LocalDate;

/**
 * How many shared-pool messages one user has spent on one day.
 *
 * Stored rather than kept in memory on purpose: the server restarts every time
 * it is updated, and an allowance that silently resets on each deploy is not an
 * allowance.
 */
@Entity
@Table(name = "daily_usage", uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "day"}))
public class DailyUsage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    /** Calendar day in the server's timezone, so "resets at midnight" means what users expect. */
    @Column(nullable = false)
    private LocalDate day;

    @Column(nullable = false)
    private int used;

    public Long getId() {
        return id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public LocalDate getDay() {
        return day;
    }

    public void setDay(LocalDate day) {
        this.day = day;
    }

    public int getUsed() {
        return used;
    }

    public void setUsed(int used) {
        this.used = used;
    }
}
