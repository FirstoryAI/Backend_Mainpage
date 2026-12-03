package com.firstory.domain.reading.dto;

import com.firstory.domain.reading.entity.ReadingSession;

import java.time.Instant;

/**
 * @param lastPage  마지막으로 본 쪽. 0이면 아직 표지
 * @param startedAt 세션을 시작한 시각 (reading_sessions.created_at)
 */
public record ReadingSessionResponse(Long sessionId, int lastPage, Instant startedAt) {

    public static ReadingSessionResponse of(ReadingSession session) {
        return new ReadingSessionResponse(session.getId(), session.getLastPage(), session.getCreatedAt());
    }
}
