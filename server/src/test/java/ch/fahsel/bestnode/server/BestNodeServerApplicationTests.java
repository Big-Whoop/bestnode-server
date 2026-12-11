package ch.fahsel.bestnode.server;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.web.reactive.server.WebTestClient;

@SpringBootTest
class BestNodeServerApplicationTests {

	@Autowired
	private ApplicationContext context;

	@Test
	void reportsItselfHealthy() {
		WebTestClient.bindToApplicationContext(context)
			.build()
			.get()
			.uri("/actuator/health")
			.exchange()
			.expectStatus()
			.isOk()
			.expectBody()
			.jsonPath("$.status")
			.isEqualTo("UP");
	}
}
