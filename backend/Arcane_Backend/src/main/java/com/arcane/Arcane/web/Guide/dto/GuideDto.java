package com.arcane.Arcane.web.Guide.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

// patchNote 그대로 베낌

import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import com.arcane.Arcane.web.Guide.domain.Guide;
import com.arcane.Arcane.web.User.domain.User;

public class GuideDto {
    public record GuideContentMigrationResponse(int migrated, long remaining) {}

    @Getter
    @NoArgsConstructor
    public static class GuideRequest {
        @NotBlank(message = "제목을 입력해 주세요.")
        private String title;
        @NotBlank(message = "본문을 입력해 주세요.")
        private String content;
        @Positive
        private Long championId;
    }

    @Getter
    public static class GuideResponseDto {
        private Long id;
        private String title;
        private String content;
        private String summary;
        private String authorName;
        private Long authorId;
        private Long championId;
        private String championNameKo;
        private String championNameEn;
        private String championImageFull;
        private Integer views;
        private Integer likes;
        private Integer dislikes;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        public GuideResponseDto(Guide guide, String content) {
            this.id = guide.getId();
            this.title = guide.getTitle();
            this.content = content;
            this.summary = buildSummary(content);
            this.authorName = displayName(guide.getAuthor());
            this.authorId = guide.getAuthor().getId();
            this.championId = guide.getChampion().getId();
            this.championNameKo = guide.getChampion().getNameKo();
            this.championNameEn = guide.getChampion().getNameEn();
            this.championImageFull = guide.getChampion().getImageFull();
            this.createdAt = guide.getCreatedAt();
            this.updatedAt = guide.getUpdatedAt();
            this.views = guide.getViews();
            this.likes = guide.getLikes();
            this.dislikes = guide.getDislikes();
        }
    }

    @Getter
    public static class GuideUploadResponseDto {
        private Long id;
        private String title;
        private String authorName;
        private Long authorId;
        private Long championId;

        public GuideUploadResponseDto(Guide guide) {
            this.id = guide.getId();
            this.title = guide.getTitle();
            this.authorName = displayName(guide.getAuthor());
            this.authorId = guide.getAuthor().getId();
            this.championId = guide.getChampion().getId();
        }
    }

    public record GuidePageResponse(
            java.util.List<GuideListResponseDto> items, int page, int size, long total, boolean hasMore) {
    }

    @Getter
    public static class GuideListResponseDto {
        private Long id;
        private String title;
        private String content;
        private String summary;
        private String authorName;
        private Long authorId;
        private Long championId;
        private String championNameKo;
        private String championNameEn;
        private String championImageFull;
        private Integer views;
        private LocalDateTime createdAt;
        private LocalDateTime updatedAt;

        public GuideListResponseDto(Guide guide, String summary) {
            this.id = guide.getId();
            this.title = guide.getTitle();
            // 목록 카드는 summary만 쓴다. 본문 전체는 상세(/guides/{id})에서만 보내 응답 크기를 줄인다.
            this.content = null;
            this.summary = summary;
            this.authorName = displayName(guide.getAuthor());
            this.authorId = guide.getAuthor().getId();
            this.championId = guide.getChampion().getId();
            this.championNameKo = guide.getChampion().getNameKo();
            this.championNameEn = guide.getChampion().getNameEn();
            this.championImageFull = guide.getChampion().getImageFull();
            this.views = guide.getViews();
            this.createdAt = guide.getCreatedAt();
            this.updatedAt = guide.getUpdatedAt();
        }
    }

    private static String displayName(User user) {
        if (user.getNickName() != null && !user.getNickName().isBlank()) {
            return user.getNickName();
        }
        if (user.getGameName() != null && !user.getGameName().isBlank()) {
            return user.getGameName();
        }
        return user.getLoginId();
    }

    private static final int SUMMARY_SOURCE_LIMIT = 2000;

    public static String buildSummary(String content) {
        if (content == null || content.isBlank()) {
            return "";
        }

        // 요약은 앞 90자만 쓰므로 긴 본문 전체에 정규식을 돌리지 않고 앞부분만 쓴다.
        // 앞 2,000자 안에 이미지나 링크 주소가 아주 많으면 요약이 짧아질 수 있다.
        String head = content.length() > SUMMARY_SOURCE_LIMIT ? content.substring(0, SUMMARY_SOURCE_LIMIT) : content;
        String plainText = head
                .replaceAll("!\\[[^]]*]\\([^)]*\\)", "")
                .replaceAll("\\[[^]]*]\\([^)]*\\)", "")
                .replaceAll("[#*_`>\\-]", " ")
                .replaceAll("\\s+", " ")
                .trim();

        if (plainText.length() <= 90) {
            return plainText;
        }
        return plainText.substring(0, 90) + "...";
    }
}
