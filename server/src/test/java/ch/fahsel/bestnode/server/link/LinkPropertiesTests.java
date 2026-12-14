package ch.fahsel.bestnode.server.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.fahsel.bestnode.protocol.Limits;
import ch.fahsel.bestnode.protocol.ProtocolVersion;
import ch.fahsel.bestnode.protocol.Version;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

/** The oldest protocol a client may speak (F27). */
class LinkPropertiesTests {

	@Test
	void theMinimumProtocolIsAVersionFromHardLimitsToTheServersOwn() {
		assertThat(properties("0.13").minimum()).isEqualTo(new Version(0, Limits.SINCE_MINOR));
		assertThat(properties(" 0." + ProtocolVersion.MINOR + " ").minimum()).isEqualTo(Version.current());
		for (String wrong : new String[] { "0.12", "0." + (ProtocolVersion.MINOR + 1), "1.0", "0", "latest", "" }) {
			assertThatThrownBy(() -> properties(wrong)).as(wrong)
				.isInstanceOf(IllegalArgumentException.class)
				.hasMessageContaining("bestnode.link.minimum-protocol");
		}
	}

	private static LinkProperties properties(String minimumProtocol) {
		return new LinkProperties(Duration.ofSeconds(10), Duration.ofSeconds(5), 5, DataSize.ofKilobytes(64), null, 64,
				minimumProtocol);
	}
}
