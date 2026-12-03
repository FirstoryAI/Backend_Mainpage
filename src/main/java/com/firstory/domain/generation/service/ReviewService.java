package com.firstory.domain.generation.service;

import com.firstory.domain.generation.dto.ApproveRequest;
import com.firstory.domain.generation.dto.ApproveResponse;
import com.firstory.domain.generation.dto.GenerationStatusResponse;
import com.firstory.domain.generation.dto.PreviewResponse;
import com.firstory.domain.generation.dto.RegenerateRequest;
import com.firstory.domain.generation.dto.SoundWordPositionsRequest;
import com.firstory.domain.generation.dto.TextBlockPositionsRequest;
import com.firstory.domain.generation.dto.VersionResponse;
import com.firstory.domain.generation.entity.GenerationRun;
import com.firstory.domain.generation.entity.PageSoundWord;
import com.firstory.domain.generation.entity.PageTextBlock;
import com.firstory.domain.generation.entity.RegenerateScope;
import com.firstory.domain.generation.entity.RunStatus;
import com.firstory.domain.generation.entity.RunTrigger;
import com.firstory.domain.generation.entity.StoryFeedback;
import com.firstory.domain.generation.entity.StoryFiles;
import com.firstory.domain.generation.entity.StoryPage;
import com.firstory.domain.generation.entity.StoryVersion;
import com.firstory.domain.generation.repository.GenerationRunRepository;
import com.firstory.domain.generation.repository.StoryFeedbackRepository;
import com.firstory.domain.generation.repository.StoryPageRepository;
import com.firstory.domain.generation.repository.StoryVersionRepository;
import com.firstory.domain.safety.entity.SafetyOutcome;
import com.firstory.domain.safety.entity.SafetySource;
import com.firstory.domain.safety.service.SafetyGuard;
import com.firstory.domain.story.dto.StoryStepResponse;
import com.firstory.domain.story.entity.Story;
import com.firstory.domain.story.entity.StoryInput;
import com.firstory.domain.story.entity.StoryStatus;
import com.firstory.domain.story.service.BlockedTopics;
import com.firstory.domain.story.service.StoryLoader;
import com.firstory.global.ai.AiClient;
import com.firstory.global.config.FirstoryProperties;
import com.firstory.global.entity.CustomText;
import com.firstory.global.error.BusinessException;
import com.firstory.global.error.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 부모 검토 (REV-01~04): 미리보기, 다시 만들기, 버전 목록과 전환, 확정, 실패 후 다시 시도.
 * <p>
 * 버전은 지우지 않는다. 버전 전환은 Story.currentVersion만 바꾸고 AI를 부르지 않으며 다시 만들기 횟수에 넣지 않는다.
 * 다시 시도도 다시 만들기 횟수에 넣지 않는다.
 * AI를 부르는 메서드는 ① 조회·검증 → ② 트랜잭션 밖에서 AI 호출 → ③ 새 트랜잭션으로 저장. AI가 실패하면 ③을 하지 않는다.
 */
@Slf4j
@Service
public class ReviewService {

    static final int FEEDBACK_MAX_LENGTH = 300;

    private static final Set<StoryStatus> REVIEWING = EnumSet.of(StoryStatus.REVIEWING);
    private static final Set<StoryStatus> PREVIEWABLE = EnumSet.of(StoryStatus.REVIEWING, StoryStatus.COMPLETED);

    private final StoryLoader loader;
    private final GenerationRunRepository runRepository;
    private final StoryVersionRepository versionRepository;
    private final StoryPageRepository pageRepository;
    private final StoryFeedbackRepository feedbackRepository;
    private final GenerationService generationService;
    private final SafetyGuard safetyGuard;
    private final BlockedTopics blockedTopics;
    private final AiClient aiClient;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final int maxRegenerations;
    private final int pageCount;

