package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.account.Account;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/** The rankings of setups and users across rated tournaments over HTTP (F18 part 2, F46). */
@RestController
@RequestMapping("/api/rankings")
public class RankingController {

	private final RankingsLifecycle rankings;

	private final RankingStore store;

	private final TournamentDirector director;

	/** How many days back the ranking page compares with. */
	static final int WEEK = 7;

	RankingController(RankingsLifecycle rankings, RankingStore store, TournamentDirector director) {
		this.rankings = rankings;
		this.store = store;
		this.director = director;
	}

	/**
	 * A ranking as the API shows it.
	 *
	 * @param variant the variant
	 * @param computedAt when it was computed, over all rated games up to then, or {@code null} before the first
	 *        computation
	 * @param setups the setups, best first
	 * @param users the users, by their best setup
	 * @param weekAgo the listed setups a week before {@code computedAt}, best first, from the last snapshot on or before
	 *        that day; the page shows places gained and Elo won from them (Peter 2026-12-15)
	 */
	public record RankingView(String variant, Instant computedAt, List<Rankings.SetupRow> setups,
			List<Rankings.UserRow> users, List<RankingStore.PastRating> weekAgo) {
	}

	/**
	 * One setup's page.
	 *
	 * @param variant the variant
	 * @param setup its row in the ranking, or {@code null} when it has no counted game of the variant
	 * @param history its daily ratings
	 * @param idNames the names the engine was shown under in its games, with their first and last game (F23: one entry
	 *        per pair of shown name and {@code id name}; since F46 a setup has one {@code id name})
	 * @param tournaments the rated tournaments it played that the viewer may see
	 * @param otherTournaments how many more it played that the viewer may not see
	 * @param otherSetups the other setups of the same engine (user, client and key) in the ranking, best first (F46)
	 */
	public record SetupView(String variant, Rankings.SetupRow setup, List<RankingStore.HistoryPoint> history,
			List<IdName> idNames, List<TournamentPoints> tournaments, int otherTournaments,
			List<Rankings.SetupRow> otherSetups) {
	}

	/**
	 * A name a setup played under (F23) with its engine's {@code id name}.
	 *
	 * @param displayName the name it was shown under
	 * @param idName the engine's {@code id name}
	 * @param first when its first game ended
	 * @param last when its last game ended
	 * @param games how many games
	 */
	public record IdName(String displayName, String idName, Instant first, Instant last, int games) {
	}

	/**
	 * A rated tournament a setup played.
	 *
	 * @param id the tournament
	 * @param name its name
	 * @param games the setup's counted games in it
	 * @param points its points in them
	 */
	public record TournamentPoints(UUID id, String name, int games, double points) {
	}

	@GetMapping("/{variant}")
	public Mono<ResponseEntity<RankingView>> ranking(@PathVariable String variant) {
		Variant wanted = variant(variant);
		if (wanted == null) {
			return Mono.just(ResponseEntity.notFound().build());
		}
		return rankings.ranking(wanted)
			.flatMap(ranking -> store
				.ratingsOn(wanted, LocalDate.ofInstant(ranking.computedAt(), ZoneOffset.UTC).minusDays(WEEK))
				.collectList()
				.map(weekAgo -> new RankingView(variant, ranking.computedAt(), ranking.setups(), ranking.users(),
						weekAgo)))
			.defaultIfEmpty(new RankingView(variant, null, List.of(), List.of(), List.of()))
			.map(ResponseEntity::ok);
	}

	/** One setup's page (F46: by the setup's id). */
	@GetMapping("/{variant}/setups/{id:\\d{1,18}}")
	public Mono<ResponseEntity<SetupView>> setup(@PathVariable String variant, @PathVariable long id,
			@AuthenticationPrincipal Account viewer) {
		Variant wanted = variant(variant);
		if (wanted == null) {
			return Mono.just(ResponseEntity.notFound().build());
		}
		return setup(variant, wanted, id, viewer);
	}

