package io.github.gaiyinhuosite.courses.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "students")
public class Student {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 12)
    private String studentNo;

    @Column(nullable = false, length = 40)
    private String name;

    @Column(nullable = false)
    private int maxCredits;

    protected Student() {
    }

    public Student(String studentNo, String name, int maxCredits) {
        this.studentNo = studentNo;
        this.name = name;
        this.maxCredits = maxCredits;
    }

    public Long getId() {
        return id;
    }

    public String getStudentNo() {
        return studentNo;
    }

    public String getName() {
        return name;
    }

    public int getMaxCredits() {
        return maxCredits;
    }
}
