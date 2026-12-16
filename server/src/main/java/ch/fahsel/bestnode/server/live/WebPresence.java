package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.account.Account;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * Who has the site open (F43, ADR 0058), in memory only: the last API request of each signed-in user and the open
 * live streams (SSE) of signed-in users and of guests. Nothing is written to the database.
 */
@Component
public class WebPresence implements WebFilter {

	private final OnlineProperties properties;

	private final Map<String, Instant> lastSeen = new HashMap<>();

	private final Map<String, Integer> streams = new HashMap<>();

	private int guestStreams;

	private final Sinks.Many<Boolean> changes = Sinks.many().multicast().directBestEffort();

	public WebPresence(OnlineProperties properties) {
		this.properties = properties;
	}

	/**
	 * Who has the site open now.
	 *
	 * @param users the usernames of the signed-in users with a request in the window or an open stream
	 * @param guests the open live streams of guests
	 */
	public record Now(Set<String> users, int guests) {

		static final Now NOBODY = new Now(Set.of(), 0);
	}

	@Override
	public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
		if (!exchange.getRequest().getPath().value().startsWith("/api/")) {
			return chain.filter(exchange);
		}
		boolean stream = exchange.getRequest()
			.getHeaders()
			.getAccept()
			.stream()
			// only a stream asked for by name: fetch sends */* and is no open page
			.anyMatch(type -> type.isConcrete() && MediaType.TEXT_EVENT_STREAM.includes(type));
		return ReactiveSecurityContextHolder.getContext()
			.map(SecurityContext::getAuthentication)
			.map(Authentication::getPrincipal)
			.ofType(Account.class)
			.filter(account -> !account.yolo())
			.map(Account::username)
			.map(Optional::of)
			.defaultIfEmpty(Optional.empty())
			.flatMap(user -> {
				user.ifPresent(this::seen);
				if (!stream) {
					return chain.filter(exchange);
				}
				opened(user);
				return chain.filter(exchange).doFinally(signal -> closed(user));
			});
	}

	/** A change of who has the site open: someone came or a stream opened or closed. */
	public Flux<Boolean> changes() {
		return changes.asFlux();
	}

	/** Who has the site open at {@code now}; drops those whose window has passed. */
	public synchronized Now now(Instant now) {
		Instant since = now.minus(properties.webPresence());
		lastSeen.values().removeIf(seen -> seen.isBefore(since));
		Set<String> users = new TreeSet<>(lastSeen.keySet());
		users.addAll(streams.keySet());
		return new Now(Set.copyOf(users), guestStreams);
	}

	private synchronized void seen(String username) {
		Instant before = lastSeen.put(username, Instant.now());
		if (before == null && !streams.containsKey(username)) {
			changes.tryEmitNext(true);
		}
	}

	private synchronized void opened(Optional<String> user) {
		if (user.isPresent()) {
			streams.merge(user.get(), 1, Integer::sum);
		}
		else {
			guestStreams++;
		}
		changes.tryEmitNext(true);
	}

	private synchronized void closed(Optional<String> user) {
		if (user.isPresent()) {
			streams.computeIfPresent(user.get(), (name, open) -> open > 1 ? open - 1 : null);
		}
		else {
			guestStreams = Math.max(0, guestStreams - 1);
		}
		changes.tryEmitNext(true);
	}
}
