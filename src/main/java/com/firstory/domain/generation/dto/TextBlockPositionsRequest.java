package com.firstory.domain.generation.dto;

import com.firstory.domain.generation.entity.PageTextBlock;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * 미리보기에서 부모가 옮긴 줄거리 글 덩어리 자리 (#102). 보낸 덩어리만 바꾸고 나머지는 그대로 둔다.
 */
public record TextBlockPositionsRequest(
        @Schema(description = "옮긴 덩어리. 1~2개")
        @NotEmpty @Size(max = PageTextBlock.MAX_BLOCKS_PER_PAGE) List<@Valid @NotNull Block> blocks) {

    /**
     * @param index textBlocks 배열 순서 (0부터)
     * @param x     덩어리 왼쪽 위 모서리. 그림 전체 폭에 대한 % (0~100)
     * @param y     덩어리 왼쪽 위 모서리. 그림 전체 높이에 대한 % (0~100)
     */
    public record Block(
            @Schema(description = "textBlocks 배열 순서 (0부터)", example = "0") @NotNull @Min(0) Integer index,
            @Schema(description = "덩어리 왼쪽 위 모서리. 그림 폭에 대한 % (0~100)", example = "8.5")
            @NotNull @DecimalMin("0") @DecimalMax("100") Double x,
            @Schema(description = "덩어리 왼쪽 위 모서리. 그림 높이에 대한 % (0~100)", example = "62.0")
            @NotNull @DecimalMin("0") @DecimalMax("100") Double y) {
    }
}
