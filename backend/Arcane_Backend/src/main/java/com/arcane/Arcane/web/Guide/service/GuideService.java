package com.arcane.Arcane.web.Guide.service;

import com.arcane.Arcane.common.Exception.Fail.DeleteFail;
import com.arcane.Arcane.common.Exception.Fail.EditFail;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundGuide;
import com.arcane.Arcane.common.Logging.ApiLogSupport;
import com.arcane.Arcane.web.Guide.domain.Guide;
import com.arcane.Arcane.web.Guide.dto.GuideDto;
import com.arcane.Arcane.web.Guide.repository.GuideDao;
import com.arcane.Arcane.riot.Data.Champion.Champion;
import com.arcane.Arcane.web.User.domain.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Transactional
@Slf4j
public class GuideService {

    private final GuideDao guideDao;

    // 공략 저장
    public GuideDto.GuideUploadResponseDto save(GuideDto.GuideRequest dto, User author, Champion champion) {
        log.info(
                ApiLogSupport.BUSINESS_FLOW,
                "guide",
                "create",
                "START",
                "title=" + dto.getTitle() + ", contentLength=" + contentLength(dto) + ", authorId=" + author.getId() + ", champion=" + champion.getNameKo()
        );
        Guide savedGuide = guideDao.create(dto.getTitle(), dto.getContent(), champion, author);
        log.info(
                ApiLogSupport.BUSINESS_FLOW,
                "guide",
                "create",
                "SUCCESS",
                "guideId=" + savedGuide.getId() + ", authorId=" + author.getId()
        );
        return new GuideDto.GuideUploadResponseDto(savedGuide);
    }

    @Transactional(readOnly = true)
    public Optional<Guide> findById(Long id) {
        return guideDao.find(id);
    }

    @Transactional(readOnly = true)
    public List<GuideDto.GuideListResponseDto> list(Long championId) {
        return listResponses(guideDao.list(championId));
    }

    public GuideDto.GuideResponseDto getDetail(Long id) throws CannotFoundGuide {
        if (guideDao.incrementViews(id) == 0) {
            throw new CannotFoundGuide("해당 공략 정보를 찾을 수 없습니다.");
        }
        return detail(guideDao.find(id).orElseThrow(() -> new CannotFoundGuide("해당 공략 정보를 찾을 수 없습니다.")));
    }

    // 수정
    // 수정 사항 4) edit 메소드 안에서 해당 유저가 작성한 게 맞는지 판별 후에 수정 하기
    public GuideDto.GuideResponseDto edit(Long id, GuideDto.GuideRequest dto, User author) throws CannotFoundGuide {
        Guide guide = guideDao.lock(id)
                .orElseThrow(() -> new CannotFoundGuide("해당 공략이 존재하지 않습니다."));

        if (isAuthor(guide, author)) {
            guideDao.replace(guide, dto.getTitle(), dto.getContent());
        }
        else {
            log.warn(
                    ApiLogSupport.BUSINESS_FLOW,
                    "guide",
                    "edit",
                    "FORBIDDEN",
                    "guideId=" + id + ", requestUserId=" + author.getId() + ", authorId=" + guide.getAuthor().getId()
            );
            throw new EditFail("작성자만 수정 가능합니다.");
        }

        log.info(
                ApiLogSupport.BUSINESS_FLOW,
                "guide",
                "edit",
                "SUCCESS",
                "guideId=" + id + ", authorId=" + author.getId() + ", contentLength=" + contentLength(dto)
        );
        return detail(guide);
    }

    // 삭제
    // 수정 사항 6) delete 메소드 안에서 해당 유저가 작성한 게 맞는지 판별 후에 삭제 하기
    public void deleteById(Long id, User author) throws CannotFoundGuide {
        Guide guide = guideDao.lock(id)
                .orElseThrow(() -> new CannotFoundGuide("해당 공략 정보를 찾을 수 없습니다."));

        if (isAuthor(guide, author)) {
            guideDao.delete(guide);
        }
        else {
            log.warn(
                    ApiLogSupport.BUSINESS_FLOW,
                    "guide",
                    "delete",
                    "FORBIDDEN",
                    "guideId=" + id + ", requestUserId=" + author.getId() + ", authorId=" + guide.getAuthor().getId()
            );
            throw new DeleteFail("작성자만 삭제 가능합니다.");
        }

        log.info(
                ApiLogSupport.BUSINESS_FLOW,
                "guide",
                "delete",
                "SUCCESS",
                "guideId=" + id + ", authorId=" + author.getId()
        );
    }

    public void react(Long id, boolean like) {
        if (guideDao.incrementReaction(id, like) == 0) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.NOT_FOUND, "해당 공략을 찾을 수 없습니다.");
        }
    }

    private GuideDto.GuideResponseDto detail(Guide guide) {
        var stored = guideDao.load(guide);
        return new GuideDto.GuideResponseDto(stored.guide(), stored.body());
    }

    @Transactional(readOnly = true)
    public GuideDto.GuidePageResponse listPage(Long championId, int page, int size) {
        var result = guideDao.page(championId, page, size);
        return new GuideDto.GuidePageResponse(
                listResponses(result.getContent()), page, size, result.getTotalElements(), result.hasNext());
    }

    @Transactional(readOnly = true)
    public List<GuideDto.GuideListResponseDto> listResponses(List<Guide> guides) {
        var summaries = guideDao.summaries(guides);
        return guides.stream()
                .map(guide -> new GuideDto.GuideListResponseDto(guide, summaries.get(guide.getId())))
                .toList();
    }

    public GuideDto.GuideContentMigrationResponse migrateLegacyContent(int requestedLimit) {
        var result = guideDao.migrate(Math.max(1, Math.min(100, requestedLimit)));
        return new GuideDto.GuideContentMigrationResponse(result.migrated(), result.remaining());
    }

    private boolean isAuthor(Guide guide, User author) {
        return author.getId() != null && author.getId().equals(guide.getAuthor().getId());
    }

    private int contentLength(GuideDto.GuideRequest dto) {
        return dto.getContent() == null ? 0 : dto.getContent().length();
    }
}
