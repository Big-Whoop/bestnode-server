package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.account.Account;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/** The rankings of setups and users across rated tournaments over HTTP (F18 part 2). */
@RestController
@RequestMapping("/api/rankings")
public class RankingController {

	private final RankingsLifecycle rankings;

	private final RankingStore store;

	RankingController(RankingsLifecycle rankings, RankingStore store) {
		this.rankings = rankings;
		this.store = store;
	}

	/**
	 * A ranking as the API shows it.
	 *
	 * @param variant the variant
	 * @param computedAt when it was computed, or {@code null} before the first computation
	 * @param from the start of its window
	 * @param to its end
	 * @param setups the setups, best first
	 * @param users the users, by their best setup
	 */
	public record RankingView(String variant, Instant computedAt, Instant from, Instant to,
			List<Rankings.SetupRow> setups, List<Rankings.UserRow> users) {
	}

	/**
	 * One setup's page.
	 *
	 * @param variant the variant
	 * @param setup its row in the ranking, or {@code null} when it has no game in the window
	 * @param history its daily ratings
	 * @param idNames the engine's {@code id name}s in the window, with their first and last game
	 * @param tournaments the rated tournaments it played in the window that the viewer may see
	 * @param otherTournaments how many more it played that the viewer may not see
	 */
	public record SetupView(String variant, Rankings.SetupRow setup, List<RankingStore.HistoryPoint> history,
			List<IdName> idNames, List<TournamentPoints> tournaments, int otherTournaments) {
	}

	/**
	 * An engine {@code id name} a setup played with.
	 *
	 * @param idName the name
	 * @param first when its first game in the window ended
	 * @param last when its last game ended
	 * @param games how many games
	 */
	public record IdName(String idName, Instant first, Instant last, int games) {
	}

	/**
	 * A rated tournament a setup played in the window.
	 *
	 * @param id the tournament
	 * @param name its name
	 * @param games the setup's counted games in it, in the window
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
			.map(ranking -> new RankingView(variant, ranking.computedAt(), ranking.from(), ranking.to(),
					ranking.setups(), ranking.users()))
			.defaultIfEmpty(new RankingView(variant, null, null, null, List.of(), List.of()))
			.map(ResponseEntity::ok);
	}

	@GetMapping("/{variant}/setups/{user}/{client}/{engine}")
	public Mono<ResponseEntity<SetupView>> setup(@PathVariable String variant, @PathVariable String user,
			@PathVariable String client, @PathVariable String engine, @AuthenticationPrincipal Account viewer) {
		Variant wanted = variant(variant);
		if (wanted == null) {
			return Mono.just(ResponseEntity.notFound().build());
		}
		String setup = user + "/" + client + "/" + engine;
		return store.history(wanted, setup)
			.collectList()
			.zipWith(rankings.ranking(wanted).map(List::of).defaultIfEmpty(List.of()))
			.map(both -> {
				Rankings.Ranking ranking = both.getT2().isEmpty() ? null : both.getT2().getFirst();
				Rankings.SetupRow row = ranking == null ? null
						: ranking.setups().stream().filter(candidate -> candidate.setup().equals(setup)).findFirst()
							.orElse(null);
				if (row == null && both.getT1().isEmpty()) {
					return ResponseEntity.notFound().<SetupView>build();
				}
				List<Rankings.RatedGame> games = ranking == null ? List.of()
						: ranking.games().stream().filter(game -> game.involves(setup)).toList();
				return ResponseEntity.ok(view(variant, row, both.getT1(), games, setup, viewer));
			});
	}

	static SetupView view(String variant, Rankings.SetupRow row, List<RankingStore.HistoryPoint> history,
			List<Rankings.RatedGame> games, String setup, Account viewer) {
		Map<String, IdName> idNames = new LinkedHashMap<>();
		Map<UUID, TournamentPoints> tournaments = new LinkedHashMap<>();
		Map<UUID, Visibility> visibilities = new LinkedHashMap<>();
		for (Rankings.RatedGame game : games) {
			String idName = setup.equals(game.white()) ? game.whiteIdName() : game.blackIdName();
			String key = idName == null ? "" : idName;
			idNames.merge(key, new IdName(idName, game.endedAt(), game.endedAt(), 1),
					(a, b) -> new IdName(a.idName(), a.first(), b.last(), a.games() + 1));
			tournaments.merge(game.tournament(),
					new TournamentPoints(game.tournament(), game.tournamentName(), 1, game.halves(setup) / 2.0),
					(a, b) -> new TournamentPoints(a.id(), a.name(), a.games() + 1, a.points() + b.points()));
			visibilities.put(game.tournament(), game.visibility());
		}
		List<TournamentPoints> shown = new ArrayList<>();
		int hidden = 0;
		for (TournamentPoints points : tournaments.values()) {
			Visibility visibility = visibilities.get(points.id());
			boolean visible = visibility == Visibility.PUBLIC
					|| (viewer != null && (visibility == Visibility.USERS || viewer.admin()));
			if (visible) {
				shown.add(points);
			}
			else {
				hidden++;
			}
		}
		return new SetupView(variant, row, history, List.copyOf(idNames.values()), shown, hidden);
	}

	private static Variant variant(String value) {
		return switch (value) {
			case "standard" -> Variant.STANDARD;
			case "chess960" -> Variant.CHESS960;
			default -> null;
		};
	}
}
