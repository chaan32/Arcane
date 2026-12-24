package com.arcane.Arcane.web.Guide.domain;

import com.arcane.Arcane.riot.Data.Champion.Champion;
import com.arcane.Arcane.web.User.domain.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.DynamicUpdate;

import java.time.LocalDateTime;

@Entity
@Table(name = "guide", indexes = {
        @Index(name = "idx_guide_updated_id", columnList = "updatedAt, id"),
        @Index(name = "idx_guide_champion_updated", columnList = "champion_id, updatedAt")
})
@DynamicUpdate
@Getter
@Data
@NoArgsConstructor(access = AccessLevel.PROTECTED) // Builder로 객체 생성 유도
public class Guide {
    @Id
    @GeneratedValue( strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String title;

    @Lob
    @Column(name = "content", nullable = false, columnDefinition = "LONGTEXT")
    private String legacyContent = "";

    @Column(name = "content_id", length = 36)
    private String contentId;

    // 목록 카드용 요약. 본문(Mongo)을 읽지 않고 목록을 만들기 위해 저장 시점에 함께 저장한다. null이면 본문에서 계산한다.
    @Column(name = "summary", length = 255)
    private String summary;

    @Column(nullable = false)
    private Integer views;

    @Column(nullable = false)
    private Integer likes;

    @Column(nullable = false)
    private Integer dislikes;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User author; // 작성자 (User 엔티티와 연결함)

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "champion_id", nullable = false)
    private Champion champion;

    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @PrePersist
    protected void on() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
        this.views = 0;
        this.likes = 0;
        this.dislikes = 0;
    }

    // 엔티티 업데이트 직전에 호출됨
    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    @Builder
    public Guide(String title, Champion champion, User author, String contentId, String summary) {
        this.title = title;
        this.author = author;
        this.champion = champion;
        this.contentId = contentId;
        this.summary = summary;
    }

    public void update(String title, String contentId, String summary) {
        this.title = title;
        this.summary = summary;
        moveContent(contentId);
    }

    private void moveContent(String contentId) {
        this.contentId = contentId;
        this.legacyContent = "";
    }


    public void like(){
        this.likes++;
    }
    public void dislike(){
        this.dislikes++;
    }
    public void view(){
        this.views++;
    }

}