    public ReviewService(StoryLoader loader, GenerationRunRepository runRepository,
                         StoryVersionRepository versionRepository, StoryPageRepository pageRepository,
                         StoryFeedbackRepository feedbackRepository, GenerationService generationService, SafetyGuard safetyGuard,
                         BlockedTopics blockedTopics, AiClient aiClient,
                         TransactionTemplate transactionTemplate, Clock clock, FirstoryProperties properties) {
        this.loader = loader;
        this.runRepository = runRepository;
        this.versionRepository = versionRepository;
        this.pageRepository = pageRepository;
        this.feedbackRepository = feedbackRepository;
        this.generationService = generationService;
        this.safetyGuard = safetyGuard;
        this.blockedTopics = blockedTopics;
        this.aiClient = aiClient;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.maxRegenerations = properties.policy().maxRegenerations();
        this.pageCount = properties.story().pageCount();
    }

    @Transactional(readOnly = true)
    public PreviewResponse preview(Long userId, Long storyId) {
        Story story = loader.findEditable(userId, storyId, PREVIEWABLE);
        return previewOf(story);
    }

    /**
     * 다시 만들기 (REV-02). 메모가 있으면 위기 신호를 먼저 검사한다. 다시 쓰기 안내면 다시 만들지 않고 횟수도 그대로다.
     */
    public StoryStepResponse regenerate(Long userId, Long storyId, RegenerateRequest request) {
        RegenerateScope scope = request.scope();
        List<Integer> pages = targetPages(scope, request.pages());
        String feedback = feedback(request.feedback());

        // ①
        Prepared prepared = transactionTemplate.execute(status -> {
            Story story = loader.findEditable(userId, storyId, REVIEWING);
            StoryInput input = loader.input(story);
            blockedTopics.requireOpen(input.getSituationCategory());   // 막기 전에 만든 동화
            if (regenerations(story) >= maxRegenerations) {
                throw new BusinessException(ErrorCode.REGENERATION_LIMIT_REACHED);
            }
            StoryVersion current = currentVersion(story);
            return new Prepared(story, current.getId(), current.getCheckpointId(), generationService.nextRunNo(story),
                    input.isToneRequired());
        });
        Story story = prepared.story();

        // ② 메모의 위기 신호 (기록과 차단은 SafetyGuard가 자기 트랜잭션에서 한다)
        SafetyOutcome outcome = null;
        if (feedback != null) {
            outcome = safetyGuard.check(story, SafetySource.REGEN_FEEDBACK, List.of(feedback), null, null);
            if (!outcome.canContinue()) {
                StoryStatus status = outcome.isBlocked() ? StoryStatus.BLOCKED : story.getStatus();
                return StoryStepResponse.of(storyId, status, false, outcome, prepared.toneRequired());
            }
        }

        // ③ AI가 실패하면 실행도 횟수도 저장하지 않는다
        UUID runId = UUID.randomUUID();
        aiClient.regenerate(story.getThreadId(), scope, pages, feedback, prepared.baseCheckpointId(), runId,
                prepared.runNo(), StoryFiles.runPrefix(story.getId(), prepared.runNo()));

        // ④
        SafetyOutcome checked = outcome;
        return transactionTemplate.execute(status -> {
            Story locked = loader.lockUnchanged(story);
            StoryVersion base = currentVersion(locked);
            if (!base.getId().equals(prepared.baseVersionId())) {
                throw new BusinessException(ErrorCode.INVALID_STATUS_TRANSITION);
            }
            locked.requestRegeneration(regenerations(locked), maxRegenerations);
            runRepository.save(GenerationRun.start(locked, prepared.runNo(), RunTrigger.REGENERATE, scope, base, pages,
                    feedback));
            return StoryStepResponse.of(locked.getId(), locked.getStatus(), true, checked,
                    loader.input(locked).isToneRequired());
        });
    }

    @Transactional(readOnly = true)
    public List<VersionResponse> versions(Long userId, Long storyId) {
        Story story = loader.findOwned(userId, storyId);
        Long currentId = story.getCurrentVersion() == null ? null : story.getCurrentVersion().getId();
        return versionRepository.findAllByStoryIdOrderByVersionNoAsc(story.getId()).stream()
                .map(version -> VersionResponse.of(version, currentId))
                .toList();
    }

