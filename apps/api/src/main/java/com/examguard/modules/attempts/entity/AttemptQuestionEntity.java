package com.examguard.modules.attempts.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.UUID;

@Entity
@Table(name = "attempt_questions")
public class AttemptQuestionEntity {

    @Id
    private UUID id;

    @Column(name = "attempt_id", nullable = false)
    private UUID attemptId;

    @Column(name = "exam_version_question_id", nullable = false)
    private UUID examVersionQuestionId;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "option_order_json", nullable = false, columnDefinition = "jsonb")
    private String optionOrderJson;

    @Column(name = "marked_for_review", nullable = false)
    private boolean markedForReview = false;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getAttemptId() { return attemptId; }
    public void setAttemptId(UUID attemptId) { this.attemptId = attemptId; }
    public UUID getExamVersionQuestionId() { return examVersionQuestionId; }
    public void setExamVersionQuestionId(UUID examVersionQuestionId) { this.examVersionQuestionId = examVersionQuestionId; }
    public int getDisplayOrder() { return displayOrder; }
    public void setDisplayOrder(int displayOrder) { this.displayOrder = displayOrder; }
    public String getOptionOrderJson() { return optionOrderJson; }
    public void setOptionOrderJson(String optionOrderJson) { this.optionOrderJson = optionOrderJson; }
    public boolean isMarkedForReview() { return markedForReview; }
    public void setMarkedForReview(boolean markedForReview) { this.markedForReview = markedForReview; }
}

