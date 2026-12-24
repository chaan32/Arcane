package com.arcane.Arcane.riot.summoner.service;

import com.arcane.Arcane.riot.summoner.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.*;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import java.util.*;
import java.util.stream.LongStream;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class SummonerSearchBatchTest {
    final SummonerRepository repo = mock(SummonerRepository.class);
    final RestTemplate http = new RestTemplate();
    final MockRestServiceServer server = MockRestServiceServer.bindTo(http).build();
    final SummonerSearchService service = new SummonerSearchService(repo, http, new ObjectMapper());
    @BeforeEach void setup() {
        ReflectionTestUtils.setField(service, "elasticsearchUrl", "http://localhost:19299");
        ReflectionTestUtils.setField(service, "summonerIndexName", "test_summoners");
        server.expect(requestTo("http://localhost:19299/test_summoners")).andExpect(method(HttpMethod.DELETE)).andRespond(withSuccess());
        server.expect(requestTo("http://localhost:19299/test_summoners")).andExpect(method(HttpMethod.PUT)).andRespond(withSuccess());
    }
    SummonerIndexRow row(long id, boolean valid) {
        return new org.springframework.data.projection.SpelAwareProxyProjectionFactory().createProjection(
            SummonerIndexRow.class, Map.of("id", id, "gameName", valid ? "player" + id : "", "tagLine", "KR1"));
    }
    void bulk(int count, boolean errors) {
        server.expect(requestTo("http://localhost:19299/_bulk")).andExpect(method(HttpMethod.POST))
            .andExpect(request -> {
                String body = ((org.springframework.mock.http.client.MockClientHttpRequest)request).getBodyAsString();
                assertThat(body.lines().count()).isEqualTo(count * 2L);
            }).andRespond(withSuccess("{\"errors\":" + errors + "}", MediaType.APPLICATION_JSON));
    }
    @Test void batches501RowsWithoutLoadingAllEntities() {
        when(repo.findMaxId()).thenReturn(501L);
        when(repo.findByIdGreaterThanAndIdLessThanEqualOrderByIdAsc(0L,501L,PageRequest.of(0,500)))
            .thenReturn(LongStream.rangeClosed(1,500).mapToObj(i -> row(i,true)).toList());
        when(repo.findByIdGreaterThanAndIdLessThanEqualOrderByIdAsc(500L,501L,PageRequest.of(0,500)))
            .thenReturn(List.of(row(501,true)));
        bulk(500,false); bulk(1,false);
        assertThat(service.reindexAllSummoners().indexedCount()).isEqualTo(501);
        verify(repo,never()).findAll(); server.verify();
    }
    @Test void advancesPastInvalidPageAndExcludesRowsBeyondInitialUpperBound() {
        when(repo.findMaxId()).thenReturn(900L);
        when(repo.findByIdGreaterThanAndIdLessThanEqualOrderByIdAsc(0L,900L,PageRequest.of(0,500)))
            .thenReturn(List.of(row(500,false)));
        when(repo.findByIdGreaterThanAndIdLessThanEqualOrderByIdAsc(500L,900L,PageRequest.of(0,500)))
            .thenReturn(List.of(row(900,true)));
        bulk(1,false);
        assertThat(service.reindexAllSummoners().indexedCount()).isEqualTo(1);
        verify(repo,times(1)).findMaxId(); server.verify();
    }
    @Test void partialBulkFailureDoesNotReportSuccess() {
        when(repo.findMaxId()).thenReturn(1L);
        when(repo.findByIdGreaterThanAndIdLessThanEqualOrderByIdAsc(0L,1L,PageRequest.of(0,500))).thenReturn(List.of(row(1,true)));
        bulk(1,true);
        assertThatThrownBy(service::reindexAllSummoners).isInstanceOf(IllegalStateException.class);
        server.verify();
    }
    @Test void emptyDatabaseDoesNotSendBulk() {
        assertThat(service.reindexAllSummoners().indexedCount()).isZero(); server.verify();
    }
}