	/**
	 * The page of an engine's setup that played last, for links from before F46, which named the engine
	 * ({@code <user>/<client>/<engine>}) instead of a setup.
	 */
	@GetMapping("/{variant}/setups/{user}/{client}/{engine}")
	public Mono<ResponseEntity<SetupView>> lastSetup(@PathVariable String variant, @PathVariable String user,
			@PathVariable String client, @PathVariable String engine, @AuthenticationPrincipal Account viewer) {
		Variant wanted = variant(variant);
		if (wanted == null) {
			return Mono.just(ResponseEntity.notFound().build());
		}
		String entrant = user + "/" + client + "/" + engine;
		return rankings.ranking(wanted)
			.flatMap(ranking -> Mono.justOrEmpty(ranking.setups()
				.stream()
				.filter(row -> row.setup().equals(entrant))
				.max(Comparator.comparing(Rankings.SetupRow::lastPlayed))))
			.map(Rankings.SetupRow::id)
			// before the first computation, or for a closed account's engine, which the ranking leaves out
			.switchIfEmpty(Mono.defer(() -> store.lastSetup(entrant)))
			.flatMap(id -> setup(variant, wanted, id, viewer))
			.defaultIfEmpty(ResponseEntity.notFound().build());
	}

	private Mono<ResponseEntity<SetupView>> setup(String variant, Variant wanted, long id, Account viewer) {
		return Mono.zip(store.history(wanted, id).collectList(),
				rankings.ranking(wanted).map(List::of).defaultIfEmpty(List.of()), director.visible(viewer))
			.map(all -> {
				Rankings.Ranking ranking = all.getT2().isEmpty() ? null : all.getT2().getFirst();
				Rankings.SetupRow row = ranking == null ? null
						: ranking.setups().stream().filter(candidate -> candidate.id() == id).findFirst().orElse(null);
				if (row == null && all.getT1().isEmpty()) {
					return ResponseEntity.notFound().<SetupView>build();
				}
				List<Rankings.RatedGame> games = ranking == null ? List.of()
						: ranking.games().stream().filter(game -> game.involves(id)).toList();
				List<Rankings.SetupRow> others = ranking == null || row == null ? List.of()
						: ranking.setups()
							.stream()
							.filter(candidate -> candidate.id() != id && candidate.setup().equals(row.setup()))
							.toList();
				return ResponseEntity.ok(view(variant, row, all.getT1(), games, id, all.getT3(), others));
			});
	}

	static SetupView view(String variant, Rankings.SetupRow row, List<RankingStore.HistoryPoint> history,
			List<Rankings.RatedGame> games, long setup, Set<UUID> visible, List<Rankings.SetupRow> otherSetups) {
		Map<String, IdName> idNames = new LinkedHashMap<>();
		Map<UUID, TournamentPoints> tournaments = new LinkedHashMap<>();
		for (Rankings.RatedGame game : games) {
			String idName = setup == game.whiteSetup() ? game.whiteIdName() : game.blackIdName();
			String name = game.nameOf(setup);
			String key = name + "\n" + (idName == null ? "" : idName);
			idNames.merge(key, new IdName(name, idName, game.endedAt(), game.endedAt(), 1),
					(a, b) -> new IdName(a.displayName(), a.idName(), a.first(), b.last(), a.games() + 1));
			tournaments.merge(game.tournament(),
					new TournamentPoints(game.tournament(), game.tournamentName(), 1, game.halves(setup) / 2.0),
					(a, b) -> new TournamentPoints(a.id(), a.name(), a.games() + 1, a.points() + b.points()));
		}
		List<TournamentPoints> shown = new ArrayList<>();
		int hidden = 0;
		for (TournamentPoints points : tournaments.values()) {
			if (visible.contains(points.id())) {
				shown.add(points);
			}
			else {
				hidden++;
			}
		}
		return new SetupView(variant, row, history, List.copyOf(idNames.values()), shown, hidden,
				List.copyOf(otherSetups));
	}

	private static Variant variant(String value) {
		return switch (value) {
			case "standard" -> Variant.STANDARD;
			case "chess960" -> Variant.CHESS960;
			default -> null;
		};
	}
}
