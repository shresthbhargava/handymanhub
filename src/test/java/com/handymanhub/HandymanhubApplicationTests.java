package com.handymanhub;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

// Without the test profile this booted against the default MySQL datasource
// and failed on any machine (or CI runner) without a local MySQL.
@SpringBootTest
@ActiveProfiles("test")
class HandymanhubApplicationTests {

	@Test
	void contextLoads() {
	}

}
