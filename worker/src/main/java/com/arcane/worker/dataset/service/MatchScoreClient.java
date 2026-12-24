package com.arcane.worker.dataset.service;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;
import java.util.*;
@Service
@Slf4j
public class MatchScoreClient {
    private final RestTemplate http;
    private final String baseUrl;
    public MatchScoreClient(RestTemplate http, @Value("${modeling.python-url:http://localhost:8864}") String baseUrl) {
        this.http = http; this.baseUrl = baseUrl.replaceAll("/+$", "");
    }
    public List<Integer> predict(JsonNode info, JsonNode participants) {
        try {
            List<Map<String,Object>> items = new ArrayList<>();
            for (int i=0; i<participants.size(); i++) items.add(Map.of("itemId", Integer.toString(i), "features", features(info, participants.get(i))));
            HttpHeaders headers = new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("X-Require-Model", "true");
            JsonNode results = http.postForObject(baseUrl + "/predict/batch", new HttpEntity<>(Map.of("items", items), headers), JsonNode.class);
            if (results == null || !results.isArray() || results.size()!=items.size()) throw new IllegalStateException("Invalid AI batch length");
            Map<String,Integer> scores = new HashMap<>();
            for (JsonNode result: results) {
                String id = result.path("itemId").asText();
                JsonNode score = result.path("score");
                double value = score.asDouble(Double.NaN);
                if (!score.isNumber() || !Double.isFinite(value) || value<0 || value>100 || scores.putIfAbsent(id,(int)Math.round(value))!=null)
                    throw new IllegalStateException("Invalid AI score or duplicate item ID");
            }
            List<Integer> ordered = new ArrayList<>();
            for (int i=0;i<items.size();i++) {
                Integer value=scores.get(Integer.toString(i));
                if(value==null) throw new IllegalStateException("Missing AI item ID");
                ordered.add(value);
            }
            return ordered;
        } catch (RuntimeException failure) {
            log.warn("Match scoring pending: count={}, reason={}",participants.size(),failure.getClass().getSimpleName());
            return new ArrayList<>(Collections.nCopies(participants.size(), null));
        }
    }
    static Map<String,Object> features(JsonNode info, JsonNode p) {
        Map<String,Object> f=new LinkedHashMap<>();
        f.put("game_duration",info.path("gameDuration").asLong());
        f.put("game_end_timestamp",info.path("gameEndTimestamp").asLong());
        f.put("queue_id",info.path("queueId").asInt()); f.put("game_mode",info.path("gameMode").asText("UNKNOWN"));
        String[][] fields={
            {"champion_id","championId"},{"champ_level","champLevel"},
            {"kills","kills"},{"deaths","deaths"},{"assists","assists"},
            {"total_damage_dealt_to_champions","totalDamageDealtToChampions"},{"total_damage_taken","totalDamageTaken"},
            {"double_kills","doubleKills"},{"triple_kills","tripleKills"},{"quadra_kills","quadraKills"},{"penta_kills","pentaKills"},
            {"spell1casts","spell1Casts"},{"spell2casts","spell2Casts"},{"spell3casts","spell3Casts"},{"spell4casts","spell4Casts"},
            {"summoner1id","summoner1Id"},{"summoner2id","summoner2Id"},{"summoner1casts","summoner1Casts"},{"summoner2casts","summoner2Casts"},
            {"ward_killed","wardsKilled"},{"ward_placed","wardsPlaced"},{"vision_wards_bought_in_game","visionWardsBoughtInGame"},{"vision_score","visionScore"}};
        for(String[] field:fields) f.put(field[0],p.path(field[1]).asLong());
        for(int i=0;i<=6;i++) f.put("item"+i,p.path("item"+i).asLong());
        f.put("win",p.path("win").asBoolean()); f.put("team_position",p.path("teamPosition").asText("UNKNOWN"));
        f.put("total_minion_kills",p.path("totalMinionsKilled").asInt()+p.path("neutralMinionsKilled").asInt());
        f.put("kda",p.path("challenges").path("kda").asDouble(
            (p.path("kills").asDouble()+p.path("assists").asDouble())/Math.max(1,p.path("deaths").asInt())));
        return f;
    }
}
