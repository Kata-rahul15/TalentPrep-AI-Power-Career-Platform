package com.Application.AuthService;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest
@ActiveProfiles("test")
class EmailServiceApplicationTests {

	@MockitoBean
	private LettuceConnectionFactory redisConnectionFactory;

	@Test
	void contextLoads() {
	}

}
