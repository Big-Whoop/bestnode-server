package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Limits;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * How many engines of each client the running games keep loaded and busy, against the clients' limits
 * (ADR 0019). A game costs each of its two clients one loaded and one busy engine; a game between two engines of
 * the same client costs it two loaded engines and one busy engine without pondering, two with it, because without
 * pondering its engines take turns. Built anew for every scheduling pass.
 */
final class Usage {

	private final Function<String, Limits> limits;

	private final Map<String, Integer> loaded = new HashMap<>();

	private final Map<String, Integer> busy = new HashMap<>();

	/** @param limits the limits of a client by its name */
	Usage(Function<String, Limits> limits) {
		this.limits = limits;
	}

	/**
	 * What a game between these clients costs each: loaded and busy engines. A side whose engine is away is
	 * {@code null} and costs nothing (F12).
	 */
	static Map<String, Cost> cost(String white, String black, boolean ponder) {
		if (white == null || black == null) {
			return white == null && black == null ? Map.of() : Map.of(white == null ? black : white, new Cost(1, 1));
		}
		if (white.equals(black)) {
			return Map.of(white, new Cost(2, ponder ? 2 : 1));
		}
		return Map.of(white, new Cost(1, 1), black, new Cost(1, 1));
	}

	/** Whether a game between these clients fits within both clients' remaining limits. */
	boolean fits(String white, String black, boolean ponder) {
		return cost(white, black, ponder).entrySet().stream().allMatch(each -> {
			Limits limit = limits.apply(each.getKey());
			return loaded.getOrDefault(each.getKey(), 0) + each.getValue().loaded() <= limit.loaded()
					&& busy.getOrDefault(each.getKey(), 0) + each.getValue().busy() <= limit.busy();
		});
	}

	/** The busy engines of a client over the games counted so far: the load of its machine (F20). */
	int busy(String client) {
		return busy.getOrDefault(client, 0);
	}

	/** Counts a game that runs or starts. */
	void add(String white, String black, boolean ponder) {
		cost(white, black, ponder).forEach((client, cost) -> {
			loaded.merge(client, cost.loaded(), Integer::sum);
			busy.merge(client, cost.busy(), Integer::sum);
		});
	}

	/**
	 * Whether two engines of a client with these limits can ever meet: never with one loaded engine, and with
	 * pondering not with one busy engine.
	 *
	 * @return the reason they cannot, or {@code null}
	 */
	static String whyOwnEnginesCannotMeet(String client, Limits limits, boolean ponder) {
		if (limits.loaded() < 2) {
			return client + " allows only 1 loaded engine, so two of its engines cannot meet";
		}
		if (ponder && limits.busy() < 2) {
			return client + " allows only 1 busy engine, so two of its engines cannot meet with pondering";
		}
		return null;
	}

	/** Loaded and busy engines. */
	record Cost(int loaded, int busy) {
	}
}
