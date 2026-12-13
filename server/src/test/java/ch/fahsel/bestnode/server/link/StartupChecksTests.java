package ch.fahsel.bestnode.server.link;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

/** Configuration errors stop the server at startup and name the property. */
class StartupChecksTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Checked.class);

	@Test
	void startsWithAValidConfiguration() {
		runner.run(context -> assertThat(context).hasNotFailed());
	}

	@Test
	void namesTheWrongProperty() {
		failsNaming("bestnode.link.rtt-samples must be at least 1", "bestnode.link.rtt-samples=0");
	}

	/** F05: static clients and the open link are gone, and a configuration that still sets them says what to do. */
	@Test
	void refusesTheSettingsThatAccountsReplaced() {
		failsNaming("bestnode.clients is gone (F05): each user creates their clients and tokens on their account page",
				"bestnode.clients[0].name=one", "bestnode.clients[0].token=" + "o".repeat(32));
		failsNaming("bestnode.link.open is gone (F05): bestnode.account.yolo", "bestnode.link.open=true");
		failsNaming("bestnode.link.open is gone", "bestnode.link.open=false");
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
	static class Checked {
	}
}
