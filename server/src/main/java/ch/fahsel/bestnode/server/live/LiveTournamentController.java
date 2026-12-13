package ch.fahsel.bestnode.server.live;

import ch.fahsel.bestnode.server.account.Account;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import ch.fahsel.bestnode.server.tournament.TournamentDirector;
import ch.fahsel.bestnode.server.tournament.TournamentEvent;
import ch.fahsel.bestnode.server.tournament.TournamentEvents;
import ch.fahsel.bestnode.server.tournament.TournamentView;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * A tournament's live events over SSE: a {@code snapshot}, then {@code entry}, {@code settings}, {@code status},
 * {@code pairing}, {@code gameStarted}, {@code result}, {@code standings} and {@code deleted}, with a heartbeat.
 */
@RestController
public class LiveTournamentController {

	private final TournamentDirector director;

	private final TournamentEvents events;

	private final LiveProperties properties;

	private final Followers followers;

	public LiveTournamentController(TournamentDirector director, TournamentEvents events, LiveProperties properties,
			Followers followers) {
		this.director = director;
		this.events = events;
		this.properties = properties;
		this.followers = followers;
	}

	/** The events; a {@code viewer}, a browser tab's random id, is there while it has them open (ADR 0025). */
	@GetMapping(path = "/api/tournaments/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
	public Mono<ResponseEntity<Flux<ServerSentEvent<Object>>>> events(@AuthenticationPrincipal Account account,
			@PathVariable UUID id, @RequestParam(required = false) UUID viewer) {
		return director.view(id, account)
			.map(found -> ResponseEntity.ok()
				.contentType(MediaType.TEXT_EVENT_STREAM)
				.body(LiveController.withHeartbeat(followers.watched(viewer, null, stream(id)), properties.heartbeat())))
			.defaultIfEmpty(ResponseEntity.notFound().build());
	}

	/**
	 * The snapshot, then every later event. The events are listened to before the snapshot is asked for; those
	 * that the snapshot already contains, by version, are dropped.
	 */
	Flux<LiveEvent> stream(UUID id) {
		return Flux.defer(() -> {
			List<TournamentEvent> early = new ArrayList<>();
			long[] snapshotVersion = { -1 };
			Flux<Object> live = events.events()
				.filter(event -> event.tournamentId().equals(id))
				.onBackpressureBuffer(properties.subscriberBuffer())
				.cast(Object.class);
			return Flux.merge(live, director.view(id).cast(Object.class)).concatMap(item -> {
				if (item instanceof TournamentView view) {
					snapshotVersion[0] = view.version();
					List<LiveEvent> out = new ArrayList<>();
					out.add(new LiveEvent(LiveEvent.SNAPSHOT, view.version(), view));
					early.stream().filter(event -> event.version() > view.version()).map(LiveTournamentController::live).forEach(out::add);
					early.clear();
					return Flux.fromIterable(out);
				}
				TournamentEvent event = (TournamentEvent) item;
				if (snapshotVersion[0] < 0) {
					early.add(event);
					return Flux.empty();
				}
				return event.version() > snapshotVersion[0] ? Flux.just(live(event)) : Flux.empty();
			}).takeUntil(event -> event.type().equals(TournamentEvent.DELETED));
		});
	}

	private static LiveEvent live(TournamentEvent event) {
		return new LiveEvent(event.type(), event.version(), event.data());
	}
}
