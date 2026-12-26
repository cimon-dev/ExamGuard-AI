package com.examguard.modules.exams.entity;

import jakarta.persistence.*;

import java.util.UUID;

@Entity
@Table(name = "exam_question_options")
public class ExamQuestionOptionEntity {

    @Id
    private UUID id;

    @Column(name = "exam_version_question_id", nullable = false)
    private UUID examVersionQuestionId;

    @Column(name = "source_option_id", nullable = false)
    private UUID sourceOptionId;

    @Column(name = "label_snapshot", nullable = false)
    private String labelSnapshot;

    @Column(name = "is_correct", nullable = false)
    private boolean correct;

    @Column(name = "display_order", nullable = false)
    private int displayOrder;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getExamVersionQuestionId() { return examVersionQuestionId; }
    public void setExamVersionQuestionId(UUID examVersionQuestionId) { this.examVersionQuestionId = examVersionQuestionId; }
    public UUID getSourceOptionId() { return sourceOptionId; }
    public void setSourceOptionId(UUID sourceOptionId) { this.sourceOptionId = sourceOptionId; }
    public String getLabelSnapshot() { return labelSnapshot; }
    public void setLabelSnapshot(String labelSnapshot) { this.labelSnapshot = labelSnapshot; }
    public boolean isCorrect() { return correct; }
    public void setCorrect(boolean correct) { this.correct = correct; }
    public int getDisplayOrder() { return displayOrder; }
    public void setDisplayOrder(int displayOrder) { this.displayOrder = displayOrder; }
}

