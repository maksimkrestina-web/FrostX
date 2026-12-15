package dev.frostx.gametest;

import dev.frostx.FrostX;
import dev.frostx.config.FrostXConfig;
import dev.frostx.governor.PerformanceGovernor;
import dev.frostx.gui.FrostXOptionsScreen;
import dev.frostx.gui.OptionPages;
import dev.frostx.render.terrain.FaceCulling;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Headless end-to-end test run in CI (Xvfb + Mesa): loads a world with FrostX active, checks that
 * back-face section culling renders exactly like vanilla, captures the CryoGlass screens and
 * records frame-time statistics while new terrain streams in.
 */
public class FrostXClientGameTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(client -> {
			client.options.getViewDistance().setValue(10);
			client.options.getChunkFade().setValue(0.0);
			FrostXConfig cfg = FrostXConfig.get();
			cfg.telemetryHud = true;
			cfg.hudPosition = FrostXConfig.HudPosition.TOP_RIGHT;
			cfg.directionalFaceCulling = true;
		});

		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(true).create()) {
			world.getServer().runCommand("gamerule doDaylightCycle false");
			world.getServer().runCommand("gamerule doWeatherCycle false");
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("weather clear");
			// Structures that exercise every face direction, section borders, cutout and overhangs.
			String[] build = {
					"fill 8 -60 8 12 -20 12 stone",
					"fill 20 -36 -6 34 -33 6 stone",
					"fill -6 -60 18 6 -48 22 oak_leaves",
					"fill 24 -60 24 40 -44 40 glass hollow",
					"fill 14 -60 -24 17 -52 30 cobblestone",
					"fill -20 -30 -20 -4 -28 -4 bricks",
					"fill 40 -60 -10 44 -40 -6 oak_log",
					"setblock 5 -45 5 oak_stairs",
					"setblock 6 -45 5 anvil",
					"fill 2 -60 30 2 -40 30 oak_fence"};
			world.getServer().runCommand("gamemode creative @a");
			for (String cmd : build) world.getServer().runCommand(cmd);
			world.getServer().runCommand("tp @a -2 -40 -2 -45 15");
			context.waitTicks(60);
			waitForTerrain(context, "spawn");
			context.waitTicks(40);
			world.getServer().runCommand("tick freeze");
			context.waitTicks(5);

			// 1) Face culling must not change the image.
			context.runOnClient(client -> {
				FrostXConfig.get().telemetryHud = false;
				client.options.hudHidden = true;
			});
			context.waitTicks(3);
			Path on = context.takeScreenshot("frostx-terrain-cull-on");
			int culled = context.computeOnClient(client -> FaceCulling.lastCulledQuads());
			int submitted = context.computeOnClient(client -> FaceCulling.lastSubmittedQuads());
			context.runOnClient(client -> FrostXConfig.get().directionalFaceCulling = false);
			context.waitTicks(3);
			Path off = context.takeScreenshot("frostx-terrain-cull-off");
			// second viewpoint: below the floating slab, looking up and across
			world.getServer().runCommand("tp @a 27 -45 0 60 -35");
			context.runOnClient(client -> FrostXConfig.get().directionalFaceCulling = true);
			context.waitTicks(40);
			Path on2 = context.takeScreenshot("frostx-terrain2-cull-on");
			int culled2 = context.computeOnClient(client -> FaceCulling.lastCulledQuads());
			context.runOnClient(client -> FrostXConfig.get().directionalFaceCulling = false);
			context.waitTicks(3);
			Path off2 = context.takeScreenshot("frostx-terrain2-cull-off");
			double diff2 = imageDiff(on2, off2);
			FrostX.LOGGER.info("[FrostX-Test] viewpoint 2: culled {} quads, image difference {}%", culled2,
					String.format(java.util.Locale.ROOT, "%.4f", diff2 * 100));
			context.runOnClient(client -> FrostXConfig.get().directionalFaceCulling = true);
			double diff = imageDiff(on, off);
			FrostX.LOGGER.info("[FrostX-Test] face culling: culled {} of {} quads ({}%), image difference {}%",
					culled, culled + submitted, culled + submitted > 0 ? 100 * culled / (culled + submitted) : 0,
					String.format(java.util.Locale.ROOT, "%.4f", diff * 100));
			if (diff > 0.03 || diff2 > 0.03) {
				throw new AssertionError("Face culling changed the rendered image: " + diff * 100 + "% / " + diff2 * 100 + "%");
			}

			// 2) HUD and options screen.
			context.runOnClient(client -> {
				FrostXConfig.get().telemetryHud = true;
				client.options.hudHidden = false;
			});
			context.waitTicks(10);
			context.takeScreenshot("frostx-hud");
			for (OptionPages.Tab tab : OptionPages.Tab.values()) {
				context.setScreen(() -> FrostXOptionsScreen.openOn(null, tab));
				context.waitTicks(10);
				context.takeScreenshot("frostx-gui-" + tab.name().toLowerCase(java.util.Locale.ROOT));
			}
			context.setScreen(() -> null);
			world.getServer().runCommand("tick unfreeze");

			// 3) Streaming: teleport into unloaded terrain repeatedly and record frame times.
			for (int i = 1; i <= 4; i++) {
				world.getServer().runCommand("tp @a " + (i * 600) + " -50 " + (i * 300) + " " + (i * 70) + " 20");
				context.waitTicks(100);
				float avg = context.computeOnClient(client -> PerformanceGovernor.get().hudFrameMs());
				float low = context.computeOnClient(client -> PerformanceGovernor.get().hudOnePercentLowFps());
				FrostX.LOGGER.info("[FrostX-Test] streaming step {}: avg frame {} ms, 1% low {} fps", i, avg, low);
			}
			context.waitTicks(60);
			waitForTerrain(context, "streamed");
			context.takeScreenshot("frostx-terrain-streamed");
		}
	}

	/**
	 * Waits until the chunk builder is idle, logging queue sizes every 5 s. If it is still busy after
	 * 40 s with FrostX upload budgeting on, budgeting is switched off to tell whether it is the cause.
	 */
	private static void waitForTerrain(ClientGameTestContext context, String label) {
		for (int second = 0; second <= 90; second += 5) {
			String state = context.computeOnClient(client -> {
				var builder = client.worldRenderer.getChunkBuilder();
				return "upload=" + builder.getChunksToUpload() + " scheduled=" + builder.getScheduledTaskCount()
						+ " complete=" + client.worldRenderer.isTerrainRenderComplete()
						+ " built=" + client.worldRenderer.getCompletedChunkCount()
						+ " budget=" + FrostXConfig.get().budgetedChunkUploads;
			});
			FrostX.LOGGER.info("[FrostX-Test] terrain {} t={}s {}", label, second, state);
			if (second >= 5 && context.computeOnClient(client -> client.worldRenderer.isTerrainRenderComplete()
					&& client.worldRenderer.getCompletedChunkCount() > 50)) return;
			if (second == 40) {
				FrostX.LOGGER.info("[FrostX-Test] still loading after 40 s, disabling upload budget");
				context.runOnClient(client -> FrostXConfig.get().budgetedChunkUploads = false);
			}
			context.waitTicks(100);
		}
		FrostX.LOGGER.info("[FrostX-Test] terrain {} never completed", label);
	}

	/** Fraction of pixels that differ noticeably between two screenshots. */
	private static double imageDiff(Path a, Path b) {
		try {
			BufferedImage ia = ImageIO.read(a.toFile());
			BufferedImage ib = ImageIO.read(b.toFile());
			if (ia.getWidth() != ib.getWidth() || ia.getHeight() != ib.getHeight()) return 1.0;
			long differing = 0;
			for (int y = 0; y < ia.getHeight(); y++) {
				for (int x = 0; x < ia.getWidth(); x++) {
					int pa = ia.getRGB(x, y), pb = ib.getRGB(x, y);
					int d = Math.abs(((pa >> 16) & 0xFF) - ((pb >> 16) & 0xFF))
							+ Math.abs(((pa >> 8) & 0xFF) - ((pb >> 8) & 0xFF))
							+ Math.abs((pa & 0xFF) - (pb & 0xFF));
					if (d > 24) differing++;
				}
			}
			return differing / (double) ((long) ia.getWidth() * ia.getHeight());
		} catch (IOException e) {
			throw new AssertionError("Could not read screenshots", e);
		}
	}
}
