package ch.fahsel.bestnode.protocol;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProtocolVersionTests {

	@Test
	void onlyTheSameMajorVersionIsCompatible() {
		assertThat(ProtocolVersion.isCompatible(ProtocolVersion.MAJOR)).isTrue();
		assertThat(ProtocolVersion.isCompatible(ProtocolVersion.MAJOR + 1)).isFalse();
	}
}
