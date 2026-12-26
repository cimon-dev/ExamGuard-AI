package com.examguard.modules.organization.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "class_students")
public class ClassStudentEntity {

    @EmbeddedId
    private ClassStudentId id;

    @Column(name = "enrolled_at", nullable = false)
    private Instant enrolledAt;

    @Column(nullable = false, length = 24)
    private String status = "ACTIVE";

    public ClassStudentId getId() { return id; }
    public void setId(ClassStudentId id) { this.id = id; }
    public Instant getEnrolledAt() { return enrolledAt; }
    public void setEnrolledAt(Instant enrolledAt) { this.enrolledAt = enrolledAt; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
}

