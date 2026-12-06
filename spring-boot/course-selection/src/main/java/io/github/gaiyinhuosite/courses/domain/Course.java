package io.github.gaiyinhuosite.courses.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "courses")
public class Course {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 16)
    private String code;

    @Column(nullable = false, length = 80)
    private String title;

    @Column(nullable = false)
    private int credits;

    @Column(nullable = false)
    private int capacity;

    @Column(nullable = false, length = 8)
    private String timeSlot;

    protected Course() {
    }

    public Course(String code, String title, int credits, int capacity, String timeSlot) {
        this.code = code;
        this.title = title;
        this.credits = credits;
        this.capacity = capacity;
        this.timeSlot = timeSlot;
    }

    public Long getId() {
        return id;
    }

    public String getCode() {
        return code;
    }

    public String getTitle() {
        return title;
    }

    public int getCredits() {
        return credits;
    }

    public int getCapacity() {
        return capacity;
    }

    public String getTimeSlot() {
        return timeSlot;
    }
}
