package ch.fahsel.bestnode.server.tablebase;

import java.nio.file.Path;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Where the Syzygy WDL tables are (F16, ADR 0028).
 *
 * @param syzygyPaths the directories with the tables; empty for none
 * @param maxPieces the most pieces used of the largest complete set, 3 to 7
 */
@ConfigurationProperties("bestnode.tablebases")
public record TablebaseProperties(@DefaultValue List<Path> syzygyPaths, @DefaultValue("7") int maxPieces) {

	public TablebaseProperties {
		syzygyPaths = syzygyPaths == null ? List.of() : List.copyOf(syzygyPaths);
		if (maxPieces < 3 || maxPieces > 7) {
			throw new IllegalArgumentException("bestnode.tablebases.max-pieces must be 3 to 7, not " + maxPieces);
		}
	}
}
