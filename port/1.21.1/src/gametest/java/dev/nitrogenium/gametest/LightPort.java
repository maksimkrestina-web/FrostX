package dev.nitrogenium.gametest;

import dev.nitrogenium.gametest.harness.ClientGameTestContext;
import dev.nitrogenium.gametest.harness.TestSingleplayerContext;

import dev.nitrogenium.cull.Particles;

/** Counts particles. */
public class LightPort {
	public void runTest(ClientGameTestContext c) {
		try (TestSingleplayerContext sp = c.createWorld("nitro-light-7")) {
			for (int i = 0; i < 40; i++) {
				if (i == 10) sp.getServer().runOnServer(server -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "execute at @a run tp @a ~ ~30 ~"));
				if (i == 25) c.runOnClient(client -> {
					for (int k = 0; k < 300; k++) client.particleEngine.createParticle(net.minecraft.core.particles.ParticleTypes.FLAME, client.player.getX(), client.player.getY() + 1.5, client.player.getZ(), 0, 0, 0);
				});
				c.waitTicks(5);
				String s = c.computeOnClient(client -> "live " + Particles.live() + " real " + client.particleEngine.countParticles() + " y " + client.player.getY() + " paused " + client.isPaused());
				System.out.println("[Light] " + i + ": " + s);
			}
		}
		System.out.println("[Light] end");
	}
}
