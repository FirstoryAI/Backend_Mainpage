package com.firstory.domain.safety.entity;

import com.firstory.domain.story.entity.InterviewTurn;
import com.firstory.domain.story.entity.Story;
import com.firstory.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.Objects;

@Getter
@Entity
@Table(name = "safety_flags")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class SafetyFlag extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "story_id", nullable = false)
    private Story story;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SafetySource source;

    // REVISE, CRISIS만 기록한다
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private SafetyLevel level;

    // 인터뷰 답변에서 나온 경우만 채운다
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "interview_turn_id")
    private InterviewTurn interviewTurn;

    // AI가 분류한 값
    @Column(nullable = false, length = 50)
    private String category;

    @Column(name = "ai_reason", columnDefinition = "text")
    private String aiReason;

    private SafetyFlag(Story story, SafetySource source, SafetyLevel level, InterviewTurn interviewTurn,
                       String category, String aiReason) {
        if (level == null || !level.isRecorded()) {
            throw new IllegalArgumentException("위기 신호는 REVISE, CRISIS만 기록해요: " + level);
        }
        this.story = Objects.requireNonNull(story);
        this.source = Objects.requireNonNull(source);
        this.level = level;
        this.interviewTurn = interviewTurn;
        this.category = Objects.requireNonNull(category);
        this.aiReason = aiReason;
    }

    /**
     * 감지 시각은 created_at. 몇 번째인지는 저장하지 않고 센다 (SafetyFlagRepository, 새 ERD V24).
     */
    public static SafetyFlag record(Story story, SafetySource source, SafetyLevel level, InterviewTurn interviewTurn,
                                    String category, String aiReason) {
        return new SafetyFlag(story, source, level, interviewTurn, category, aiReason);
    }
}
