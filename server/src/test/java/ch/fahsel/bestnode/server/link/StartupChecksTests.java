package ch.fahsel.bestnode.server.link;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import tools.jackson.databind.json.JsonMapper;

/** Configuration errors stop the server at startup and name the property. */
class StartupChecksTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(Checked.class)
		.withBean(JsonMapper.class, () -> JsonMapper.builder().build())
		.withPropertyValues("bestnode.clients[0].name=one", "bestnode.clients[0].token=" + "o".repeat(32));

	@Test
	void startsWithAValidConfiguration() {
		runner.run(context -> assertThat(context).hasNotFailed());
		runner.withPropertyValues("bestnode.link.open=true").run(context -> assertThat(context).hasNotFailed());
	}

	@Test
	void namesTheWrongProperty() {
		failsNaming("bestnode.clients[1].name 'one' is not unique", "bestnode.clients[1].name=one",
				"bestnode.clients[1].token=" + "p".repeat(32));
		failsNaming("bestnode.clients[1].token is not unique", "bestnode.clients[1].name=two",
				"bestnode.clients[1].token=" + "o".repeat(32));
		failsNaming("bestnode.clients[1].token must have at least 32 characters", "bestnode.clients[1].name=two",
				"bestnode.clients[1].token=short");
		failsNaming("bestnode.link.rtt-samples must be at least 1", "bestnode.link.rtt-samples=0");
	}

	private void failsNaming(String message, String... properties) {
		runner.withPropertyValues(properties).run(context -> {
			assertThat(context).hasFailed();
			Throwable cause = context.getStartupFailure();
			StringBuilder messages = new StringBuilder();
			while (cause != null) {
				messages.append(cause.getMessage()).append('\n');
				cause = cause.getCause();
			}
			assertThat(messages.toString()).contains(message);
		});
	}

	@Configuration(proxyBeanMethods = false)
	@EnableConfigurationProperties({ ClientsProperties.class, LinkProperties.class })
	@Import({ LinkConfiguration.class, ClientSocketHandler.class, ClientRegistry.class, MessageCodec.class })
	static class Checked {
	}
}
