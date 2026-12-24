package com.arcane.Arcane.riot.RiotInform.service;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** The API and the worker share one Redis ledger, so their Lua scripts and key format must stay identical. */
class RiotCallBudgetParityTest {
    private static final Path WORKER_REDIS = Path.of("../../worker/src/main/resources/redis");

    @Test
    void luaScriptsMatchTheWorkersCopies() throws Exception {
        assumeTrue(Files.isDirectory(WORKER_REDIS), "worker sources are not checked out next to the backend");
        for (String name : new String[]{"riot-match-admit.lua", "riot-match-cooldown.lua"}) {
            assertThat(Files.readString(Path.of("src/main/resources/redis", name)))
                    .as(name).isEqualTo(Files.readString(WORKER_REDIS.resolve(name)));
        }
    }

    @Test
    void theGatewaysAdmitScriptMatchesToo() throws Exception {
        Path gateway = Path.of("../../gateway/redis/riot-match-admit.lua");
        assumeTrue(Files.exists(gateway), "gateway sources are not checked out next to the backend");
        assertThat(Files.readString(Path.of("src/main/resources/redis/riot-match-admit.lua")))
                .isEqualTo(Files.readString(gateway));
    }

    @Test
    void keyFormatMatchesTheWorkers() {
        var budget = new RiotCallBudget(null, 20, 100, "arcane");
        // sha256("fixture-key-1"), laid out as the worker's RiotMatchBudget lays it out.
        assertThat(budget.credentialKey(RiotCallBudget.Routing.ASIA, "fixture-key-1"))
                .isEqualTo("arcane:{riot-match-asia}:credential:" + sha256("fixture-key-1"));
        assertThat(budget.credentialKey(RiotCallBudget.Routing.KR, "fixture-key-1"))
                .startsWith("arcane:{riot-match-kr}:credential:");
    }

    private static String sha256(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
