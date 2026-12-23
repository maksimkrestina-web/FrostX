package dev.nitrogenium.gametest.harness;

import net.minecraft.client.server.IntegratedServer;

/** The running single-player world. */
public final class TestSingleplayerContext implements AutoCloseable {
	private final ClientGameTestContext context;
	private final Server server = new Server();

	TestSingleplayerContext(ClientGameTestContext context) {
		this.context = context;
	}

	public Server getServer() {
		return server;
	}

	public final class Server {
		public void runOnServer(java.util.function.Consumer<IntegratedServer> work) {
			IntegratedServer s = context.computeOnClient(c -> c.getSingleplayerServer());
			s.submit(() -> work.accept(s)).join();
		}

		/** Runs a command as the server and returns when it is done. */
		public void runCommand(String command) {
			IntegratedServer s = context.computeOnClient(c -> c.getSingleplayerServer());
			s.submit(() -> s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), command)).join();
		}
	}

	/** The process ends right after the test: nothing to clean up. */
	@Override
	public void close() {
	}
}