    /**
     * 버전 전환 (되돌리기, 앞으로 가기). AI를 부르지 않고 다시 만들기 횟수도 바꾸지 않는다.
     */
    @Transactional
    public PreviewResponse showVersion(Long userId, Long storyId, Long versionId) {
        Story story = loader.findEditable(userId, storyId, REVIEWING);
        StoryVersion version = versionRepository.findByIdAndStoryId(versionId, story.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.VERSION_NOT_FOUND));
        story.showVersion(version);
        return previewOf(story);
    }

    /**
     * 미리보기에서 부모가 옮긴 의성어·의태어 조각 자리를 저장한다 (#100). REVIEWING에서만, 그 버전의 그 쪽에만 남는다.
     * 미리보기·함께 읽기는 같은 쪽 행을 읽어서 확정한 뒤에도 옮긴 자리가 그대로 보인다.
     * 동화를 잠가 읽어서 같은 때 들어온 확정과 겹치지 않는다.
     *
     * @return 옮긴 뒤의 soundWord
     */
    @Transactional
    public PageSoundWord moveSoundWord(Long userId, Long storyId, Long versionId, int pageNo,
                                       SoundWordPositionsRequest request) {
        StoryPage page = reviewingPage(userId, storyId, versionId, pageNo);
        PageSoundWord current = page.getSoundWord();
        if (current == null) {
            throw new BusinessException(ErrorCode.SOUND_WORD_NOT_FOUND);
        }
        Map<Integer, double[]> moved = new HashMap<>();
        for (SoundWordPositionsRequest.Piece piece : request.pieces()) {
            // 같은 조각을 두 번 보냈거나 없는 조각 순번이면 받지 않는다
            if (piece.index() >= current.pieces().size()
                    || moved.put(piece.index(), new double[]{piece.x(), piece.y()}) != null) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED);
            }
        }
        PageSoundWord next = current.withPositions(moved);
        page.moveSoundWord(next);
        return next;
    }

    /**
     * 미리보기에서 부모가 옮긴 줄거리 글 덩어리 자리를 저장한다 (#102). REVIEWING에서만, 그 버전의 그 쪽에만 남는다.
     * 의성어 자리(#100)와 같은 방식: 같은 쪽 행의 text_blocks x·y만 덮어써 미리보기·함께 읽기(확정 뒤 포함)에 그대로 나온다.
     *
     * @return 옮긴 뒤의 textBlocks
     */
    @Transactional
    public List<PageTextBlock> moveTextBlocks(Long userId, Long storyId, Long versionId, int pageNo,
                                              TextBlockPositionsRequest request) {
        StoryPage page = reviewingPage(userId, storyId, versionId, pageNo);
        List<PageTextBlock> current = page.getTextBlocks();
        if (current == null || current.isEmpty()) {
            throw new BusinessException(ErrorCode.TEXT_BLOCKS_NOT_FOUND);
        }
        Map<Integer, double[]> moved = new HashMap<>();
        for (TextBlockPositionsRequest.Block block : request.blocks()) {
            // 같은 덩어리를 두 번 보냈거나 없는 덩어리 순번이면 받지 않는다
            if (block.index() >= current.size()
                    || moved.put(block.index(), new double[]{block.x(), block.y()}) != null) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED);
            }
        }
        List<PageTextBlock> next = PageTextBlock.withPositions(current, moved);
        page.moveTextBlocks(next);
        return next;
    }

    /**
     * 자리 옮기기(#100, #102)가 바꿀 쪽 행. 동화를 잠가 읽어서 같은 때 들어온 확정과 겹치지 않는다.
     */
    private StoryPage reviewingPage(Long userId, Long storyId, Long versionId, int pageNo) {
        Story story = loader.findEditableForUpdate(userId, storyId, REVIEWING);
        StoryVersion version = versionRepository.findByIdAndStoryId(versionId, story.getId())
                .orElseThrow(() -> new BusinessException(ErrorCode.VERSION_NOT_FOUND));
        if (pageNo < 1 || pageNo > pageCount) {
            throw new BusinessException(ErrorCode.PAGE_OUT_OF_RANGE);
        }
        return pageRepository.findByVersionIdAndPageNo(version.getId(), pageNo)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAGE_OUT_OF_RANGE));
    }

    /**
     * 확정 (REV-04). Spring이 기준이라 먼저 저장한다. AI 쪽 정리(approve)가 실패해도 확정은 그대로 둔다.
     * 확정 때는 알림을 보내지 않는다 (PRD 33).
     * <p>
     * 피드백이 있으면 확정과 같은 트랜잭션에 저장한다. 저장이 실패하면 확정도 되지 않는다.
     * 동화를 잠가 읽어서 같은 동화에 확정이 동시에 들어와도 두 번째는 INVALID_STATUS_TRANSITION이고 피드백은 하나다.
     *
     * @param feedback 확정 전 피드백. null이면 확정만 한다
     */
    public ApproveResponse approve(Long userId, Long storyId, ApproveRequest.Feedback feedback) {
        Story story = transactionTemplate.execute(status -> {
            Story found = loader.findEditableForUpdate(userId, storyId, REVIEWING);
            found.confirm(clock.instant());
            if (feedback != null) {
                feedbackRepository.save(StoryFeedback.record(found, found.getCurrentVersion(),
                        feedback.situationReflection(), feedback.storySatisfaction(), feedback.readingIntent(),
                        feedback.comment()));
            }
            return found;
        });
        try {
            aiClient.approve(story.getThreadId());
        } catch (RuntimeException e) {
            log.warn("AI 쪽 확정 정리에 실패했어요. 동화 확정은 그대로 둬요: story_id={}, cause={}", storyId,
                    e instanceof BusinessException be ? be.getErrorCode() : e.getClass().getSimpleName());
        }
        return new ApproveResponse(story.getId(), story.getStatus(), story.getConfirmedAt());
    }

    /**
     * 실패 후 다시 시도 (ST-03). 마지막 실패 실행과 같은 범위, 쪽, 기준 버전으로 새 실행(RETRY)을 만든다.
     * 다시 만들기 횟수에 넣지 않는다.
     * <p>
     * 결과 위기 신호(OUTPUT_UNSAFE)로 실패한 경우 AI 그래프는 부모 검토(parent_review)에서 멈춰 있어 retry가 409다.
     * 그래서 AiClient.regenerate를 부른다: 실패한 실행의 범위(첫 생성 ALL이면 CHARACTER_STORY)와 쪽,
     * 메모 없음, 기준은 실패한 실행의 기준 버전 checkpointId (첫 생성이라 없으면 null, AI는 현재 상태에서 다시 만든다).
     * 그 외 실패(AI 오류, TIMEOUT 등)는 AiClient.retry.
     */
    public GenerationStatusResponse retry(Long userId, Long storyId) {
        // ①
        RetryPlan plan = transactionTemplate.execute(status -> {
            Story story = loader.findEditable(userId, storyId, EnumSet.of(StoryStatus.FAILED));
            blockedTopics.requireOpen(loader.input(story).getSituationCategory());   // 막기 전에 만든 동화
            GenerationRun last = runRepository.findTopByStoryIdOrderByRunNoDesc(story.getId())
                    .filter(run -> run.getStatus() == RunStatus.FAILED)
                    .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_STATUS_TRANSITION));
            StoryVersion base = last.getBaseVersion();
            return new RetryPlan(story, last.getRunNo() + 1, last.getScope(), List.copyOf(last.getTargetPages()),
                    base == null ? null : base.getId(), base == null ? null : base.getCheckpointId(),
                    last.getFeedback(), GenerationResultRecorder.OUTPUT_UNSAFE.equals(last.getErrorCode()));
        });
        Story story = plan.story();
        UUID runId = UUID.randomUUID();
        String outputPrefix = StoryFiles.runPrefix(story.getId(), plan.runNo());
        // ②
        if (plan.afterUnsafeOutput()) {
            RegenerateScope scope = plan.scope() == RegenerateScope.ALL ? RegenerateScope.CHARACTER_STORY : plan.scope();
            aiClient.regenerate(story.getThreadId(), scope, plan.targetPages(), null, plan.baseCheckpointId(), runId,
                    plan.runNo(), outputPrefix);
        } else {
            aiClient.retry(story.getThreadId(), runId, plan.runNo(), outputPrefix);
        }
        // ③
        return transactionTemplate.execute(status -> {
            Story locked = loader.lockUnchanged(story);
            StoryVersion base = plan.baseVersionId() == null ? null
                    : versionRepository.getReferenceById(plan.baseVersionId());
            GenerationRun run = runRepository.save(GenerationRun.start(locked, plan.runNo(), RunTrigger.RETRY,
                    plan.scope(), base, plan.targetPages(), plan.feedback()));
            locked.retry();
            return GenerationStatusResponse.of(locked, run);
        });
    }

    private PreviewResponse previewOf(Story story) {
        StoryVersion version = currentVersion(story);
        return PreviewResponse.of(story, version, pageRepository.findAllByVersionIdOrderByPageNoAsc(version.getId()),
                (int) Math.max(0, maxRegenerations - regenerations(story)));
    }

    // 다시 만들기 횟수 = REGENERATE 실행 수 (다시 시도 RETRY와 버전 전환은 세지 않는다)
    private long regenerations(Story story) {
        return runRepository.countByStoryIdAndTriggerType(story.getId(), RunTrigger.REGENERATE);
    }

    private static StoryVersion currentVersion(Story story) {
        StoryVersion version = story.getCurrentVersion();
        if (version == null) {
            throw new BusinessException(ErrorCode.VERSION_NOT_FOUND);
        }
        return version;
    }

    /**
     * IMAGES는 1~page-count 안의 중복 없는 쪽(비면 전체). 다른 범위에 쪽을 보내면 INVALID_PAGE_SELECTION.
     * 검사를 지난 쪽 번호에는 null이 없다.
     */
    private List<Integer> targetPages(RegenerateScope scope, List<Integer> pages) {
        if (scope == RegenerateScope.ALL) {
            throw new BusinessException(ErrorCode.VALIDATION_FAILED);
        }
        List<Integer> requested = pages == null ? List.of() : pages;
        if (scope != RegenerateScope.IMAGES) {
            if (!requested.isEmpty()) {
                throw new BusinessException(ErrorCode.INVALID_PAGE_SELECTION);
            }
            return List.of();
        }
        Set<Integer> seen = new HashSet<>();
        for (Integer page : requested) {
            if (page == null || page < 1 || page > pageCount || !seen.add(page)) {
                throw new BusinessException(ErrorCode.INVALID_PAGE_SELECTION);
            }
        }
        return requested.stream().sorted().toList();
    }

    private static String feedback(String raw) {
        String feedback = CustomText.strip(raw);
        if (feedback != null && feedback.codePointCount(0, feedback.length()) > FEEDBACK_MAX_LENGTH) {
            throw new BusinessException(ErrorCode.FEEDBACK_TOO_LONG);
        }
        return feedback;
    }

    private record Prepared(Story story, Long baseVersionId, String baseCheckpointId, int runNo,
                            boolean toneRequired) {
    }

    /**
     * @param afterUnsafeOutput 마지막 실패가 결과 위기 신호(OUTPUT_UNSAFE)인지
     */
    private record RetryPlan(Story story, int runNo, RegenerateScope scope, List<Integer> targetPages,
                             Long baseVersionId, String baseCheckpointId, String feedback,
                             boolean afterUnsafeOutput) {
    }
}
