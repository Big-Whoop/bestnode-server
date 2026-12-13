package ch.fahsel.bestnode.server.account;

import java.util.List;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** Usernames for other packages: the tournaments' user slots (F05). */
@Component
public class UserDirectory {

	private final AccountStore store;

	UserDirectory(AccountStore store) {
		this.store = store;
	}

	/** The usernames among these that belong to no confirmed, enabled user. */
	public Mono<List<String>> unknown(List<String> usernames) {
		return reactor.core.publisher.Flux.fromIterable(usernames)
			.distinct()
			.filterWhen(name -> store.userByUsername(name)
				.map(user -> !user.confirmed() || user.disabled() || !user.username().equals(name))
				.defaultIfEmpty(true))
			.collectList();
	}

	/** At most 10 usernames that start with the prefix. */
	Mono<List<String>> startingWith(String prefix) {
		return store.usernames(prefix, 10).collectList();
	}
}
