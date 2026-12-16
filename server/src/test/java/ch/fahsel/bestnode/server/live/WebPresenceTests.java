package ch.fahsel.bestnode.server.live;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.server.account.Account;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.test.StepVerifier;

/** Who has the site open, in memory (F43). */
class WebPresenceTests {

	private static final Account PETER = new Account(UUID.randomUUID(), "peter", "peter@example.org", false);

	private final WebPresence presence = new WebPresence(
			new OnlineProperties(Duration.ofSeconds(1), Duration.ofMinutes(5), Duration.ofSeconds(30)));

	@Test
	void aSignedInUserIsOnTheSiteForFiveMinutesAfterTheirLastRequest() {
		StepVerifier.create(request("/api/tournaments", false, PETER, Mono.empty())).verifyComplete();

		assertThat(presence.now(Instant.now()).users()).containsExactly("peter");
		assertThat(presence.now(Instant.now().plus(Duration.ofMinutes(6))).users()).isEmpty();
	}

	@Test
	void anOpenStreamKeepsAUserOnTheSiteAndCountsGuestsUntilItCloses() {
		Sinks.Empty<Void> userStream = Sinks.empty();
		Sinks.Empty<Void> guestStream = Sinks.empty();
		var user = request("/api/online/events", true, PETER, userStream.asMono()).subscribe();
		var guest = request("/api/online/events", true, null, guestStream.asMono()).subscribe();

		Instant later = Instant.now().plus(Duration.ofMinutes(10));
		assertThat(presence.now(later).users()).containsExactly("peter");
		assertThat(presence.now(later).guests()).isEqualTo(1);

		userStream.tryEmitEmpty();
		guestStream.tryEmitEmpty();
		assertThat(presence.now(later).users()).isEmpty();
		assertThat(presence.now(later).guests()).isZero();
		user.dispose();
		guest.dispose();
	}

	@Test
	void pagesOutsideTheApiAreNotCounted() {
		StepVerifier.create(request("/tournaments", false, PETER, Mono.empty())).verifyComplete();

		assertThat(presence.now(Instant.now()).users()).isEmpty();
	}

	@Test
	void aRequestThatTakesAnythingIsNoOpenStream() {
		var exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/online").accept(MediaType.ALL));
		Sinks.Empty<Void> handled = Sinks.empty();

		StepVerifier.create(presence.filter(exchange, served -> handled.asMono()))
			.then(() -> assertThat(presence.now(Instant.now()).guests()).isZero())
			.then(handled::tryEmitEmpty)
			.verifyComplete();
	}

	private Mono<Void> request(String path, boolean stream, Account account, Mono<Void> handled) {
		var builder = MockServerHttpRequest.get(path);
		if (stream) {
			builder.accept(MediaType.TEXT_EVENT_STREAM);
		}
		var exchange = MockServerWebExchange.from(builder);
		WebFilterChain chain = served -> handled;
		Mono<Void> filtered = presence.filter(exchange, chain);
		return account == null ? filtered
				: filtered.contextWrite(ReactiveSecurityContextHolder.withAuthentication(new TestingAuthenticationToken(account, null)));
	}
}
