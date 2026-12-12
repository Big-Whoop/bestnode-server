package ch.fahsel.bestnode.server.support;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Message;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

/**
 * A client for tests that speaks the protocol over a real WebSocket (the JDK's, so that the client side does
 * not share code with the server). It records what the server sends and can answer automatically through
 * {@code responder}.
 */
public final class TestClient implements AutoCloseable {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final HttpClient HTTP = HttpClient.newHttpClient();

	private final BlockingQueue<Message> received = new LinkedBlockingQueue<>();

	private final CompletableFuture<Close> closed = new CompletableFuture<>();

	private final WebSocket socket;

	private TestClient(URI uri, Function<Message, Flux<Message>> responder) {
		try {
			socket = HTTP.newWebSocketBuilder().buildAsync(uri, new Listener(responder)).get(10, TimeUnit.SECONDS);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new AssertionError("interrupted", e);
		}
		catch (ExecutionException | TimeoutException e) {
			throw new AssertionError("could not connect to " + uri, e);
		}
	}

	/** Connects without answering anything by itself. */
	public static TestClient connect(URI uri) {
		return new TestClient(uri, message -> Flux.empty());
	}

	/** Connects and answers every message the server sends with what {@code responder} returns. */
	public static TestClient connect(URI uri, Function<Message, Flux<Message>> responder) {
		return new TestClient(uri, responder);
	}

	public void send(Message message) {
		sendRaw(JSON.writeValueAsString(message));
	}

	/** Sends text that is not necessarily a message. */
	public synchronized void sendRaw(String text) {
		socket.sendText(text, true).join();
	}

	/** The next message of this type, skipping others; fails after {@code timeout}. */
	public <T extends Message> T next(Class<T> type, Duration timeout) {
		long until = System.nanoTime() + timeout.toNanos();
		while (true) {
			long left = until - System.nanoTime();
			Message message;
			try {
				message = received.poll(Math.max(0, left), TimeUnit.NANOSECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new AssertionError("interrupted", e);
			}
			assertThat(message).as("a %s within %s", type.getSimpleName(), timeout).isNotNull();
			if (type.isInstance(message)) {
				return type.cast(message);
			}
		}
	}

	/** Whether no message of this type arrives within {@code time}. */
	public boolean receivesNo(Class<? extends Message> type, Duration time) {
		long until = System.nanoTime() + time.toNanos();
		while (System.nanoTime() < until) {
			Message message;
			try {
				message = received.poll(until - System.nanoTime(), TimeUnit.NANOSECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new AssertionError("interrupted", e);
			}
			if (type.isInstance(message)) {
				return false;
			}
		}
		return true;
	}

	/** The close code and reason the server sent; fails if it does not close within {@code timeout}. */
	public Close closeStatus(Duration timeout) {
		try {
			return closed.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new AssertionError("interrupted", e);
		}
		catch (ExecutionException | TimeoutException e) {
			throw new AssertionError("the server did not close within " + timeout, e);
		}
	}

	@Override
	public void close() {
		socket.abort();
	}

	/**
	 * How the server closed.
	 *
	 * @param getCode the close code
	 * @param getReason the reason
	 */
	public record Close(int getCode, String getReason) {
	}

	private final class Listener implements WebSocket.Listener {

		private final Function<Message, Flux<Message>> responder;

		private final StringBuilder text = new StringBuilder();

		Listener(Function<Message, Flux<Message>> responder) {
			this.responder = responder;
		}

		@Override
		public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
			text.append(data);
			if (last) {
				Message message = JSON.readValue(text.toString(), Message.class);
				text.setLength(0);
				received.add(message);
				responder.apply(message).doOnNext(TestClient.this::send).blockLast();
			}
			webSocket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
			closed.complete(new Close(statusCode, reason));
			return null;
		}

		@Override
		public void onError(WebSocket webSocket, Throwable error) {
			closed.complete(new Close(-1, String.valueOf(error)));
		}
	}
}
