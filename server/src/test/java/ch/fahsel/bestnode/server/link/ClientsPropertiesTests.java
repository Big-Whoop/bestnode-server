package ch.fahsel.bestnode.server.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fahsel.bestnode.server.link.ClientsProperties.Client;
import java.util.List;
import org.junit.jupiter.api.Test;

class ClientsPropertiesTests {

	private static final String TOKEN_A = "a".repeat(32);

	private static final String TOKEN_B = "b".repeat(40);

	@Test
	void findsTheClientOfAToken() {
		var properties = new ClientsProperties(List.of(new Client("one", TOKEN_A), new Client("two", TOKEN_B)));

		assertThat(properties.clientWithToken(TOKEN_B)).contains("two");
		assertThat(properties.clientWithToken("b".repeat(39))).isEmpty();
		assertThat(properties.clientWithToken(null)).isEmpty();
		assertThat(properties.clients().getFirst().toString()).doesNotContain(TOKEN_A);
	}

	@Test
	void rejectsDuplicateNamesAndTokensAndShortTokens() {
		assertThatThrownBy(() -> new ClientsProperties(List.of(new Client("one", TOKEN_A), new Client("one", TOKEN_B))))
			.hasMessage("bestnode.clients[1].name 'one' is not unique");
		assertThatThrownBy(() -> new ClientsProperties(List.of(new Client("one", TOKEN_A), new Client("two", TOKEN_A))))
			.hasMessage("bestnode.clients[1].token is not unique");
		assertThatThrownBy(() -> new ClientsProperties(List.of(new Client("one", "short"))))
			.hasMessage("bestnode.clients[0].token must have at least 32 characters");
		assertThatThrownBy(() -> new ClientsProperties(List.of(new Client(" ", TOKEN_A))))
			.hasMessage("bestnode.clients[0].name must not be blank");
	}
}
