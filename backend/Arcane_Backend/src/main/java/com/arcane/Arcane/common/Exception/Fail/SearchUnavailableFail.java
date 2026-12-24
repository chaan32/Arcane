package com.arcane.Arcane.common.Exception.Fail;

/** 검색 엔진(Elasticsearch)을 쓸 수 없을 때. 권한 문제(403)가 아니라 서버 쪽 문제(503)로 응답한다. */
public class SearchUnavailableFail extends RuntimeException {
    public SearchUnavailableFail(String message) {
        super(message);
    }

    public SearchUnavailableFail(String message, Throwable cause) {
        super(message, cause);
    }
}
