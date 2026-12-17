package ch.fahsel.bestnode.server.tournament;

import ch.fahsel.bestnode.protocol.Variant;
import ch.fahsel.bestnode.server.account.Account;
import com.fasterxml.jackson.annotation.JsonProperty;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** The rankings of setups and users across rated tournaments over HTTP (F18 part 2, F46). */
@RestController
@RequestMapping("/api/rankings")
public class RankingController {

	private final RankingsLifecycle rankings;

	private final RankingStore store;

	private final PeriodStore periods;

	private final TournamentDirector director;

	/** How many days back the ranking page compares with. */
	static final int WEEK = 7;

	/** How many finished periods a page of the hall of fame has by default. */
	static final int PERIODS_PAGE = 12;

	RankingController(RankingsLifecycle rankings, RankingStore store, PeriodStore periods,
			TournamentDirector director) {
		this.rankings = rankings;
		this.store = store;
		this.periods = periods;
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
	 *        that day; the page shows places gained and Elo won from them (Peter 2026-12-15); empty for a period
	 * @param period the month, season or year (F51), or {@code null} for all time; for a frozen period
	 *        {@code computedAt} is when it was frozen
	 * @param wins every setup's wins of finished periods, newest first (F51)
	 */
	public record RankingView(String variant, Instant computedAt, List<Rankings.SetupRow> setups,
			List<Rankings.UserRow> users, List<RankingStore.PastRating> weekAgo, PeriodView period,
			List<WinView> wins) {
	}

	/**
	 * A month, season or year of the rankings (F51).
	 *
	 * @param kind {@code month}, {@code season} or {@code year}
	 * @param key such as {@code 2026-12}, {@code 2026-winter} or {@code 2026}
	 * @param label as shown: {@code December 2026}, {@code Winter 2026/27}, {@code 2026}
	 * @param from when it begins, inclusive
	 * @param to when it ends, exclusive
	 * @param isFinal whether it has ended and its ranking is frozen
	 * @param previous the key of the period before, or {@code null} when that one has no ranking
	 * @param next the key of the period after, or {@code null} when it has not begun
	 */
	public record PeriodView(String kind, String key, String label, Instant from, Instant to,
			@JsonProperty("final") boolean isFinal, String previous, String next) {

		static PeriodView of(Period period, boolean isFinal, boolean hasPrevious, Instant now) {
			return new PeriodView(period.kind().value(), period.key(), period.label(), period.start(), period.end(),
					isFinal, hasPrevious ? period.previous().key() : null,
					period.next().start().isAfter(now) ? null : period.next().key());
		}
	}

	/**
	 * A setup's win of a finished period (F51).
	 *
	 * @param setup the setup
	 * @param kind the period's kind
	 * @param key its key
	 * @param label as shown
	 */
	public record WinView(long setup, String kind, String key, String label) {
	}

	/**
	 * A setup's place in a period (F51).
	 *
	 * @param kind the period's kind
	 * @param key its key
	 * @param label as shown
	 * @param place its place, {@code null} when not connected
	 * @param elo its rating in the period
	 * @param eloError half the width of its interval
	 * @param games its counted games in the period
	 * @param provisional fewer than 20 games in the period
	 */
	public record PeriodPlace(String kind, String key, String label, Integer place, Double elo, Double eloError,
			int games, boolean provisional) {
	}

	/**
	 * A finished period in the hall of fame (F51).
	 *
	 * @param period the period
	 * @param setups its listed setups
	 * @param users its listed users
	 * @param podium its places 1 to 3 among the listed setups
	 * @param winner its first listed user, or {@code null}
	 */
	public record PeriodSummary(PeriodView period, int setups, int users, List<Rankings.SetupRow> podium,
			Rankings.UserRow winner) {
	}

	/**
	 * A page of the hall of fame.
	 *
	 * @param total finished periods of the kind
	 * @param page the page, from 0
	 * @param pageSize periods per page
	 * @param periods this page's periods, newest first
	 */
	public record PeriodsPage(int total, int page, int pageSize, List<PeriodSummary> periods) {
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
	 * @param current its places in the current month, season and year where it played (F51)
	 * @param podiums the finished periods in which it placed 1 to 3 among the listed setups, newest first (F51)
	 */
	public record SetupView(String variant, Rankings.SetupRow setup, List<RankingStore.HistoryPoint> history,
			List<IdName> idNames, List<TournamentPoints> tournaments, int otherTournaments,
			List<Rankings.SetupRow> otherSetups, List<PeriodPlace> current, List<PeriodPlace> podiums) {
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

	/**
	 * A ranking: all time, or with {@code period} the current or, with {@code at}, an earlier month, season or year
	 * (F51).
	 */
	@GetMapping("/{variant}")
	public Mono<ResponseEntity<RankingView>> ranking(@PathVariable String variant,
			@RequestParam(defaultValue = "all") String period, @RequestParam(required = false) String at) {
		Variant wanted = variant(variant);
		if (wanted == null) {
			return Mono.just(ResponseEntity.notFound().build());
		}
		if (period.equals("all")) {
			return wins(wanted).flatMap(wins -> rankings.ranking(wanted)
				.flatMap(ranking -> store
					.ratingsOn(wanted, LocalDate.ofInstant(ranking.computedAt(), ZoneOffset.UTC).minusDays(WEEK))
					.collectList()
					.map(weekAgo -> new RankingView(variant, ranking.computedAt(), ranking.setups(), ranking.users(),
							weekAgo, null, wins)))
				.defaultIfEmpty(new RankingView(variant, null, List.of(), List.of(), List.of(), null, wins)))
				.map(ResponseEntity::ok);
		}
		Period.Kind kind = Period.Kind.of(period);
		Instant now = Instant.now();
		Period wantedPeriod = at == null ? kind == null ? null : Period.containing(kind, now) : Period.of(kind, at);
		if (wantedPeriod == null) {
			return Mono.just(ResponseEntity.badRequest().build());
		}
		if (wantedPeriod.start().isAfter(now)) {
			return Mono.just(ResponseEntity.notFound().build());
		}
		Mono<Boolean> hasPrevious = periods.frozenKeys(wanted, kind)
			.any(key -> key.equals(wantedPeriod.previous().key()));
		Mono<RankingView> frozen = periods.frozen(wanted, wantedPeriod)
			.zipWith(Mono.zip(hasPrevious, wins(wanted)))
			.map(all -> new RankingView(variant, all.getT1().frozenAt(), all.getT1().setups(), all.getT1().users(),
					List.of(), PeriodView.of(wantedPeriod, true, all.getT2().getT1(), now), all.getT2().getT2()));
		Mono<RankingView> current = rankings.current(wanted, kind)
			.filter(computed -> computed.period().equals(wantedPeriod))
			.zipWith(Mono.zip(hasPrevious, wins(wanted)))
			.map(all -> new RankingView(variant, all.getT1().ranking().computedAt(), all.getT1().ranking().setups(),
					all.getT1().ranking().users(), List.of(),
					PeriodView.of(wantedPeriod, false, all.getT2().getT1(), now), all.getT2().getT2()));
		return frozen.switchIfEmpty(current).map(ResponseEntity::ok).defaultIfEmpty(ResponseEntity.notFound().build());
	}

	private Mono<List<WinView>> wins(Variant variant) {
		return periods.wins(variant)
			.map(win -> new WinView(win.setup(), win.period().kind().value(), win.period().key(), win.period().label()))
			.collectList();
	}

	/** The hall of fame (F51): the finished periods of a kind, newest first, with their podiums, in pages. */
	@GetMapping("/{variant}/periods")
	public Mono<ResponseEntity<PeriodsPage>> periods(@PathVariable String variant, @RequestParam String kind,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "" + PERIODS_PAGE) int size) {
		Variant wanted = variant(variant);
		Period.Kind wantedKind = Period.Kind.of(kind);
		if (wanted == null) {
			return Mono.just(ResponseEntity.notFound().build());
		}
		if (wantedKind == null || page < 0 || size < 1 || size > 100) {
			return Mono.just(ResponseEntity.badRequest().build());
		}
		Instant now = Instant.now();
		return periods.finished(wanted, wantedKind).collectList().flatMap(all -> {
			List<Period> shown = all.stream().skip((long) page * size).limit(size).toList();
			return Flux.fromIterable(shown)
				.concatMap(period -> periods.frozen(wanted, period)
					.map(frozen -> summary(frozen, all.contains(period.previous()), now)))
				.collectList()
				.map(summaries -> ResponseEntity.ok(new PeriodsPage(all.size(), page, size, summaries)));
		});
	}

	static PeriodSummary summary(PeriodStore.Frozen frozen, boolean hasPrevious, Instant now) {
		List<Rankings.SetupRow> listed = frozen.setups()
			.stream()
			.filter(row -> row.connected() && !row.provisional())
			.toList();
		List<Rankings.UserRow> users = frozen.users().stream().filter(row -> !row.provisional()).toList();
		return new PeriodSummary(PeriodView.of(frozen.period(), true, hasPrevious, now), listed.size(), users.size(),
				listed.stream().limit(3).toList(), users.isEmpty() ? null : users.getFirst());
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
				rankings.ranking(wanted).map(List::of).defaultIfEmpty(List.of()), director.visible(viewer),
				current(wanted, id), periods.podiums(wanted, id).map(RankingController::place).collectList())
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
				return ResponseEntity.ok(view(variant, row, all.getT1(), games, id, all.getT3(), others, all.getT4(),
						all.getT5()));
			});
	}

	/** A setup's places in the current month, season and year where it played (F51). */
	private Mono<List<PeriodPlace>> current(Variant variant, long setup) {
		return Flux.fromArray(Period.Kind.values())
			.concatMap(kind -> rankings.current(variant, kind))
			.concatMap(current -> Mono.justOrEmpty(current.ranking()
				.setups()
				.stream()
				.filter(row -> row.id() == setup)
				.findFirst()
				.map(row -> new PeriodPlace(current.period().kind().value(), current.period().key(),
						current.period().label(), row.place(), row.elo(), row.eloError(), row.games(),
						row.provisional()))))
			.collectList();
	}

	private static PeriodPlace place(PeriodStore.Placed placed) {
		return new PeriodPlace(placed.period().kind().value(), placed.period().key(), placed.period().label(),
				placed.place(), placed.elo(), placed.error(), placed.games(), false);
	}

	static SetupView view(String variant, Rankings.SetupRow row, List<RankingStore.HistoryPoint> history,
			List<Rankings.RatedGame> games, long setup, Set<UUID> visible, List<Rankings.SetupRow> otherSetups,
			List<PeriodPlace> current, List<PeriodPlace> podiums) {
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
				List.copyOf(otherSetups), List.copyOf(current), List.copyOf(podiums));
	}

	private static Variant variant(String value) {
		return switch (value) {
			case "standard" -> Variant.STANDARD;
			case "chess960" -> Variant.CHESS960;
			default -> null;
		};
	}
}
