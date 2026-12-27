package com.jobkaki.configserver;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

// Context-only test uses the native backend without production configuration or GitHub access.
@SpringBootTest(properties = "spring.profiles.active=native")
class ConfigserverApplicationTests {

	@Test
	void contextLoads() {
	}

}
