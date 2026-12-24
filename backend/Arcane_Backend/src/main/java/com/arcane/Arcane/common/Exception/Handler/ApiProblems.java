package com.arcane.Arcane.common.Exception.Handler;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;

public final class ApiProblems {
    private ApiProblems() {}

    public static ProblemDetail of(HttpStatus status, String message) {
        String detail = message == null ? status.getReasonPhrase() : message;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("message", detail);
        return problem;
    }

    public static ResponseEntity<ProblemDetail> response(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(of(status, message));
    }
}
