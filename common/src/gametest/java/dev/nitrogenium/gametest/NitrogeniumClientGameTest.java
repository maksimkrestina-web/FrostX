package dev.nitrogenium.gametest;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.governor.NitrogeniumRuntime;
import dev.nitrogenium.render.region.RegionRenderer;
import dev.nitrogenium.util.FreeLook;
import dev.nitrogenium.util.Utilities;
import dev.nitrogenium.util.Zoom;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.governor.PerformanceGovernor;
import dev.nitrogenium.gui.NitrogeniumOptionsScreen;
import dev.nitrogenium.gui.OptionPages;
import dev.nitrogenium.render.terrain.FaceCulling;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;

/**
 * Headless end-to-end test run in CI (Xvfb + Mesa): loads a world with Nitrogenium active, checks that
 * back-face section culling renders exactly like vanilla, captures the CryoGlass screens and
 * records frame-time statistics while new terrain streams in.
 */
public class NitrogeniumClientGameTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		// Russian UI, so the screenshots show the Russian text
		context.runOnClient(client -> {
			client.options.languageCode = "ru_ru";
			client.getLanguageManager().setSelected("ru_ru");
		});
		context.runOnClient(client -> client.reloadResourcePacks());
		context.waitTicks(40);
		// the driver workaround must turn anisotropic filtering off with a value the option accepts
		context.runOnClient(client -> {
			var anisotropy = client.options.maxAnisotropyBit();
			int off = dev.nitrogenium.NitrogeniumClient.lowestAccepted(anisotropy, -1);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] anisotropic filtering off value: {}", off);
			if (off < 0 || anisotropy.values().validateValue(off).isEmpty()) {
				throw new AssertionError("No accepted 'off' value for anisotropic filtering");
			}
		});
		context.runOnClient(client -> {
			client.options.renderDistance().set(10);
			client.options.chunkSectionFadeInTime().set(0.0);
			// the loading screen's background blur takes seconds per frame on a software GPU, and the
			// game test runs client and server in lock-step, so world generation crawls without this
			client.options.menuBackgroundBlurriness().set(0);
			NitrogeniumConfig cfg = NitrogeniumConfig.get();
			cfg.telemetryHud = true;
			cfg.hudPosition = NitrogeniumConfig.HudPosition.TOP_RIGHT;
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
					"fill 2 -60 30 2 -40 30 oak_fence",
					"fill -25 -61 28 -25 -48 40 stone",
					"setblock -20 -60 31 chest",
					"summon armor_stand -20 -60 34 {NoGravity:1b}",
					"summon armor_stand 63 -60 57 {NoGravity:1b,ShowArms:1b}",
					"summon pig 57 -60 62 {NoAI:1b}",
					"give @a diamond_pickaxe[damage=1555]",
					"item replace entity @a armor.chest with iron_chestplate"};
			world.getServer().runCommand("gamemode creative @a");
			for (String cmd : build) world.getServer().runCommand(cmd);
			world.getServer().runCommand("tp @a -2 -40 -2 -45 15");
			context.waitTicks(60);
			waitForTerrain(context, "spawn");
			context.waitTicks(40);
			world.getServer().runCommand("tick freeze");
			context.waitTicks(5);

			boolean companion = dev.nitrogenium.compat.Compat.SODIUM;
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] companion mode {}, iris {}, shaders active {}", companion,
					dev.nitrogenium.compat.Compat.IRIS, context.computeOnClient(client -> dev.nitrogenium.compat.Compat.shadersActive()));
			if (companion) {
				context.runOnClient(client -> client.options.hideGui = true);
				context.waitTicks(40);
				context.takeScreenshot("nitrogenium-iris-world");
				float irisMs = measureFrameMs(context);
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] companion frame {} ms", String.format(java.util.Locale.ROOT, "%.1f", irisMs));
			}
			if (!companion) {
			// 0) Region renderer vs vanilla terrain path: identical image, far fewer draw calls.
			context.runOnClient(client -> {
				NitrogeniumConfig.get().telemetryHud = false;
				client.options.hideGui = true;
			});
			context.waitTicks(20);
			Path regions = context.takeScreenshot("nitrogenium-terrain-regions");
			int regionDraws = context.computeOnClient(client -> RegionRenderer.lastDrawCalls());
			int batched = context.computeOnClient(client -> RegionRenderer.lastSectionsBatched());
			String arenaInfo = context.computeOnClient(client -> String.format(java.util.Locale.ROOT,
					"%d regions, arenas %.1f MB (%.1f MB used), %d repacks", RegionRenderer.regionCount(),
					RegionRenderer.arenaBytes() / 1048576.0, RegionRenderer.usedBytes() / 1048576.0, RegionRenderer.repackCount()));
			float regionMs = measureFrameMs(context);
			context.runOnClient(client -> {
				NitrogeniumConfig.get().drawBackend = NitrogeniumConfig.DrawBackend.VANILLA;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "vanilla-path");
			context.waitTicks(20);
			Path vanillaPath = context.takeScreenshot("nitrogenium-terrain-vanilla-path");
			int vanillaDraws = context.computeOnClient(client -> RegionRenderer.lastDrawCalls());
			int leftover = context.computeOnClient(client -> RegionRenderer.regionCount());
			float vanillaMs = measureFrameMs(context);
			double pathDiff = imageDiff(regions, vanillaPath);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] region renderer: {} draw calls for {} sections ({}), vanilla path: {} draw calls, "
							+ "{} regions left after switching, frame {} ms vs {} ms, image difference {}%",
					regionDraws, batched, arenaInfo, vanillaDraws, leftover,
					String.format(java.util.Locale.ROOT, "%.2f", regionMs), String.format(java.util.Locale.ROOT, "%.2f", vanillaMs),
					String.format(java.util.Locale.ROOT, "%.4f", pathDiff * 100));
			context.runOnClient(client -> {
				NitrogeniumConfig.get().drawBackend = NitrogeniumConfig.DrawBackend.AUTO;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "regions-again");
			context.waitTicks(20);
			Path regions2 = context.takeScreenshot("nitrogenium-terrain-regions-again");
			double againDiff = imageDiff(regions, regions2);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] back to regions: image difference {}%, draw calls {}",
					String.format(java.util.Locale.ROOT, "%.4f", againDiff * 100),
					context.computeOnClient(client -> RegionRenderer.lastDrawCalls()));
			// experimental pooled chunk snapshots: rebuilt terrain must look exactly the same, also on
			// the second rebuild, which reads copies made in arrays the first one handed back
			context.runOnClient(client -> {
				NitrogeniumConfig.get().pooledChunkSnapshots = true;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "pooled-snapshots");
			context.waitTicks(20);
			Path pooled = context.takeScreenshot("nitrogenium-terrain-pooled-snapshots");
			context.runOnClient(client -> RegionRenderer.requestReload());
			context.waitTicks(10);
			waitForTerrain(context, "pooled-snapshots-2");
			context.waitTicks(20);
			Path pooled2 = context.takeScreenshot("nitrogenium-terrain-pooled-snapshots-2");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().pooledChunkSnapshots = false;
				RegionRenderer.requestReload();
			});
			double pooledDiff = imageDiff(regions, pooled);
			double pooled2Diff = imageDiff(regions, pooled2);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] pooled chunk snapshots: image difference {}% first rebuild, {}% second rebuild",
					String.format(java.util.Locale.ROOT, "%.4f", pooledDiff * 100),
					String.format(java.util.Locale.ROOT, "%.4f", pooled2Diff * 100));
			if (Math.max(pooledDiff, pooled2Diff) > 0.001) {
				throw new AssertionError("Pooled chunk snapshots changed the terrain: " + pooled2Diff * 100 + "%");
			}
			context.waitTicks(10);
			waitForTerrain(context, "pooled-off");
			// particle cap within a single tick, and animated texture switches
			int[] particleCounts = context.computeOnClient(client -> {
				NitrogeniumConfig cfg = NitrogeniumConfig.get();
				int before = cfg.maxParticles;
				cfg.maxParticles = 500;
				net.minecraft.client.particle.ParticleEngine pm = client.particleEngine;
				int existing = ((dev.nitrogenium.render.cull.ParticleCounter) pm).nitrogenium$liveParticles();
				net.minecraft.client.player.LocalPlayer p = client.player;
				int created = 0;
				for (int i = 0; i < 3000; i++) {
					if (pm.createParticle(net.minecraft.core.particles.ParticleTypes.FLAME,
							p.getX(), p.getY() + 1.5, p.getZ(), 0.0, 0.0, 0.0) != null) created++;
				}
				int counted = ((dev.nitrogenium.render.cull.ParticleCounter) pm).nitrogenium$liveParticles();
				cfg.animateWater = cfg.animateLava = cfg.animateFire = cfg.animatePortal = cfg.animateOther = false;
				cfg.maxParticles = before;
				return new int[]{existing, created, counted};
			});
			context.waitTicks(1);
			int afterTick = context.computeOnClient(client ->
					((dev.nitrogenium.render.cull.ParticleCounter) client.particleEngine).nitrogenium$liveParticles());
			context.waitTicks(5);
			context.runOnClient(client -> {
				NitrogeniumConfig cfg = NitrogeniumConfig.get();
				cfg.animateWater = cfg.animateLava = cfg.animateFire = cfg.animatePortal = cfg.animateOther = true;
			});
			context.waitTicks(5);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] particle cap 500, 3000 adds in one tick: {} live before, {} created, {} counted, {} after the tick; animations off/on ok",
					particleCounts[0], particleCounts[1], particleCounts[2], afterTick);
			if (particleCounts[1] > Math.max(0, 500 - particleCounts[0]) || afterTick > 500 + 50) {
				throw new AssertionError("Particle cap not applied within a tick: created " + particleCounts[1] + ", after tick " + afterTick);
			}
			// chunk fade-in: fading sections get their own uniform block inside the region path
			context.runOnClient(client -> {
				client.options.chunkSectionFadeInTime().set(1.0);
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "fade");
			context.waitTicks(60);
			Path faded = context.takeScreenshot("nitrogenium-terrain-regions-fade");
			double fadeDiff = imageDiff(regions, faded);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] chunk fade with regions: image difference after fade-in {}%",
					String.format(java.util.Locale.ROOT, "%.4f", fadeDiff * 100));
			context.runOnClient(client -> client.options.chunkSectionFadeInTime().set(0.0));
			context.waitTicks(5);
			if (fadeDiff > 0.03) throw new AssertionError("Fade-in left a different image: " + fadeDiff * 100 + "%");
			// leaves culling: mesh size with and without inner leaf faces
			long leavesOn = context.computeOnClient(client -> RegionRenderer.usedBytes());
			context.runOnClient(client -> {
				NitrogeniumConfig.get().leavesCulling = false;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "leaves-off");
			context.waitTicks(20);
			long leavesOff = context.computeOnClient(client -> RegionRenderer.usedBytes());
			Path leavesOffShot = context.takeScreenshot("nitrogenium-leaves-culling-off");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().leavesCulling = true;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "leaves-on");
			context.waitTicks(20);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] leaves culling: terrain mesh {} KB with, {} KB without, image difference {}%",
					leavesOn / 1024, leavesOff / 1024,
					String.format(java.util.Locale.ROOT, "%.2f", imageDiff(regions, leavesOffShot) * 100));
			if (leavesOn >= leavesOff) throw new AssertionError("Leaves culling removed nothing");
			if (batched == 0) throw new AssertionError("Region renderer drew no sections");
			if (pathDiff > 0.03 || againDiff > 0.03) {
				throw new AssertionError("Region renderer changed the image: " + pathDiff * 100 + "% / " + againDiff * 100 + "%");
			}

			// 1) Face culling must not change the image.
			context.waitTicks(3);
			Path on = context.takeScreenshot("nitrogenium-terrain-cull-on");
			int culled = context.computeOnClient(client -> FaceCulling.lastCulledQuads());
			int submitted = context.computeOnClient(client -> FaceCulling.lastSubmittedQuads());
			context.runOnClient(client -> NitrogeniumConfig.get().directionalFaceCulling = false);
			context.waitTicks(3);
			Path off = context.takeScreenshot("nitrogenium-terrain-cull-off");
			// second viewpoint: below the floating slab, looking up and across
			world.getServer().runCommand("tp @a 27 -45 0 60 -35");
			context.runOnClient(client -> NitrogeniumConfig.get().directionalFaceCulling = true);
			context.waitTicks(40);
			Path on2 = context.takeScreenshot("nitrogenium-terrain2-cull-on");
			int culled2 = context.computeOnClient(client -> FaceCulling.lastCulledQuads());
			context.runOnClient(client -> NitrogeniumConfig.get().directionalFaceCulling = false);
			context.waitTicks(3);
			Path off2 = context.takeScreenshot("nitrogenium-terrain2-cull-off");
			double diff2 = imageDiff(on2, off2);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] viewpoint 2: culled {} quads, image difference {}%", culled2,
					String.format(java.util.Locale.ROOT, "%.4f", diff2 * 100));
			context.runOnClient(client -> NitrogeniumConfig.get().directionalFaceCulling = true);
			double diff = imageDiff(on, off);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] face culling: culled {} of {} quads ({}%), image difference {}%",
					culled, culled + submitted, culled + submitted > 0 ? 100 * culled / (culled + submitted) : 0,
					String.format(java.util.Locale.ROOT, "%.4f", diff * 100));
			if (diff > 0.03 || diff2 > 0.03) {
				throw new AssertionError("Face culling changed the rendered image: " + diff * 100 + "% / " + diff2 * 100 + "%");
			}

			// 1b) Utilities: render scale, zoom, free look (still at viewpoint 2, HUD hidden).
			context.runOnClient(client -> {
				NitrogeniumConfig.get().renderScale = 0.5;
				NitrogeniumConfig.get().upscaleFilter = NitrogeniumConfig.UpscaleFilter.BILINEAR;
			});
			context.waitTicks(5);
			Path half = context.takeScreenshot("nitrogenium-scale-50");
			double active = context.computeOnClient(client -> NitrogeniumRuntime.activeRenderScale());
			double scaleDiff = imageDiff(off2, half);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] render scale 50%: active {}, difference to native {}%, brightness native {} / scaled {}",
					active, String.format(java.util.Locale.ROOT, "%.2f", scaleDiff * 100),
					String.format(java.util.Locale.ROOT, "%.1f", brightness(off2)),
					String.format(java.util.Locale.ROOT, "%.1f", brightness(half)));
			if (Math.abs(active - 0.5) > 0.01) throw new AssertionError("Render scale not applied: " + active);
			if (Math.abs(brightness(off2) - brightness(half)) > 12) {
				throw new AssertionError("Scaled world looks wrong (brightness changed)");
			}
			context.runOnClient(client -> {
				NitrogeniumConfig.get().renderScale = 0.25;
				NitrogeniumConfig.get().upscaleFilter = NitrogeniumConfig.UpscaleFilter.NEAREST;
			});
			context.waitTicks(5);
			context.takeScreenshot("nitrogenium-scale-25-nearest");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().renderScale = 1.0;
				NitrogeniumConfig.get().upscaleFilter = NitrogeniumConfig.UpscaleFilter.BILINEAR;
			});
			context.waitTicks(5);
			double back = context.computeOnClient(client -> NitrogeniumRuntime.activeRenderScale());
			Path again = context.takeScreenshot("nitrogenium-scale-100-again");
			double backDiff = imageDiff(off2, again);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] back to native: active {}, difference {}%", back,
					String.format(java.util.Locale.ROOT, "%.4f", backDiff * 100));
			if (back < 0.999 || backDiff > 0.03) throw new AssertionError("Native rendering not restored");

			}

			context.getInput().holdKey(Utilities.zoomKey());
			context.waitTicks(20);
			double zoomFactor = context.computeOnClient(client -> Zoom.factor());
			context.takeScreenshot("nitrogenium-zoom-4x");
			context.getInput().scroll(1);
			context.waitTicks(20);
			double zoomScrolled = context.computeOnClient(client -> Zoom.factor());
			context.getInput().releaseKey(Utilities.zoomKey());
			context.waitTicks(20);
			double zoomOff = context.computeOnClient(client -> Zoom.factor());
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] zoom: held {}x, after scroll {}x, released {}x", zoomFactor, zoomScrolled, zoomOff);
			if (zoomFactor < 3.5 || zoomScrolled <= zoomFactor || zoomOff > 1.01) throw new AssertionError("Zoom misbehaves");

			float yawBefore = context.computeOnClient(client -> client.player.getYRot());
			context.getInput().holdKey(Utilities.freelookKey());
			context.waitTicks(5);
			context.getInput().moveCursor(400, 0);
			context.waitTicks(5);
			boolean third = context.computeOnClient(client -> !client.options.getCameraType().isFirstPerson());
			float yawDuring = context.computeOnClient(client -> client.player.getYRot());
			float camYaw = context.computeOnClient(client -> FreeLook.yaw());
			context.takeScreenshot("nitrogenium-freelook");
			context.getInput().releaseKey(Utilities.freelookKey());
			context.waitTicks(5);
			boolean firstAgain = context.computeOnClient(client -> client.options.getCameraType().isFirstPerson());
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] free look: third person {}, player yaw {} -> {}, camera yaw {}, first person after {}",
					third, yawBefore, yawDuring, camYaw, firstAgain);
			if (!third || Math.abs(yawDuring - yawBefore) > 0.01f || !firstAgain) {
				throw new AssertionError("Free look misbehaves");
			}

			// 2) HUD and options screen.
			context.runOnClient(client -> {
				NitrogeniumConfig.get().telemetryHud = true;
				client.options.hideGui = false;
			});
			context.waitTicks(10);
			context.takeScreenshot("nitrogenium-hud");
			for (OptionPages.Tab tab : OptionPages.Tab.values()) {
				context.setScreen(() -> NitrogeniumOptionsScreen.openOn(null, tab));
				context.waitTicks(10);
				context.takeScreenshot("nitrogenium-gui-" + tab.name().toLowerCase(java.util.Locale.ROOT));
			}
			context.setScreen(() -> null);

			// 2-util) Utilities: container screen hooks load (sort button, drag mixin), sorting runs,
			// chat history screen, effect/durability panels and the mob spawn overlay.
			// a chest screen (the test player is in creative, where the inventory is the creative screen)
			context.setScreen(() -> {
				var inv = net.minecraft.client.Minecraft.getInstance().player.getInventory();
				return new net.minecraft.client.gui.screens.inventory.ContainerScreen(
						net.minecraft.world.inventory.ChestMenu.threeRows(99, inv), inv,
						net.minecraft.network.chat.Component.literal("Test chest"));
			});
			context.waitTicks(10);
			boolean sortButton = context.computeOnClient(client -> client.screen != null
					&& net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(client.screen).stream()
					.anyMatch(b -> "\u21c5".equals(b.getMessage().getString())));
			context.runOnClient(client -> dev.nitrogenium.util.inv.InventoryTweaks.sort(client,
					(net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) client.screen));
			context.waitTicks(5);
			context.takeScreenshot("nitrogenium-util-inventory");
			context.runOnClient(client -> client.gui.getChat().addMessage(net.minecraft.network.chat.Component.literal("Base at 120 64 -340, ask " + client.getUser().getName())));
			context.setScreen(() -> new net.minecraft.client.gui.screens.ChatScreen("", false));
			context.waitTicks(5);
			boolean chatButton = context.computeOnClient(client -> client.screen != null
					&& net.fabricmc.fabric.api.client.screen.v1.Screens.getButtons(client.screen).stream()
					.anyMatch(b -> "\u29c9".equals(b.getMessage().getString())));
			context.setScreen(() -> new dev.nitrogenium.util.chat.ChatCopyScreen(null));
			context.waitTicks(5);
			context.takeScreenshot("nitrogenium-util-chat-history");
			context.setScreen(() -> null);
			context.runOnClient(client -> {
				NitrogeniumConfig.get().effectsHud = true;
				NitrogeniumConfig.get().durabilityHud = true;
				NitrogeniumConfig.get().lightOverlay = true;
				client.player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
						net.minecraft.world.effect.MobEffects.SPEED, 2400, 1));
				client.player.addEffect(new net.minecraft.world.effect.MobEffectInstance(
						net.minecraft.world.effect.MobEffects.POISON, 300, 0));
				client.player.setXRot(60f);
			});
			context.runOnClient(client -> {
				NitrogeniumConfig.get().minimap = true;
				NitrogeniumConfig.get().chunkBorders = true;
				NitrogeniumConfig.get().infoHud = true;
				dev.nitrogenium.util.map.Waypoints.addHere(client, "Test");
			});
			context.waitTicks(25);
			context.takeScreenshot("nitrogenium-util-hud-overlay");
			context.setScreen(() -> new dev.nitrogenium.util.map.WaypointScreen(null));
			context.waitTicks(5);
			context.takeScreenshot("nitrogenium-util-waypoints");
			context.setScreen(() -> null);
			context.runOnClient(client -> {
				NitrogeniumConfig.get().minimap = false;
				NitrogeniumConfig.get().chunkBorders = false;
				NitrogeniumConfig.get().infoHud = false;
				dev.nitrogenium.util.map.Waypoints.all().clear();
				dev.nitrogenium.util.map.Waypoints.save();
			});
			context.runOnClient(client -> {
				NitrogeniumConfig.get().lightOverlay = false;
				NitrogeniumConfig.get().durabilityHud = false;
				client.player.removeAllEffects();
			});
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] utilities: sort button {}, chat copy button {}", sortButton, chatButton);
			if (!companion && (!sortButton || !chatButton)) throw new AssertionError("Utility buttons missing");

			// 2-hud) Interface customization: hide lines, scale, opacity, custom positions, editor.
			String temps = context.computeOnClient(client -> {
				net.minecraft.network.chat.Component t = dev.nitrogenium.gui.hud.Temperatures.line(true);
				return t == null ? "null" : t.getString();
			});
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] temperature line: {} (sensors {})", temps,
					dev.nitrogenium.governor.ThermalProbe.anyAvailable());
			context.runOnClient(client -> {
				NitrogeniumConfig c = NitrogeniumConfig.get();
				c.infoHud = true;
				c.infoHudTemperature = true;
				c.lookAtHud = true;
				c.durabilityHud = true;
				c.hudShowGraph = false;
				c.hudShowDiagnostics = true;
				c.hudScale = 0.8;
				c.hudOpacity = 0.35;
				c.hudPositions[dev.nitrogenium.gui.hud.HudLayout.Panel.TELEMETRY.ordinal()] = new double[]{1.0, 1.0};
				c.hudPositions[dev.nitrogenium.gui.hud.HudLayout.Panel.INFO.ordinal()] = new double[]{0.0, 0.5};
			});
			context.waitTicks(10);
			context.takeScreenshot("nitrogenium-hud-custom");
			int[] telRect = context.computeOnClient(client -> dev.nitrogenium.gui.hud.HudLayout.rect(dev.nitrogenium.gui.hud.HudLayout.Panel.TELEMETRY));
			int[] scr = context.computeOnClient(client -> new int[]{client.getWindow().getGuiScaledWidth(), client.getWindow().getGuiScaledHeight()});
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] custom layout: telemetry rect {} screen {}x{}",
					java.util.Arrays.toString(telRect), scr[0], scr[1]);
			if (telRect == null || telRect[0] + telRect[2] < scr[0] - 2 || telRect[1] + telRect[3] < scr[1] - 2) {
				throw new AssertionError("Custom panel position ignored");
			}
			context.setScreen(() -> new dev.nitrogenium.gui.hud.HudEditorScreen(null));
			context.waitTicks(10);
			context.takeScreenshot("nitrogenium-hud-editor");
			context.setScreen(() -> null);
			context.runOnClient(client -> {
				NitrogeniumConfig c = NitrogeniumConfig.get();
				c.hudScale = 1.0;
				c.hudOpacity = 0.7;
				c.hudShowGraph = true;
				c.hudShowDiagnostics = false;
				c.infoHud = false;
				c.lookAtHud = false;
				c.durabilityHud = false;
				for (double[] pos : c.hudPositions) {
					pos[0] = -1;
					pos[1] = -1;
				}
			});
			world.getServer().runCommand("tick unfreeze");

			// 2-shaders) Built-in shaders: every style against the plain image.
			world.getServer().runCommand("tp @a -6 -52 -6 -40 8");
			world.getServer().runCommand("setblock 4 -44 0 glowstone");
			world.getServer().runCommand("setblock 4 -43 0 lava");
			context.runOnClient(client -> client.options.hideGui = true);
			context.waitTicks(40);
			waitForTerrain(context, "shaders");
			Path plain = context.takeScreenshot("nitrogenium-shader-off");
			for (dev.nitrogenium.render.post.ShaderSettings.Preset preset : dev.nitrogenium.render.post.ShaderSettings.Preset.values()) {
				if (preset == dev.nitrogenium.render.post.ShaderSettings.Preset.OFF || preset == dev.nitrogenium.render.post.ShaderSettings.Preset.CUSTOM) continue;
				context.runOnClient(client -> {
					NitrogeniumConfig.get().shaders.apply(preset);
					NitrogeniumConfig.get().shaders.applyLook(dev.nitrogenium.render.post.ShaderSettings.Look.NEUTRAL);
					NitrogeniumConfig.get().shaders.autoReduce = false;
				});
				context.waitTicks(6);
				Path shot = context.takeScreenshot("nitrogenium-shader-" + preset.name().toLowerCase(java.util.Locale.ROOT));
				float ms = measureFrameMs(context);
				String fail = context.computeOnClient(client -> String.valueOf(dev.nitrogenium.render.post.PostProcessor.failure()));
				boolean on = context.computeOnClient(client -> dev.nitrogenium.render.post.PostProcessor.active());
				float pass = context.computeOnClient(client -> dev.nitrogenium.render.post.PostProcessor.lastPassMs());
				double diff = imageDiff(plain, shot);
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] shader {}: active {}, failure {}, pass {} ms, frame {} ms, difference to plain {}%, brightness {}",
						preset, on, fail, String.format(java.util.Locale.ROOT, "%.2f", pass), String.format(java.util.Locale.ROOT, "%.1f", ms),
						String.format(java.util.Locale.ROOT, "%.2f", diff * 100), String.format(java.util.Locale.ROOT, "%.1f", brightness(shot)));
				if (!companion && (!on || !"null".equals(fail) || diff < 0.005)) throw new AssertionError("Built-in shader " + preset + " had no effect");
			}
			// full customization: a deliberately extreme custom look must change the image too
			context.runOnClient(client -> {
				var sh = NitrogeniumConfig.get().shaders;
				sh.apply(dev.nitrogenium.render.post.ShaderSettings.Preset.CUSTOM);
				NitrogeniumConfig.get().shaders.applyLook(dev.nitrogenium.render.post.ShaderSettings.Look.NEUTRAL);
				sh.enabled = true;
				sh.saturation = 1.8;
				sh.temperature = 0.8;
				sh.fog = true;
				sh.fogDensity = 0.8;
				sh.fogStart = 0.0;
				sh.fogColorMode = dev.nitrogenium.render.post.ShaderSettings.FogColorMode.CUSTOM;
				sh.fogHue = 300;
				sh.fogSaturation = 0.6;
				sh.outline = 1.0;
			});
			context.waitTicks(6);
			context.takeScreenshot("nitrogenium-shader-custom-extreme");

			// stage 2: terrain shader (waving, water) and sky (rays, glow)
			for (String cmd : new String[]{"fill -10 -61 -12 20 -40 20 air replace lava", "fill -10 -61 -12 20 -40 20 air replace glowstone",
					"fill -10 -61 -12 20 -61 20 grass_block replace air", "fill 0 -61 6 6 -61 12 water", "fill -4 -60 8 -2 -57 10 oak_leaves[persistent=true]",
					"fill 8 -60 4 14 -60 12 short_grass", "setblock 9 -60 6 poppy", "setblock 11 -60 9 dandelion",
					"fill 7 -60 13 9 -60 15 wheat[age=7]"}) {
				world.getServer().runCommand(cmd);
			}
			world.getServer().runCommand("tick unfreeze");
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("tp @a 3 -58 1 0 30");
			context.runOnClient(client -> {
				var sh = NitrogeniumConfig.get().shaders;
				sh.apply(dev.nitrogenium.render.post.ShaderSettings.Preset.HIGH);
				NitrogeniumConfig.get().shaders.applyLook(dev.nitrogenium.render.post.ShaderSettings.Look.NEUTRAL);
				sh.autoReduce = false;
				sh.wavingLeaves = 1.0;
				sh.wavingPlants = 1.0;
			});
			context.waitTicks(60);
			waitForTerrain(context, "terrain-shader");
			int patched = context.computeOnClient(client -> dev.nitrogenium.render.terrain.TerrainShader.patchedCount());
			Path waveA = context.takeScreenshot("nitrogenium-shader-terrain-a");
			context.waitTicks(15);
			Path waveB = context.takeScreenshot("nitrogenium-shader-terrain-b");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().shaders.waving = false;
				NitrogeniumConfig.get().shaders.water = false;
			});
			context.waitTicks(60);
			waitForTerrain(context, "terrain-shader-off");
			Path stillA = context.takeScreenshot("nitrogenium-shader-terrain-off-a");
			context.waitTicks(15);
			Path stillB = context.takeScreenshot("nitrogenium-shader-terrain-off-b");
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] terrain shader: {} sources patched, frame-to-frame change with waving {}%, without {}%, on vs off {}%",
					patched, String.format(java.util.Locale.ROOT, "%.2f", imageDiff(waveA, waveB) * 100),
					String.format(java.util.Locale.ROOT, "%.2f", imageDiff(stillA, stillB) * 100),
					String.format(java.util.Locale.ROOT, "%.2f", imageDiff(waveA, stillA) * 100));
			if (!companion && patched < 2) throw new AssertionError("Terrain shader was not patched");
			if (!companion) {
				// both stages are patched together or not at all (a pack that replaces one stage must not break linking)
				String vsh = dev.nitrogenium.render.terrain.TerrainShader.lastVertexSource();
				String fsh = dev.nitrogenium.render.terrain.TerrainShader.lastFragmentSource();
				String foreign = "#version 330\nvoid main() {\n    gl_Position = vec4(0.0);\n}\n";
				boolean pair = dev.nitrogenium.render.terrain.TerrainShader.patchPair(vsh, fsh, "") != null;
				boolean foreignVertex = dev.nitrogenium.render.terrain.TerrainShader.patchPair(foreign, fsh, "") != null;
				boolean foreignFragment = dev.nitrogenium.render.terrain.TerrainShader.patchPair(vsh, foreign, "") != null;
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] terrain shader pair: vanilla {}, foreign vertex {}, foreign fragment {}",
						pair, foreignVertex, foreignFragment);
				if (!pair || foreignVertex || foreignFragment) {
					throw new AssertionError("Terrain shader stages are not patched as a pair");
				}
			}

			// sun rays: low sun in the east, looking at it past the leaves
			context.runOnClient(client -> {
				NitrogeniumConfig.get().shaders.waving = true;
				NitrogeniumConfig.get().shaders.water = true;
				NitrogeniumConfig.get().shaders.sunRaysIntensity = 1.2;
			});
			world.getServer().runCommand("time set 23900");
			world.getServer().runCommand("tp @a -10 -59 9 -90 -8");
			context.waitTicks(40);
			Path raysOn = context.takeScreenshot("nitrogenium-shader-sunrise-rays");
			float sunVis = context.computeOnClient(client -> dev.nitrogenium.render.post.PostProcessor.sunVisible());
			context.runOnClient(client -> {
				NitrogeniumConfig.get().shaders.sunRays = false;
				NitrogeniumConfig.get().shaders.sunGlow = 0;
			});
			context.waitTicks(4);
			Path raysOff = context.takeScreenshot("nitrogenium-shader-sunrise-norays");
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] sun: visible {}, rays+glow vs none {}%, brightness {} vs {}",
					String.format(java.util.Locale.ROOT, "%.2f", sunVis), String.format(java.util.Locale.ROOT, "%.2f", imageDiff(raysOn, raysOff) * 100),
					String.format(java.util.Locale.ROOT, "%.1f", brightness(raysOn)), String.format(java.util.Locale.ROOT, "%.1f", brightness(raysOff)));
			// stage 3: sun shadows (morning sun from the east, pillar and leaves cast onto the grass)
			world.getServer().runCommand("time set 2500");
			world.getServer().runCommand("fill 60 -60 60 60 -52 60 oak_log");
			world.getServer().runCommand("fill 57 -52 57 63 -49 63 oak_leaves[persistent=true] replace air");
			world.getServer().runCommand("tp @a 70 -48 50 50 32");
			context.waitTicks(40);
			waitForTerrain(context, "shadow-scene");
			context.runOnClient(client -> {
				var sh = NitrogeniumConfig.get().shaders;
				sh.sunRays = false;
				sh.sunGlow = 0;
				sh.shadows = true;
				sh.shadowStrength = 0.6;
			});
			context.waitTicks(30);
			Path shadowOn = context.takeScreenshot("nitrogenium-shader-shadows-on");
			boolean sv = context.computeOnClient(client -> dev.nitrogenium.render.post.PostProcessor.shadowsValid());
			int sdraws = context.computeOnClient(client -> dev.nitrogenium.render.region.ShadowRenderer.drawCalls());
			int equads = context.computeOnClient(client -> dev.nitrogenium.render.region.ShadowRenderer.entityQuads());
			String ebounds = context.computeOnClient(client -> dev.nitrogenium.render.post.EntityCapture.bounds());
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] entity shadows: {} quads captured, camera-relative bounds {} (stand expected near -7,-12,7)", equads, ebounds);
			String sfail = context.computeOnClient(client -> String.valueOf(dev.nitrogenium.render.region.ShadowRenderer.failure()));
			float sms = measureFrameMs(context);
			float spass = context.computeOnClient(client -> dev.nitrogenium.render.post.PostProcessor.lastPassMs());
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.shadows = false);
			context.waitTicks(6);
			Path shadowOff = context.takeScreenshot("nitrogenium-shader-shadows-off");
			float offMs = measureFrameMs(context);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] shadows: valid {}, failure {}, {} draws, frame {} ms vs {} ms without, difference {}%, brightness {} vs {}",
					sv, sfail, sdraws, String.format(java.util.Locale.ROOT, "%.1f", sms), String.format(java.util.Locale.ROOT, "%.1f", offMs),
					String.format(java.util.Locale.ROOT, "%.2f", imageDiff(shadowOn, shadowOff) * 100),
					String.format(java.util.Locale.ROOT, "%.1f", brightness(shadowOn)), String.format(java.util.Locale.ROOT, "%.1f", brightness(shadowOff)));
			if (!companion && (!sv || !"null".equals(sfail))) throw new AssertionError("Shadows did not render");
			// reflections: low camera across a pond towards the tree and armor stand
			world.getServer().runCommand("time set 5000");
			world.getServer().runCommand("fill 52 -61 46 68 -61 54 water");
			world.getServer().runCommand("tp @a 60 -59 42 0 12");
			context.runOnClient(client -> {
				var sh = NitrogeniumConfig.get().shaders;
				sh.shadows = true;
				sh.reflections = true;
				sh.reflectionStrength = 1.0;
			});
			context.waitTicks(40);
			waitForTerrain(context, "reflections");
			Path reflOn = context.takeScreenshot("nitrogenium-shader-reflections-on");
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.reflections = false);
			context.waitTicks(6);
			Path reflOff = context.takeScreenshot("nitrogenium-shader-reflections-off");
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] reflections: difference {}%",
					String.format(java.util.Locale.ROOT, "%.2f", imageDiff(reflOn, reflOff) * 100));
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.reflections = true);

			// entity shadow close-up, volumetric clouds, volumetric light
			world.getServer().runCommand("time set 3500");
			world.getServer().runCommand("tp @a 68 -55 60 100 45");
			context.waitTicks(30);
			context.takeScreenshot("nitrogenium-shader-entity-shadow");
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("tp @a 60 -58 40 0 -35");
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.clouds = true);
			context.waitTicks(30);
			context.takeScreenshot("nitrogenium-shader-clouds");
			world.getServer().runCommand("time set 12300");
			context.waitTicks(10);
			context.takeScreenshot("nitrogenium-shader-clouds-sunset");
			world.getServer().runCommand("time set 1500");
			world.getServer().runCommand("tp @a 52 -58 60 -90 5");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().shaders.volumetricLight = true;
				NitrogeniumConfig.get().shaders.volumetricStrength = 1.2;
			});
			context.waitTicks(30);
			Path vOn = context.takeScreenshot("nitrogenium-shader-volumetric");
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.volumetricLight = false);
			context.waitTicks(6);
			Path vOff = context.takeScreenshot("nitrogenium-shader-volumetric-off");
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] volumetric light: difference {}%, frame {} ms",
					String.format(java.util.Locale.ROOT, "%.2f", imageDiff(vOn, vOff) * 100), String.format(java.util.Locale.ROOT, "%.1f", measureFrameMs(context)));
			String postFail = context.computeOnClient(client -> String.valueOf(dev.nitrogenium.render.post.PostProcessor.failure()));
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] post chain failure: {}", postFail);
			if (!companion && !"null".equals(postFail)) throw new AssertionError("Post chain failed: " + postFail);

			// own shadow in first person (sun behind, looking at the ground ahead)
			world.getServer().runCommand("time set 1500");
			world.getServer().runCommand("tp @a 40 -60 70 90 50");
			context.runOnClient(client -> {
				var sh = NitrogeniumConfig.get().shaders;
				sh.shadows = true;
				sh.entityShadows = true;
				sh.ownShadow = true;
				client.options.hideGui = true;
			});
			context.waitTicks(30);
			Path ownOn = context.takeScreenshot("nitrogenium-shader-own-shadow");
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.ownShadow = false);
			context.waitTicks(6);
			Path ownOff = context.takeScreenshot("nitrogenium-shader-own-shadow-off");
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] own shadow: difference {}%, brightness {} vs {}",
					String.format(java.util.Locale.ROOT, "%.2f", imageDiff(ownOn, ownOff) * 100),
					String.format(java.util.Locale.ROOT, "%.1f", brightness(ownOn)), String.format(java.util.Locale.ROOT, "%.1f", brightness(ownOff)));
			if (!companion && imageDiff(ownOn, ownOff) < 0.1) throw new AssertionError("The own shadow is missing or full of holes");
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.ownShadow = true);

			// colored block light: a closed stone room at night with different light sources
			for (String cmd : new String[]{"fill 80 -61 80 92 -54 92 stone hollow", "setblock 82 -60 87 soul_lantern", "setblock 90 -60 87 redstone_torch",
					"setblock 86 -60 91 torch", "setblock 86 -60 87 amethyst_cluster"}) {
				world.getServer().runCommand(cmd);
			}
			world.getServer().runCommand("time set 18000");
			world.getServer().runCommand("tp @a 86 -56 81 0 38");
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.coloredLight = true);
			context.waitTicks(60);
			waitForTerrain(context, "colored-light");
			Path colOn = context.takeScreenshot("nitrogenium-shader-colored-light");
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] colored light diag: enabled {}, scans {}, emitters {}, codes {}, encoded vertices {}, tagging {}, wraps {}, seen {}, last light 0x{}, consumer {}",
					dev.nitrogenium.render.terrain.BlockLightColors.enabled, dev.nitrogenium.render.terrain.BlockLightColors.SCANS.get(),
					dev.nitrogenium.render.terrain.BlockLightColors.EMITTERS_FOUND.get(), dev.nitrogenium.render.terrain.BlockLightColors.CODES.get(),
					dev.nitrogenium.render.terrain.BlockLightColors.ENCODED.get(), dev.nitrogenium.render.terrain.TerrainShader.tagging(),
					dev.nitrogenium.render.terrain.BlockLightColors.WRAPS.get(), dev.nitrogenium.render.terrain.BlockLightColors.SEEN.get(),
					Integer.toHexString(dev.nitrogenium.render.terrain.BlockLightColors.lastLight), dev.nitrogenium.render.terrain.BlockLightColors.consumerClass);
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.coloredLight = false);
			context.waitTicks(60);
			waitForTerrain(context, "colored-light-off");
			Path colOff = context.takeScreenshot("nitrogenium-shader-colored-light-off");
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] colored light: difference {}%",
					String.format(java.util.Locale.ROOT, "%.2f", imageDiff(colOn, colOff) * 100));
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.coloredLight = true);

			// TAA on the tree leaves against the sky
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("tp @a 66 -58 56 120 -20");
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.taa = true);
			context.waitTicks(30);
			context.takeScreenshot("nitrogenium-shader-taa-on");
			context.runOnClient(client -> NitrogeniumConfig.get().shaders.taa = false);
			context.waitTicks(10);
			context.takeScreenshot("nitrogenium-shader-taa-off");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().shaders.taa = true;
				client.options.hideGui = false;
			});

			// showcase: trees, pond and a hill at noon and at sunset in several styles (for eyes, not asserts)
			for (String cmd : new String[]{"place feature minecraft:oak -7 -60 14", "place feature minecraft:birch 11 -60 18",
					"place feature minecraft:oak 1 -60 20", "place feature minecraft:fancy_oak -12 -60 24",
					"fill 16 -60 16 24 -56 26 stone", "fill 17 -55 17 23 -53 25 stone", "fill 17 -52 17 23 -52 25 grass_block",
					"setblock 7 -60 9 torch", "fill 7 -60 2 9 -58 4 stone_bricks hollow", "setblock 8 -59 3 lantern"}) {
				world.getServer().runCommand(cmd);
			}
			world.getServer().runCommand("tp @a 3 -55 -6 0 18");
			context.runOnClient(client -> client.options.hideGui = true);
			String[] times = {"6000", "12250"};
			String[] timeNames = {"noon", "sunset"};
			for (int ti = 0; ti < times.length; ti++) {
				world.getServer().runCommand("time set " + times[ti]);
				for (dev.nitrogenium.render.post.ShaderSettings.Preset preset : new dev.nitrogenium.render.post.ShaderSettings.Preset[]{
						dev.nitrogenium.render.post.ShaderSettings.Preset.OFF, dev.nitrogenium.render.post.ShaderSettings.Preset.HIGH,
						dev.nitrogenium.render.post.ShaderSettings.Preset.MEDIUM, dev.nitrogenium.render.post.ShaderSettings.Preset.ULTRA}) {
					context.runOnClient(client -> {
						NitrogeniumConfig.get().shaders.apply(preset);
						NitrogeniumConfig.get().shaders.applyLook(dev.nitrogenium.render.post.ShaderSettings.Look.NEUTRAL);
						NitrogeniumConfig.get().shaders.autoReduce = false;
					});
					context.waitTicks(40);
					waitForTerrain(context, "showcase");
					context.takeScreenshot("nitrogenium-showcase-" + timeNames[ti] + "-" + preset.name().toLowerCase(java.util.Locale.ROOT));
				}
			}
			// held item against the sky: must stay solid (no clouds or sky drawn over it)
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_sword");
			world.getServer().runCommand("tp @a 3 -55 -6 30 -35");
			for (dev.nitrogenium.render.post.ShaderSettings.Preset preset : new dev.nitrogenium.render.post.ShaderSettings.Preset[]{
					dev.nitrogenium.render.post.ShaderSettings.Preset.OFF, dev.nitrogenium.render.post.ShaderSettings.Preset.MEDIUM}) {
				context.runOnClient(client -> {
					NitrogeniumConfig.get().shaders.apply(preset);
					NitrogeniumConfig.get().shaders.applyLook(dev.nitrogenium.render.post.ShaderSettings.Look.NEUTRAL);
					NitrogeniumConfig.get().shaders.autoReduce = false;
					client.options.hideGui = false;
				});
				context.waitTicks(30);
				context.takeScreenshot("nitrogenium-hand-sky-" + preset.name().toLowerCase(java.util.Locale.ROOT));
			}
			world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:air");
			world.getServer().runCommand("tp @a 3 -55 -6 0 18");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().shaders.apply(dev.nitrogenium.render.post.ShaderSettings.Preset.OFF);
				client.options.hideGui = false;
			});
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("tick freeze");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().shaders.apply(dev.nitrogenium.render.post.ShaderSettings.Preset.OFF);
				client.options.hideGui = false;
			});
			context.waitTicks(4);
			Path back = context.takeScreenshot("nitrogenium-shader-off-again");
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] shaders off again: difference to plain {}%",
					String.format(java.util.Locale.ROOT, "%.2f", imageDiff(plain, back) * 100));

			// 2a) Entity culling: an armor stand and a chest behind a stone wall.
			world.getServer().runCommand("tp @a -30 -60 34 -90 0");
			context.runOnClient(client -> client.options.hideGui = true);
			context.waitTicks(40);
			boolean[] hidden = context.computeOnClient(client -> occlusionState(client));
			Path wallOn = context.takeScreenshot("nitrogenium-entity-culling-wall");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().entityCulling = false;
				NitrogeniumConfig.get().blockEntityCulling = false;
			});
			context.waitTicks(10);
			Path wallOff = context.takeScreenshot("nitrogenium-entity-culling-wall-off");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().entityCulling = true;
				NitrogeniumConfig.get().blockEntityCulling = true;
			});
			world.getServer().runCommand("fill -25 -61 28 -25 -48 40 air");
			context.waitTicks(40);
			boolean[] open = context.computeOnClient(client -> occlusionState(client));
			context.takeScreenshot("nitrogenium-entity-culling-open");
			double wallDiff = imageDiff(wallOn, wallOff);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] entity culling: behind wall entity hidden {} chest hidden {}, "
							+ "wall removed entity hidden {} chest hidden {}, image difference with culling off {}%",
					hidden[0], hidden[1], open[0], open[1], String.format(java.util.Locale.ROOT, "%.4f", wallDiff * 100));
			if (!companion && (!hidden[0] || !hidden[1] || open[0] || open[1] || wallDiff > 0.03)) {
				throw new AssertionError("Entity culling misbehaves");
			}

			// 2b) Full bright at night, info panel.
			world.getServer().runCommand("time set 18000");
			context.runOnClient(client -> client.options.hideGui = true);
			context.waitTicks(20);
			Path night = context.takeScreenshot("nitrogenium-night");
			context.runOnClient(client -> NitrogeniumConfig.get().fullbright = true);
			context.waitTicks(20);
			Path bright = context.takeScreenshot("nitrogenium-night-fullbright");
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] full bright: brightness {} -> {}",
					String.format(java.util.Locale.ROOT, "%.1f", brightness(night)),
					String.format(java.util.Locale.ROOT, "%.1f", brightness(bright)));
			if (!companion && brightness(bright) < brightness(night) + 5) throw new AssertionError("Full bright had no effect");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().fullbright = false;
				NitrogeniumConfig.get().infoHud = true;
				NitrogeniumConfig.get().lookAtHud = true;
				NitrogeniumConfig.get().durabilityHud = true;
				client.options.hideGui = false;
			});
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("tp @a -24 -60 31 -90 30");
			context.waitTicks(20);
			context.takeScreenshot("nitrogenium-info-hud");
			context.runOnClient(client -> NitrogeniumConfig.get().infoHud = false);

			testBenchmark(context, companion);
			testUtilities(context, world);
			// after the tests that act on the ground (it has to load again when the player comes back) and
			// before the ones that travel (it starts from ground that is there)
			testFlight(context, world);

			// 3) Streaming: teleport into unloaded terrain repeatedly and record frame times.
			for (int i = 1; i <= 4; i++) {
				world.getServer().runCommand("tp @a " + (i * 600) + " -50 " + (i * 300) + " " + (i * 70) + " 20");
				context.waitTicks(100);
				float avg = context.computeOnClient(client -> PerformanceGovernor.get().hudFrameMs());
				float low = context.computeOnClient(client -> PerformanceGovernor.get().hudOnePercentLowFps());
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] streaming step {}: avg frame {} ms, 1% low {} fps", i, avg, low);
			}
			context.waitTicks(60);
			waitForTerrain(context, "streamed");
			context.takeScreenshot("nitrogenium-terrain-streamed");
		}
	}

	/** The benchmark with short turns: it ends by itself, has four runs and gives the settings back. */
	private static void testBenchmark(ClientGameTestContext context, boolean companion) {
		context.setScreen(() -> new dev.nitrogenium.bench.BenchmarkScreen(null));
		context.waitTicks(5);
		context.takeScreenshot("nitrogenium-bench-start");
		String before = context.computeOnClient(client -> state(client));
		context.runOnClient(dev.nitrogenium.bench.Benchmark::start);
		context.waitTicks(10);
		context.takeScreenshot("nitrogenium-bench-running");
		for (int i = 0; i < 400 && context.computeOnClient(client -> dev.nitrogenium.bench.Benchmark.running()); i++) context.waitTicks(10);
		context.waitTicks(5);
		context.takeScreenshot("nitrogenium-bench-result");
		var r = context.computeOnClient(client -> dev.nitrogenium.bench.Benchmark.last());
		if (r == null) throw new AssertionError("The benchmark did not finish");
		if (r.lows == null || r.hitches == null || !(r.p99On > 0)) throw new AssertionError("Benchmark details missing");
		// the longest text the screen can get: one hitch of every kind
		String copied = context.computeOnClient(client -> {
			r.causes = null; // the hitches added below are counted from the list
			for (int i = 0; i < 6; i++) {
				var h = new dev.nitrogenium.bench.Hitch();
				h.run = 1;
				h.ms = 100;
				if (i == 0) h.gc = 90;
				if (i == 1) h.swap = 90;
				if (i == 2) h.chunks = 90;
				if (i == 3) h.tick = 90;
				if (i == 4) h.cpu = 5;
				r.hitches.add(h);
			}
			return dev.nitrogenium.bench.BenchmarkScreen.text(r);
		});
		context.waitTicks(3);
		context.takeScreenshot("nitrogenium-bench-hitches");
		// the detailed run: every part by itself
		context.runOnClient(dev.nitrogenium.bench.Benchmark::startDetailed);
		context.waitTicks(10);
		for (int i = 0; i < 600 && context.computeOnClient(client -> dev.nitrogenium.bench.Benchmark.running()); i++) context.waitTicks(10);
		context.waitTicks(5);
		context.takeScreenshot("nitrogenium-bench-detailed");
		var d = context.computeOnClient(client -> dev.nitrogenium.bench.Benchmark.last());
		if (d == r || !d.detailed() || d.steps.stream().anyMatch(s -> !(s.fps > 0))) throw new AssertionError("The detailed benchmark is incomplete");
		String detailedText = context.computeOnClient(client -> dev.nitrogenium.bench.BenchmarkScreen.text(d));
		Nitrogenium.LOGGER.info("[Nitrogenium-Test] detailed text: {}", detailedText.replace("\n", " | "));
		Nitrogenium.LOGGER.info("[Nitrogenium-Test] benchmark text: {}", copied.replace("\n", " | "));
		int simple = context.computeOnClient(client -> OptionPages.entries(OptionPages.Tab.SIMPLE).size());
		if (simple < 15) throw new AssertionError("Options missing on the short page: " + simple);
		String after = context.computeOnClient(client -> state(client));
		Nitrogenium.LOGGER.info("[Nitrogenium-Test] benchmark: runs {} fps, off {} on {}, 1% low {} -> {}, work {} -> {} ms, {}; settings {}",
				java.util.Arrays.toString(r.runs), r.fpsOff, r.fpsOn, r.lowOff, r.lowOn, r.workOff, r.workOn, r.verdict(), before.equals(after) ? "restored" : "CHANGED");
		for (double fps : r.runs) if (!(fps > 0)) throw new AssertionError("A benchmark run is empty");
		if (!before.equals(after)) throw new AssertionError("The benchmark changed the settings: " + before + " / " + after);
		context.setScreen(() -> null);
		context.waitTicks(20);
	}

	/** The benchmark in motion: takes the player over new land and back, also when it is cancelled half way. */
	private static void testFlight(ClientGameTestContext context, TestSingleplayerContext world) {
		world.getServer().runCommand("gamemode spectator @a");
		world.getServer().runCommand("tp @a -24 -60 31 -90 30");
		for (int i = 0; i < 100 && !context.computeOnClient(client -> client.player.getBlockX() == -24
				&& client.level.getChunkSource().hasChunk(-2, 1) && client.level.getBlockState(client.player.blockPosition().below()).canOcclude()); i++) {
			context.waitTicks(10);
		}
		context.runOnClient(client -> client.setScreen(null));
		world.getServer().runCommand("gamemode survival @a");
		context.waitTicks(40);
		String settings = context.computeOnClient(client -> state(client)), place = context.computeOnClient(client -> place(client));

		context.setScreen(() -> new dev.nitrogenium.bench.BenchmarkScreen(null));
		context.runOnClient(dev.nitrogenium.bench.Benchmark::startMoving);
		context.waitTicks(60);
		String away = context.computeOnClient(client -> place(client));
		context.setScreen(() -> new dev.nitrogenium.bench.BenchmarkScreen(null)); // opening a menu cancels
		context.waitTicks(5); // seen at the start of the next frame
		landed(context, "cancelled", settings, place);
		if (away.equals(place)) throw new AssertionError("The flight did not start: " + away);

		context.runOnClient(dev.nitrogenium.bench.Benchmark::startMoving);
		for (int i = 0; i < 400 && context.computeOnClient(client -> dev.nitrogenium.bench.Benchmark.running()); i++) {
			context.waitTicks(10);
			if (i == 20) context.takeScreenshot("nitrogenium-bench-flight");
		}
		context.waitTicks(5);
		context.takeScreenshot("nitrogenium-bench-flight-result");
		var r = context.computeOnClient(client -> dev.nitrogenium.bench.Benchmark.last());
		if (r == null || !r.moving || r.causes == null) throw new AssertionError("The flight did not finish");
		String text = context.computeOnClient(client -> dev.nitrogenium.bench.BenchmarkScreen.text(r));
		for (String line : text.split("\n")) Nitrogenium.LOGGER.info("[Nitrogenium-Test] flight: {}", line);
		landed(context, "finished", settings, place);
		for (var run : r.steps) {
			// Fabric's test harness runs client and server in step: below about 15 fps (Iris on a software GPU)
			// it leaves the server no time between its ticks, and that is where chunks are made
			if (!(run.fps > 0) || run.memory == null || run.fps >= 15 && run.chunks == 0) throw new AssertionError("A run of the flight is incomplete: " + run);
			// the marks of the game itself arrive: without them everything would be one part
			if (!run.parts.contains("chunks") || !run.parts.contains("gpu")) throw new AssertionError("The frame is not taken apart: " + run.parts);
		}
	}

	private static void landed(ClientGameTestContext context, String when, String settings, String place) {
		context.setScreen(() -> null);
		// the game mode comes back once the land under the player has arrived
		for (int i = 0; i < 100 && context.computeOnClient(client -> dev.nitrogenium.bench.Flight.open()); i++) context.waitTicks(10);
		context.waitTicks(60);
		String after = context.computeOnClient(client -> place(client)), kept = context.computeOnClient(client -> state(client));
		Nitrogenium.LOGGER.info("[Nitrogenium-Test] flight {}: was at {}, is at {}, settings {}", when, place, after, settings.equals(kept) ? "restored" : "CHANGED");
		if (dev.nitrogenium.bench.Flight.open() || !after.equals(place)) throw new AssertionError("The player was not brought back: " + place + " / " + after);
		if (!settings.equals(kept)) throw new AssertionError("The flight changed the settings: " + settings + " / " + kept);
	}

	private static String place(net.minecraft.client.Minecraft client) {
		var p = client.player;
		return p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ() + " " + client.gameMode.getPlayerMode() + " " + Math.round(p.getYRot());
	}

	private static String state(net.minecraft.client.Minecraft client) {
		NitrogeniumConfig c = NitrogeniumConfig.get();
		return c.drawBackend + " " + c.entityCulling + " " + c.maxParticles + " " + c.governorEnabled + " " + c.backgroundFpsLimit + " "
				+ client.options.framerateLimit().get() + " " + client.options.enableVsync().get();
	}

	/** The utilities that act on the game, each used once for real in survival mode. */
	private static void testUtilities(ClientGameTestContext context, TestSingleplayerContext world) {
		var server = world.getServer();
		context.runOnClient(client -> {
			NitrogeniumConfig c = NitrogeniumConfig.get();
			c.compassBar = true;
			c.autoTool = true;
			c.toolGuard = true;
			c.dropGuard = true;
			c.lookAtHud = true;
			c.infoHud = true;
			c.durabilityHud = false;
		});
		server.runCommand("gamemode survival @a");
		server.runCommand("clear @a");
		server.runCommand("effect clear @a");
		server.runCommand("fill -26 -61 29 -20 -61 35 stone");
		server.runCommand("fill -26 -60 29 -20 -57 35 air");
		server.runCommand("tp @a -23.5 -60 32.5 0 80");
		server.runCommand("item replace entity @a hotbar.0 with dirt 5");
		server.runCommand("item replace entity @a hotbar.1 with iron_pickaxe");
		context.runOnClient(client -> dev.nitrogenium.util.Ui.select(client.player.getInventory(), 0));
		context.waitTicks(20);
		context.runOnClient(client -> dev.nitrogenium.util.map.Waypoints.addAt(client, "North", -23, -60, -80));

		// auto tool: digging stone takes the pickaxe, then the dirt comes back
		context.getInput().holdKey(client -> client.keyAttack);
		context.waitTicks(4);
		int digging = context.computeOnClient(client -> dev.nitrogenium.util.Ui.selected(client.player.getInventory()));
		context.waitTicks(30);
		context.getInput().releaseKey(client -> client.keyAttack);
		context.waitTicks(20);
		int after = context.computeOnClient(client -> dev.nitrogenium.util.Ui.selected(client.player.getInventory()));

		// pickup log: the cobblestone just dug and a stack thrown at the player
		server.runCommand("execute at @a run summon item ~ ~0.5 ~ {Item:{id:\"minecraft:emerald\",count:7}}");
		// look every tick: with slow shaders 30 ticks take longer than a row stays on screen
		int pickups = 0;
		for (int i = 0; i < 60 && pickups == 0; i++) {
			context.waitTicks(1);
			pickups = context.computeOnClient(client -> dev.nitrogenium.util.hud.PickupLog.size());
		}
		context.takeScreenshot("nitrogenium-util-new-panels");

		// tool saver: a diamond pickaxe with three uses left does not dig
		server.runCommand("item replace entity @a hotbar.0 with diamond_pickaxe[damage=1558]");
		server.runCommand("item replace entity @a hotbar.1 with air");
		server.runCommand("fill -26 -61 29 -20 -61 35 stone");
		server.runCommand("tp @a -23.5 -60 32.5 0 80");
		context.waitTicks(15);
		context.getInput().holdKey(client -> client.keyAttack);
		context.waitTicks(40);
		context.getInput().releaseKey(client -> client.keyAttack);
		context.waitTicks(5);
		int damage = context.computeOnClient(client -> client.player.getInventory().getItem(0).getDamageValue());

		// drop guard: the first press keeps it, the second throws it
		context.getInput().pressKey(client -> client.keyDrop);
		context.waitTicks(5);
		boolean kept = context.computeOnClient(client -> !client.player.getInventory().getItem(0).isEmpty());
		context.getInput().pressKey(client -> client.keyDrop);
		context.waitTicks(5);
		boolean dropped = context.computeOnClient(client -> client.player.getInventory().getItem(0).isEmpty());

		// danger alerts
		server.runCommand("damage @p 15 generic");
		context.waitTicks(15);
		boolean danger = context.computeOnClient(client -> dev.nitrogenium.util.DangerAlerts.active());
		context.takeScreenshot("nitrogenium-util-danger");
		server.runCommand("effect give @a instant_health 1 5");

		// screenshot key: the gallery copy hears about it
		int before = context.computeOnClient(client -> dev.nitrogenium.util.ScreenshotGallery.grabs());
		context.getInput().pressKey(client -> client.keyScreenshot);
		context.waitTicks(5);
		int grabs = context.computeOnClient(client -> dev.nitrogenium.util.ScreenshotGallery.grabs()) - before;

		// panel editor with samples of the new panels
		context.setScreen(() -> new dev.nitrogenium.gui.hud.HudEditorScreen(null));
		context.waitTicks(10);
		context.takeScreenshot("nitrogenium-util-new-editor");
		context.setScreen(() -> null);

		Nitrogenium.LOGGER.info("[Nitrogenium-Test] new utilities: auto tool slot {} while digging, {} after; pickup rows {}; saved pickaxe damage {}; drop guard kept {} then dropped {}; danger {}; screenshot heard {}",
				digging, after, pickups, damage, kept, dropped, danger, grabs);
		if (digging != 1 || after != 0) throw new AssertionError("Auto tool misbehaves");
		if (pickups < 1) throw new AssertionError("Pickup log is empty");
		if (damage != 1558) throw new AssertionError("The tool saver did not stop digging");
		if (!kept || !dropped) throw new AssertionError("Drop guard misbehaves");
		if (!danger) throw new AssertionError("No danger alert at low health");
		if (grabs < 1) throw new AssertionError("Screenshot not noticed");
		context.runOnClient(client -> {
			NitrogeniumConfig c = NitrogeniumConfig.get();
			c.compassBar = false;
			c.autoTool = false;
			c.lookAtHud = false;
			c.infoHud = false;
			dev.nitrogenium.util.map.Waypoints.all().clear();
			dev.nitrogenium.util.map.Waypoints.save();
		});
		server.runCommand("gamemode creative @a");
		context.waitTicks(5);
	}

	/**
	 * Waits until the chunk builder is idle, logging queue sizes every 5 s. If it is still busy after
	 * 40 s with Nitrogenium upload budgeting on, budgeting is switched off to tell whether it is the cause.
	 */
	private static void waitForTerrain(ClientGameTestContext context, String label) {
		if (dev.nitrogenium.compat.Compat.SODIUM) {
			context.waitTicks(100); // Sodium has its own chunk pipeline; give it time instead
			return;
		}
		for (int second = 0; second <= 90; second += 5) {
			String state = context.computeOnClient(client -> {
				var builder = client.levelRenderer.getSectionRenderDispatcher();
				return "upload=" + builder.getToUpload() + " scheduled=" + builder.getCompileQueueSize()
						+ " complete=" + client.levelRenderer.hasRenderedAllSections()
						+ " built=" + client.levelRenderer.countRenderedSections()
						+ " budget=" + NitrogeniumConfig.get().budgetedChunkUploads;
			});
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] terrain {} t={}s {}", label, second, state);
			if (second >= 5 && context.computeOnClient(client -> client.levelRenderer.hasRenderedAllSections()
					&& client.levelRenderer.countRenderedSections() > 50)) return;
			if (second == 40) {
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] still loading after 40 s, disabling upload budget");
				context.runOnClient(client -> NitrogeniumConfig.get().budgetedChunkUploads = false);
			}
			context.waitTicks(100);
		}
		Nitrogenium.LOGGER.info("[Nitrogenium-Test] terrain {} never completed", label);
	}

	/** Average frame time over about three seconds. */
	private static float measureFrameMs(ClientGameTestContext context) {
		context.waitTicks(60);
		return context.computeOnClient(client -> PerformanceGovernor.get().hudFrameMs());
	}

	/** {entity occluded, chest occluded} for the culling test scene. */
	private static boolean[] occlusionState(net.minecraft.client.Minecraft client) {
		boolean entity = false;
		for (net.minecraft.world.entity.Entity e : client.level.entitiesForRendering()) {
			if (e instanceof net.minecraft.world.entity.decoration.ArmorStand) {
				entity = ((dev.nitrogenium.render.cull.Cullable) e).nitrogenium$isOccluded();
			}
		}
		net.minecraft.world.level.block.entity.BlockEntity be = client.level.getBlockEntity(new net.minecraft.core.BlockPos(-20, -60, 31));
		boolean chest = be != null && ((dev.nitrogenium.render.cull.Cullable) be).nitrogenium$isOccluded();
		return new boolean[]{entity, chest};
	}

	/** Mean luminance (0-255) of a screenshot. */
	private static double brightness(Path p) {
		try {
			java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(p.toFile());
			long sum = 0;
			int n = 0;
			for (int y = 0; y < img.getHeight(); y += 2) {
				for (int x = 0; x < img.getWidth(); x += 2) {
					int rgb = img.getRGB(x, y);
					sum += (((rgb >> 16) & 255) * 3 + ((rgb >> 8) & 255) * 6 + (rgb & 255)) / 10;
					n++;
				}
			}
			return n == 0 ? 0 : (double) sum / n;
		} catch (java.io.IOException e) {
			throw new AssertionError("Could not read screenshot", e);
		}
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
