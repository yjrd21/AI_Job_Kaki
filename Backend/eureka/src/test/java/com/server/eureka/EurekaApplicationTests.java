package com.server.eureka;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

// Context-only test; production startup requires Config Server.
@SpringBootTest(properties = "spring.config.location=classpath:/eureka-context-test.yml")
class EurekaApplicationTests {

	@Test
	void contextLoads() {
	}

}
