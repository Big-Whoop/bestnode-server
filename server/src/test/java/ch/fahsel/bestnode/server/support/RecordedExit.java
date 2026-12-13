package ch.fahsel.bestnode.server.support;

import ch.fahsel.bestnode.server.ApplicationExit;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * Replaces {@code System.exit} in every Spring test, so that a server that must not go on, such as yolo mode on a
 * database with users, ends the test instead of the JVM. Records the codes.
 */
@Component
@Primary
public class RecordedExit implements ApplicationExit {

	private final List<Integer> codes = new CopyOnWriteArrayList<>();

	@Override
	public void exit(int code) {
		codes.add(code);
	}

	public List<Integer> codes() {
		return codes;
	}
}
