package com.arcane.Arcane.common.Exception.Handler;

import com.arcane.Arcane.common.Logging.ApiLogSupport;
import com.arcane.Arcane.common.Exception.Fail.*;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundChampion;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundComment;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundGuide;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundPatchNote;
import com.arcane.Arcane.common.Exception.RiotAPI.CannotFoundSummoner;
import com.arcane.Arcane.common.Exception.Normal.CannotFoundUser;
import com.arcane.Arcane.common.Exception.RiotAPI.IsPresentLoginId;
import com.arcane.Arcane.common.Exception.RiotAPI.RiotInternalError;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.sql.SQLException;

@Slf4j
@RestControllerAdvice
@Order(0)
public class GlobalExceptionHandler {
    @ExceptionHandler(IsPresentLoginId.class)
    public ResponseEntity<?> handleIsPresentLoginId(IsPresentLoginId e) {
        logHandledException(HttpStatus.CONFLICT, e);
        ProblemDetail error = ApiProblems.of(HttpStatus.CONFLICT, e.getMessage());
        error.setProperty("enroll", "fail");
        return ResponseEntity.status(HttpStatus.CONFLICT).body(error);
    }

    @ExceptionHandler(CannotFoundSummoner.class)
    public ResponseEntity<?> handleCannotFindSummoner(CannotFoundSummoner e) {
        logHandledException(HttpStatus.NOT_FOUND, e);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiProblems.of(HttpStatus.NOT_FOUND, e.getMessage()));
    }

    @ExceptionHandler(CannotFoundUser.class)
    public ResponseEntity<?> handleCannotFindUser(CannotFoundUser e) {
        logHandledException(HttpStatus.NOT_FOUND, e);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiProblems.of(HttpStatus.NOT_FOUND, e.getMessage()));
    }

    @ExceptionHandler(CannotFoundPatchNote.class)
    public ResponseEntity<?> handleCannotFindPatchNote(CannotFoundPatchNote e) {
        logHandledException(HttpStatus.NOT_FOUND, e);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiProblems.of(HttpStatus.NOT_FOUND, e.getMessage()));
    }

    @ExceptionHandler(CannotFoundComment.class)
    public ResponseEntity<?> handleCannotFindComment(CannotFoundComment e) {
        logHandledException(HttpStatus.NOT_FOUND, e);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiProblems.of(HttpStatus.NOT_FOUND, e.getMessage()));
    }

    @ExceptionHandler(EditFail.class)
    public ResponseEntity<?> editFailComment(EditFail e) {
        logHandledException(HttpStatus.FORBIDDEN, e);
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiProblems.of(HttpStatus.FORBIDDEN, e.getMessage()));
    }

    @ExceptionHandler(DeleteFail.class)
    public ResponseEntity<?> deleteFailComment(DeleteFail e) {
        logHandledException(HttpStatus.FORBIDDEN, e);
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiProblems.of(HttpStatus.FORBIDDEN, e.getMessage()));
    }

    @ExceptionHandler(SignUpFail.class)
    public ResponseEntity<?> signUpFail(SignUpFail e) {
        logHandledException(HttpStatus.NOT_ACCEPTABLE, e);
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).body(ApiProblems.of(HttpStatus.NOT_ACCEPTABLE, e.getMessage()));
    }

    @ExceptionHandler(CannotSignUp.class)
    public ResponseEntity<?> cannotSignUp(CannotSignUp e) {
        logHandledException(HttpStatus.NOT_ACCEPTABLE, e);
        return ResponseEntity.status(HttpStatus.NOT_ACCEPTABLE).body(ApiProblems.of(HttpStatus.NOT_ACCEPTABLE, e.getMessage()));
    }

    @ExceptionHandler({SQLException.class, org.springframework.dao.DataAccessException.class, jakarta.persistence.PersistenceException.class})
    public ResponseEntity<ProblemDetail> sqlException(Exception e) {
        logHandledException(HttpStatus.INTERNAL_SERVER_ERROR, e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiProblems.of(HttpStatus.INTERNAL_SERVER_ERROR, "데이터를 처리하지 못했습니다. 잠시 후 다시 시도해 주세요."));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> illegalArgument(IllegalArgumentException e) {
        logHandledException(HttpStatus.BAD_REQUEST, e);
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(ApiProblems.of(HttpStatus.BAD_REQUEST, e.getMessage()));
    }

    @ExceptionHandler(SearchUnavailableFail.class)
    public ResponseEntity<?> searchUnavailable(SearchUnavailableFail e) {
        logHandledException(HttpStatus.SERVICE_UNAVAILABLE, e);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ApiProblems.of(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<?> illegalState(IllegalStateException e) {
        if (isMultipartSizeExceeded(e)) {
            return uploadSizeExceeded(e);
        }

        logHandledException(HttpStatus.FORBIDDEN, e);
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ApiProblems.of(HttpStatus.FORBIDDEN, e.getMessage()));
    }

    @ExceptionHandler({MaxUploadSizeExceededException.class, MultipartException.class})
    public ResponseEntity<?> uploadSizeExceeded(Exception e) {
        logHandledException(HttpStatus.PAYLOAD_TOO_LARGE, e);
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(ApiProblems.of(HttpStatus.PAYLOAD_TOO_LARGE, "이미지 파일 용량이 업로드 제한을 초과했습니다. 5MB 이하 이미지만 업로드해주세요."));
    }

    @ExceptionHandler(CannotFoundChampion.class)
    public ResponseEntity<?> cannotFoundChampion(CannotFoundChampion e) {
        logHandledException(HttpStatus.NOT_FOUND, e);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiProblems.of(HttpStatus.NOT_FOUND, e.getMessage()));
    }

    @ExceptionHandler(PositionError.class)
    public ResponseEntity<?> positionError(PositionError e) {
        logHandledException(HttpStatus.NOT_FOUND, e);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiProblems.of(HttpStatus.NOT_FOUND, e.getMessage()));
    }

    @ExceptionHandler(RiotInternalError.class)
    public ResponseEntity<?> riotInternalError(RiotInternalError e) {
        logHandledException(HttpStatus.SERVICE_UNAVAILABLE, e);
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(ApiProblems.of(HttpStatus.SERVICE_UNAVAILABLE, e.getMessage()));
    }

    @ExceptionHandler(TooManyRequestFail.class)
    public ResponseEntity<ProblemDetail> apiRequestLimit(TooManyRequestFail e) {
        logHandledException(HttpStatus.TOO_MANY_REQUESTS, e);
        ProblemDetail error = ApiProblems.of(HttpStatus.TOO_MANY_REQUESTS, e.getMessage());
        ResponseEntity.BodyBuilder response = ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS);
        if (e.getRetryAfterSeconds() != null) {
            response.header(HttpHeaders.RETRY_AFTER, e.getRetryAfterSeconds().toString());
        }
        return response.body(error);
    }

    @ExceptionHandler(CannotFoundGuide.class)
    public ResponseEntity<ProblemDetail> cannotFoundGuide(CannotFoundGuide e) {
        logHandledException(HttpStatus.NOT_FOUND, e);
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiProblems.of(HttpStatus.NOT_FOUND, e.getMessage()));
    }

    private void logHandledException(HttpStatus status, Exception exception) {
        HttpServletRequest request = ApiLogSupport.currentRequest();

        if (status.is5xxServerError()) {
            log.error(
                    ApiLogSupport.EXCEPTION_HANDLED,
                    status.value(),
                    ApiLogSupport.method(request),
                    ApiLogSupport.uri(request),
                    ApiLogSupport.exceptionName(exception),
                    ApiLogSupport.exceptionMessage(exception),
                    exception
            );
            return;
        }

        log.warn(
                ApiLogSupport.EXCEPTION_HANDLED,
                status.value(),
                ApiLogSupport.method(request),
                ApiLogSupport.uri(request),
                ApiLogSupport.exceptionName(exception),
                ApiLogSupport.exceptionMessage(exception)
        );
    }

    private boolean isMultipartSizeExceeded(IllegalStateException exception) {
        String message = exception.getMessage();
        return message != null && (
                message.contains("FileSizeLimitExceededException")
                        || message.contains("SizeLimitExceededException")
                        || message.contains("maximum permitted size")
        );
    }

}
