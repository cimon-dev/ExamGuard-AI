package com.examguard.modules.questions.entity;

import jakarta.persistence.*;
import java.util.UUID;

@Entity
@Table(name = "question_tags")
public class QuestionTagEntity {

    @Id
    private UUID id;

    @Column(name = "question_id", nullable = false)
    private UUID questionId;

    @Column(name = "tag_name", nullable = false, length = 64)
    private String tagName;

    public UUID getId() { return id; }
    public void setId(UUID id) { this.id = id; }
    public UUID getQuestionId() { return questionId; }
    public void setQuestionId(UUID questionId) { this.questionId = questionId; }
    public String getTagName() { return tagName; }
    public void setTagName(String tagName) { this.tagName = tagName; }
}

