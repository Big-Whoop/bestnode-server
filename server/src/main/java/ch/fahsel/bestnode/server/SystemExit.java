package ch.fahsel.bestnode.server;

import org.springframework.stereotype.Component;

/** The server's {@link ApplicationExit}: {@link System#exit}, which runs Spring's shutdown hook. */
@Component
class SystemExit implements ApplicationExit {

	@Override
	public void exit(int code) {
		System.exit(code);
	}
}
