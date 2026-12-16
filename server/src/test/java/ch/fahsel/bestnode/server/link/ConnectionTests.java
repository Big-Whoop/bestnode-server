package ch.fahsel.bestnode.server.link;

import static org.assertj.core.api.Assertions.assertThat;

import ch.fahsel.bestnode.protocol.Color;
import ch.fahsel.bestnode.protocol.End;
import ch.fahsel.bestnode.protocol.Hold;
import ch.fahsel.bestnode.protocol.Message;
import ch.fahsel.bestnode.protocol.Result;
import ch.fahsel.bestnode.protocol.Stop;
import ch.fahsel.bestnode.protocol.Termination;
import ch.fahsel.bestnode.protocol.Version;
import ch.fahsel.bestnode.server.account.ClientRevocations;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Sinks;

class ConnectionTests {

	private static final UUID GAME = UUID.fromString("00000000-0000-0000-0000-000000000015");

	private static final End ADJUDICATED = new End(GAME, Color.WHITE, Result.DRAW, Termination.ADJUDICATION,
			"move limit: 200 moves");

	@Test
	void aClientOfProtocol09ReadsTheTerminationAdjudication() {
		assertThat(connection(new Version(0, 9)).readable(ADJUDICATED)).isEqualTo(ADJUDICATED);
		assertThat(connection(Version.current()).readable(ADJUDICATED)).isEqualTo(ADJUDICATED);
	}

	@Test
	void anOlderClientGetsNormalWithTheSameReason() {
		assertThat(connection(new Version(0, 8)).readable(ADJUDICATED)).isEqualTo(
				new End(GAME, Color.WHITE, Result.DRAW, Termination.NORMAL, "move limit: 200 moves"));
		var other = new End(GAME, Color.BLACK, Result.DRAW, Termination.TIME_FORFEIT, "x");
		assertThat(connection(new Version(0, 8)).readable(other)).isEqualTo(other);
	}

	@Test
	void aClientBeforeProtocol014IsToldToStopInsteadOfToHold() {
		var hold = new Hold(GAME, Color.WHITE);
		assertThat(connection(Version.current()).readable(hold)).isEqualTo(hold);
		assertThat(connection(new Version(0, 14)).readable(hold)).isEqualTo(hold);
		assertThat(connection(new Version(0, 13)).readable(hold)).isEqualTo(new Stop(GAME, Color.WHITE));
	}

	private static Connection connection(Version protocol) {
		return new Connection("a", null, Sinks.many().unicast().<Message>onBackpressureBuffer(), new RoundTrips(5),
				new ClientRegistry(new ClientRevocations()), 8, protocol);
	}

	@Test
	void takesTheProcessorAClientNamesOrTreatsItAsUnknown() {
		assertThat(Connection.processor(" AMD Ryzen 9 7950X 16-Core Processor "))
			.isEqualTo("AMD Ryzen 9 7950X 16-Core Processor");
		assertThat(Connection.processor(null)).isNull();
		assertThat(Connection.processor("  ")).isNull();
		assertThat(Connection.processor("x\ny")).isNull();
		assertThat(Connection.processor("x".repeat(101))).isNull();
	}
}
