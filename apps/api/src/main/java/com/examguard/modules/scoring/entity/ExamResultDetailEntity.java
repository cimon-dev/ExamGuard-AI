package com.examguard.modules.scoring.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "exam_result_details")
public class ExamResultDetailEntity {

    @Id
    private UUID id;

    @Column(name = "result_id", nullable = false)
    private UUID resultId;

    @Column(name = "exam_version_question_id", nullable = false)
    private UUID examVersionQuestionId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "selected_option_ids_json", nullable = false, columnDefinition = "jsonb")
    private String selectedOptionIdsJson = "[]";

    @Column(name = "is_correct", nullable = false)
    private boolean correct = false;

    @Column(name = "earned_points", nullable = false, precision = 6, scale = 2)
    private BigDecimal earnedPoints = BigDecimal.ZERO;

    @Column(name = "max_points", nullable = false, precision = 6, scale = 2)
    private BigDecimal maxPoints = BigDecimal.ZERO;

    @Column(name = "grading_note", length = 255)
    private String gradingNote;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getResultId() { return resultId; }
    public void setResultId(UUID resultId) { this.resultId = resultId; }
    public UUID getExamVersionQuestionId() { return examVersionQuestionId; }
    public void setExamVersionQuestionId(UUID examVersionQuestionId) { this.examVersionQuestionId = examVersionQuestionId; }
    public String getSelectedOptionIdsJson() { return selectedOptionIdsJson; }
    public void setSelectedOptionIdsJson(String selectedOptionIdsJson) { this.selectedOptionIdsJson = selectedOptionIdsJson; }
    public boolean isCorrect() { return correct; }
    public void setCorrect(boolean correct) { this.correct = correct; }
    public BigDecimal getEarnedPoints() { return earnedPoints; }
    public void setEarnedPoints(BigDecimal earnedPoints) { this.earnedPoints = earnedPoints; }
    public BigDecimal getMaxPoints() { return maxPoints; }
    public void setMaxPoints(BigDecimal maxPoints) { this.maxPoints = maxPoints; }
    public String getGradingNote() { return gradingNote; }
    public void setGradingNote(String gradingNote) { this.gradingNote = gradingNote; }
}

