package com.firstory.domain.generation.controller;

import com.firstory.domain.generation.entity.RegenerateScope;
import com.firstory.domain.generation.service.GenerationPoller;
import com.firstory.global.ai.FakeAiClient;
import com.firstory.support.Browser;
import com.firstory.support.IntegrationTest;
import com.firstory.support.StoryFlow;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 미리보기에서 옮긴 줄거리 글 덩어리 자리 (#102). 가짜 AI는 쪽마다 덩어리 하나(그 쪽 글 첫 문장, x 5, y는 3·6·9쪽 7, 나머지 80,
 * DARK)이고, [[PAGE_FAIL]]이면 5쪽 그림이 실패해 덩어리가 없다.
 */
class TextBlockPositionsIntegrationTest extends IntegrationTest {

    @Autowired
    GenerationPoller poller;

    @Test
    void 옮긴_덩어리의_자리만_바뀌고_미리보기와_확정_뒤_읽기에_그대로_나온다() throws Exception {
        Browser parent = signUp(newEmail());
        long id = StoryFlow.reviewing(parent, poller);
        long versionId = currentVersionId(parent, id);
        String paragraph = JsonPath.read(preview(parent, id), "$.pages[1].textBlocks[0].paragraphs[0][0]");

        parent.put(positions(id, versionId, 2), """
                {"blocks": [{"index": 0, "x": 12.5, "y": 60.0}]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].x").value(12.5))
                .andExpect(jsonPath("$[0].y").value(60.0))
                .andExpect(jsonPath("$[0].paragraphs[0][0]").value(paragraph))
                .andExpect(jsonPath("$[0].color").value("DARK"));

        parent.get(StoryFlow.url(id) + "/preview")
                .andExpect(jsonPath("$.pages[1].textBlocks[0].x").value(12.5))
                .andExpect(jsonPath("$.pages[1].textBlocks[0].y").value(60.0))
                // 다른 쪽은 그대로
                .andExpect(jsonPath("$.pages[2].textBlocks[0].x").value(5.0))
                .andExpect(jsonPath("$.pages[2].textBlocks[0].y").value(7.0));

        parent.post(StoryFlow.url(id) + "/approve", null).andExpect(status().isOk());
        parent.get(StoryFlow.url(id) + "/book")
                .andExpect(jsonPath("$.pages[1].textBlocks[0].x").value(12.5))
                .andExpect(jsonPath("$.pages[1].textBlocks[0].y").value(60.0))
                .andExpect(jsonPath("$.pages[1].textBlocks[0].paragraphs[0][0]").value(paragraph));

        // 확정 뒤에는 옮길 수 없다
        parent.put(positions(id, versionId, 2), """
                {"blocks": [{"index": 0, "x": 10, "y": 10}]}""")
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    }

    @Test
    void 버전마다_따로_남고_글_다시_만들기는_AI가_새로_정한_자리다() throws Exception {
        Browser parent = signUp(newEmail());
        long id = StoryFlow.reviewing(parent, poller);
        long first = currentVersionId(parent, id);
        parent.put(positions(id, first, 2), """
                {"blocks": [{"index": 0, "x": 12.5, "y": 60}]}""").andExpect(status().isOk());

        parent.post(StoryFlow.url(id) + "/regenerate", """
                {"scope": "%s"}""".formatted(RegenerateScope.TEXT)).andExpect(status().isAccepted());
        for (int i = 0; i < 4; i++) {
            poller.pollOnce();
        }
        long second = currentVersionId(parent, id);
        assertThat(second).isNotEqualTo(first);
        parent.get(StoryFlow.url(id) + "/preview")
                .andExpect(jsonPath("$.pages[1].textBlocks[0].x").value(5.0))
                .andExpect(jsonPath("$.pages[1].textBlocks[0].y").value(80.0));

        parent.put(StoryFlow.url(id) + "/current-version", """
                {"versionId": %d}""".formatted(first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.pages[1].textBlocks[0].x").value(12.5))
                .andExpect(jsonPath("$.pages[1].textBlocks[0].y").value(60.0));
    }

    @Test
    void 쪽별_그림만_다시는_바꾸지_않은_쪽의_옮긴_자리를_이어받는다() throws Exception {
        Browser parent = signUp(newEmail());
        long id = StoryFlow.reviewing(parent, poller);
        long first = currentVersionId(parent, id);
        parent.put(positions(id, first, 2), """
                {"blocks": [{"index": 0, "x": 12.5, "y": 60}]}""").andExpect(status().isOk());
        parent.put(positions(id, first, 5), """
                {"blocks": [{"index": 0, "x": 20, "y": 20}]}""").andExpect(status().isOk());

        parent.post(StoryFlow.url(id) + "/regenerate", """
                {"scope": "IMAGES", "pages": [5]}""").andExpect(status().isAccepted());
        for (int i = 0; i < 3; i++) {
            poller.pollOnce();
        }

        long second = currentVersionId(parent, id);
        assertThat(second).isNotEqualTo(first);
        parent.get(StoryFlow.url(id) + "/preview")
                // 그림·글이 그대로인 2쪽은 옮긴 자리 그대로
                .andExpect(jsonPath("$.pages[1].textBlocks[0].x").value(12.5))
                .andExpect(jsonPath("$.pages[1].textBlocks[0].y").value(60.0))
                // 다시 그린 5쪽은 AI가 새로 정한 자리
                .andExpect(jsonPath("$.pages[4].textBlocks[0].x").value(5.0))
                .andExpect(jsonPath("$.pages[4].textBlocks[0].y").value(80.0));
    }

    @Test
    void 잘못된_쪽_덩어리_좌표는_막는다() throws Exception {
        Browser parent = signUp(newEmail());
        long id = StoryFlow.reviewing(parent, poller);
        long versionId = currentVersionId(parent, id);

        parent.put(positions(id, versionId, 11), """
                {"blocks": [{"index": 0, "x": 10, "y": 10}]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PAGE_OUT_OF_RANGE"));
        parent.put(positions(id, versionId, 2), """
                {"blocks": [{"index": 1, "x": 10, "y": 10}]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        parent.put(positions(id, versionId, 2), """
                {"blocks": [{"index": 0, "x": 10, "y": 10}, {"index": 0, "x": 20, "y": 20}]}""")
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        parent.put(positions(id, versionId, 2), """
                {"blocks": [{"index": 0, "x": 100.1, "y": 10}]}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        parent.put(positions(id, versionId, 2), """
                {"blocks": [{"index": 0, "x": 10, "y": -1}]}""")
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        parent.put(positions(id, versionId, 2), """
                {"blocks": [{"index": 0, "x": 1, "y": 1}, {"index": 1, "x": 1, "y": 1}, {"index": 2, "x": 1, "y": 1}]}""")
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        parent.put(positions(id, versionId, 2), """
                {"blocks": []}""")
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        parent.put(positions(id, 999_999L, 2), """
                {"blocks": [{"index": 0, "x": 10, "y": 10}]}""")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VERSION_NOT_FOUND"));

        parent.get(StoryFlow.url(id) + "/preview")
                .andExpect(jsonPath("$.pages[1].textBlocks[0].x").value(5.0))
                .andExpect(jsonPath("$.pages[1].textBlocks[0].y").value(80.0));
    }

    @Test
    void 덩어리가_없는_쪽은_옮길_수_없다() throws Exception {
        Browser parent = signUp(newEmail());
        long id = StoryFlow.confirming(parent, "용기를 주고 싶어요 " + FakeAiClient.PAGE_FAIL_MARKER);
        parent.post(StoryFlow.url(id) + "/confirm", null).andExpect(status().isAccepted());
        for (int i = 0; i < StoryFlow.POLLS_TO_REVIEW; i++) {
            poller.pollOnce();
        }
        long versionId = currentVersionId(parent, id);
        parent.get(StoryFlow.url(id) + "/preview")
                .andExpect(jsonPath("$.pages[4].imageStatus").value("FAILED"))
                .andExpect(jsonPath("$.pages[4].textBlocks").doesNotExist());

        parent.put(positions(id, versionId, 5), """
                {"blocks": [{"index": 0, "x": 10, "y": 10}]}""")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TEXT_BLOCKS_NOT_FOUND"));
    }

    @Test
    void 다른_회원의_동화는_찾을_수_없다() throws Exception {
        Browser owner = signUp(newEmail());
        long id = StoryFlow.reviewing(owner, poller);
        long versionId = currentVersionId(owner, id);

        signUp(newEmail()).put(positions(id, versionId, 2), """
                {"blocks": [{"index": 0, "x": 10, "y": 10}]}""")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STORY_NOT_FOUND"));
    }

    private static String preview(Browser browser, long id) throws Exception {
        return browser.get(StoryFlow.url(id) + "/preview").andReturn().getResponse().getContentAsString();
    }

    private long currentVersionId(Browser browser, long id) throws Exception {
        return ((Number) JsonPath.read(preview(browser, id), "$.version.id")).longValue();
    }

    private static String positions(long id, long versionId, int pageNo) {
        return StoryFlow.url(id) + "/versions/" + versionId + "/pages/" + pageNo + "/text-block-positions";
    }
}
