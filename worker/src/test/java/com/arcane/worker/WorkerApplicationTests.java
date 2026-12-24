package com.arcane.worker;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

@DisabledIfEnvironmentVariable(named = "ARCANE_CI_WITHOUT_APP_STACK", matches = "true")
@SpringBootTest
class WorkerApplicationTests {

	@Test
	void contextLoads() {
	}

}
