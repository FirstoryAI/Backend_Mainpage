package com.firstory.domain.reading.repository;

import com.firstory.domain.reading.entity.DialogueAction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface DialogueActionRepository extends JpaRepository<DialogueAction, Long> {

    Optional<DialogueAction> findBySessionIdAndPromptId(Long sessionId, Long promptId);
}
