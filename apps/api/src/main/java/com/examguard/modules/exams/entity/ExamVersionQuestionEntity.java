package com.examguard.modules.exams.entity;

import jakarta.persistence.*;

import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "exam_version_questions")
public class ExamVersionQuestionEntity {

    @Id
    private UUID id;

    @Column(name = "exam_version_id", nullable = false)
    private UUID examVersionId;

    @Column(name = "source_question_id", nullable = false)
    private UUID sourceQuestionId;

    @Column(name = "source_question_version_id", nullable = false)
    private UUID sourceQuestionVersionId;

    @Column(name = "content_snapshot", nullable = false)
    private String contentSnapshot;

    @Column(name = "explanation_snapshot")
    private String explanationSnapshot;

    @Column(name = "question_type", nullable = false, length = 32)
    private String questionType;

    @Column(name = "points", nullable = false, precision = 6, scale = 2)
    private BigDecimal points;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    @Column(name = "variant_code", nullable = false, length = 16)
    private String variantCode = "M01";

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getExamVersionId() { return examVersionId; }
    public void setExamVersionId(UUID examVersionId) { this.examVersionId = examVersionId; }
    public UUID getSourceQuestionId() { return sourceQuestionId; }
    public void setSourceQuestionId(UUID sourceQuestionId) { this.sourceQuestionId = sourceQuestionId; }
    public UUID getSourceQuestionVersionId() { return sourceQuestionVersionId; }
    public void setSourceQuestionVersionId(UUID sourceQuestionVersionId) { this.sourceQuestionVersionId = sourceQuestionVersionId; }
    public String getContentSnapshot() { return contentSnapshot; }
    public void setContentSnapshot(String contentSnapshot) { this.contentSnapshot = contentSnapshot; }
    public String getExplanationSnapshot() { return explanationSnapshot; }
    public void setExplanationSnapshot(String explanationSnapshot) { this.explanationSnapshot = explanationSnapshot; }
    public String getQuestionType() { return questionType; }
    public void setQuestionType(String questionType) { this.questionType = questionType; }
    public BigDecimal getPoints() { return points; }
    public void setPoints(BigDecimal points) { this.points = points; }
    public int getDisplayOrder() { return displayOrder; }
    public void setDisplayOrder(int displayOrder) { this.displayOrder = displayOrder; }
    public String getVariantCode() { return variantCode; }
    public void setVariantCode(String variantCode) { this.variantCode = variantCode; }
}

