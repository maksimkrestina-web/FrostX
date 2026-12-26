package dev.nitrogenium.util.net;

import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.multiplayer.resolver.ServerNameResolver;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Optional;

/** Asks every two seconds whether a server can be reached: opens a connection and closes it. On a thread of its own. */
final class Knock {
	private static volatile int current;
	private static volatile boolean answered;

	private Knock() {
	}

	static synchronized void start(String address) {
		int own = ++current;
		answered = false;
		Thread t = new Thread(() -> run(address, own), "Nitrogenium knock");
		t.setDaemon(true);
		t.start();
	}

	static synchronized void stop() {
		current++;
		answered = false;
	}

	static boolean answered() {
		return answered;
	}

	private static void run(String address, int own) {
		while (own == current) {
			try {
				Thread.sleep(2000);
				Optional<InetSocketAddress> at = ServerNameResolver.DEFAULT.resolveAddress(ServerAddress.parseString(address)).map(a -> a.asInetSocketAddress());
				if (at.isPresent()) {
					try (Socket s = new Socket()) {
						s.connect(at.get(), 2500);
						if (own == current) answered = true;
						return;
					}
				}
			} catch (InterruptedException e) {
				return;
			} catch (Exception e) {
				// not yet
			}
		}
	}
}
