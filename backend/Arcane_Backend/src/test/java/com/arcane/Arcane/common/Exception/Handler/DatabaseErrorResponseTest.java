package com.arcane.Arcane.common.Exception.Handler;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class DatabaseErrorResponseTest {
    @Test
    void databaseFailuresUseTheSamePublicMessageWithOrWithoutSpringWrapping() {
        var handler = new GlobalExceptionHandler();
        var original = new SQLException("internal database metadata");
        var plain = handler.sqlException(original);
        var wrapped = handler.sqlException(new DataIntegrityViolationException("internal data", original));
        assertThat(plain.getStatusCode().value()).isEqualTo(500);
        assertThat(plain.getBody()).isNotNull();
        assertThat(wrapped.getBody()).isNotNull();
        assertThat(plain.getBody().getDetail()).isEqualTo(wrapped.getBody().getDetail())
                .doesNotContain("internal");
    }
}
