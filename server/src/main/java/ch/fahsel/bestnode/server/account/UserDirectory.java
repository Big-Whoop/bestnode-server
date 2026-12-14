package ch.fahsel.bestnode.server.account;

import java.util.List;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** Users for other packages: the tournaments' user slots (F05), owners' accounts and series (F34). */
@Component
public class UserDirectory {

	private final AccountStore store;

	private final Sessions sessions;

	private final AccountService accounts;

	private final AccountProperties properties;

	UserDirectory(AccountStore store, Sessions sessions, AccountService accounts, AccountProperties properties) {
		this.store = store;
		this.sessions = sessions;
		this.accounts = accounts;
		this.properties = properties;
	}

	/**
	 * The account of a user as it is now, for what the server does in their name (F34: a series starts their
	 * tournaments); {@code null} is the yolo admin in yolo mode. Empty for a user who is gone, disabled or not
	 * confirmed.
	 */
	public Mono<Account> account(java.util.UUID id) {
		if (id == null) {
			return properties.yolo() ? Mono.just(Account.YOLO) : Mono.empty();
		}
		return store.userById(id).filter(user -> user.confirmed() && !user.disabled()).map(sessions::account);
	}

	/** Whether users who are no admins may create series (F34). */
	public Mono<Boolean> usersMayCreateSeries() {
		return accounts.usersMayCreateSeries();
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
