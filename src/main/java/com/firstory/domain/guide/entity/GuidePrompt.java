package com.firstory.domain.guide.entity;

import com.firstory.domain.generation.entity.StoryVersion;
import com.firstory.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;

/**
 * 읽는 중간에 보여 주는 대화 질문. 버전마다 seq 순서 (가이드의 나머지 칸은 StoryVersion).
 * AI 결과(04-guide.json)에서는 질문 본문 필드명이 text다. 매핑은 DTO에서 한다.
 */
@Getter
@Entity
@Table(name = "guide_prompts",
        uniqueConstraints = @UniqueConstraint(columnNames = {"version_id", "seq"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GuidePrompt extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "version_id", nullable = false)
    private StoryVersion version;

    @Column(nullable = false)
    private int seq;

    @Column(name = "after_page", nullable = false)
    private int afterPage;

    @Column(nullable = false, columnDefinition = "text")
    private String question;

    @Column(length = 50)
    private String purpose;

    @Column(name = "parent_hint", columnDefinition = "text")
    private String parentHint;

    @Column(name = "scene_note", columnDefinition = "text")
    private String sceneNote;

    private GuidePrompt(StoryVersion version, int seq, int afterPage, String question, String purpose,
                        String parentHint, String sceneNote) {
        if (afterPage < 1) {
            throw new IllegalArgumentException("질문 위치는 1쪽 이상이어야 해요: " + afterPage);
        }
        this.version = Objects.requireNonNull(version);
        this.seq = seq;
        this.afterPage = afterPage;
        this.question = Objects.requireNonNull(question);
        this.purpose = purpose;
        this.parentHint = parentHint;
        this.sceneNote = sceneNote;
    }

    public static GuidePrompt create(StoryVersion version, int seq, int afterPage, String question, String purpose,
                                     String parentHint, String sceneNote) {
        return new GuidePrompt(version, seq, afterPage, question, purpose, parentHint, sceneNote);
    }
}
