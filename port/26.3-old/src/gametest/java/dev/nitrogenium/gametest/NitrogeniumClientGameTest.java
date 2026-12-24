package dev.nitrogenium.gametest;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.governor.NitrogeniumRuntime;
import dev.nitrogenium.render.region.RegionRenderer;
import dev.nitrogenium.util.FreeLook;
import dev.nitrogenium.util.Utilities;
import dev.nitrogenium.util.Zoom;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.light.EntityCapture;
import dev.nitrogenium.render.light.LightSettings;
import dev.nitrogenium.render.light.Lighting;
import dev.nitrogenium.render.region.SunShadows;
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
			boolean vulkan = !context.computeOnClient(client -> dev.nitrogenium.compat.GlContext.available());
			if (vulkan != "vulkan".equals(System.getenv("NITROGENIUM_TEST_BACKEND"))) {
				throw new AssertionError("Unexpected graphics backend, Vulkan: " + vulkan);
			}
			if (vulkan) {
				vulkanTest(context);
				return;
			}
			context.waitTicks(40);
			world.getServer().runCommand("tick freeze");
			context.waitTicks(5);

			boolean companion = dev.nitrogenium.compat.Compat.SODIUM;
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] companion mode {}, iris {}, shaders active {}", companion,
					dev.nitrogenium.compat.Compat.IRIS, context.computeOnClient(client -> dev.nitrogenium.compat.Compat.shadersActive()));
			if (companion) {
				context.runOnClient(client -> ((dev.nitrogenium.mixin.client.HudAccessor) client.gui.hud).nitrogenium$setHidden(true));
				context.waitTicks(40);
				context.takeScreenshot("nitrogenium-iris-world");
				float irisMs = measureFrameMs(context);
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] companion frame {} ms", String.format(java.util.Locale.ROOT, "%.1f", irisMs));
			}
			if (!companion) {
			// 0) Region renderer vs vanilla terrain, and face groups vs none: identical images, fewer draw calls.
			context.runOnClient(client -> {
				client.multiDrawIndirect = false;
				RegionRenderer.requestReload();
				NitrogeniumConfig.get().telemetryHud = false;
				((dev.nitrogenium.mixin.client.HudAccessor) client.gui.hud).nitrogenium$setHidden(true);
			});
			context.waitTicks(10);
			waitForTerrain(context, "regions");
			context.waitTicks(20);
			Path regions = context.takeScreenshot("nitrogenium-terrain-regions");
			int regionDraws = context.computeOnClient(client -> RegionRenderer.lastDrawCalls());
			int batched = context.computeOnClient(client -> RegionRenderer.lastSectionsBatched());
			float regionMs = measureFrameMs(context);
			String arenaInfo = context.computeOnClient(client -> String.format(java.util.Locale.ROOT, "%d regions, arenas %.1f MB, %d repacks",
					RegionRenderer.regionCount(), RegionRenderer.arenaBytes() / 1048576.0, RegionRenderer.repackCount()));
			context.runOnClient(client -> {
				NitrogeniumConfig.get().drawBackend = NitrogeniumConfig.DrawBackend.VANILLA;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "sections-path");
			context.waitTicks(20);
			Path sectionsPath = context.takeScreenshot("nitrogenium-terrain-sections-path");
			int sectionDraws = context.computeOnClient(client -> RegionRenderer.lastDrawCalls());
			int leftover = context.computeOnClient(client -> RegionRenderer.regionCount());
			float sectionMs = measureFrameMs(context);
			double regionDiff = imageDiff(regions, sectionsPath);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] region renderer: {} draw calls for {} section layers ({}), vanilla path: {} draw calls, {} regions left, frame {} ms vs {} ms, image difference {}%",
					regionDraws, batched, arenaInfo, sectionDraws, leftover,
					String.format(java.util.Locale.ROOT, "%.2f", regionMs), String.format(java.util.Locale.ROOT, "%.2f", sectionMs),
					String.format(java.util.Locale.ROOT, "%.4f", regionDiff * 100));
			if (regionDiff > 0.001) throw new AssertionError("Region renderer changed the image: " + regionDiff * 100 + "%");
			if (regionDraws >= sectionDraws) throw new AssertionError("Region renderer saved no draw calls");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().drawBackend = NitrogeniumConfig.DrawBackend.REGIONS;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			context.runOnClient(client -> {
				NitrogeniumConfig.get().directionalFaceCulling = false;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "vanilla-path");
			context.waitTicks(20);
			Path vanillaPath = context.takeScreenshot("nitrogenium-terrain-vanilla-path");
			int vanillaDraws = context.computeOnClient(client -> RegionRenderer.lastDrawCalls());
			float vanillaMs = measureFrameMs(context);
			double pathDiff = imageDiff(regions, vanillaPath);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] terrain: {} draw calls for {} section layers with face groups, {} without; frame {} ms vs {} ms, image difference {}%",
					regionDraws, batched, vanillaDraws,
					String.format(java.util.Locale.ROOT, "%.2f", regionMs), String.format(java.util.Locale.ROOT, "%.2f", vanillaMs),
					String.format(java.util.Locale.ROOT, "%.4f", pathDiff * 100));
			context.runOnClient(client -> {
				NitrogeniumConfig.get().directionalFaceCulling = true;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "regions-again");
			context.waitTicks(20);
			Path regions2 = context.takeScreenshot("nitrogenium-terrain-regions-again");
			double againDiff = imageDiff(regions, regions2);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] face groups again: image difference {}%, draw calls {}",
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
			long leavesOn = context.computeOnClient(client -> FaceCulling.lastSubmittedQuads() + FaceCulling.lastCulledQuads());
			context.runOnClient(client -> {
				NitrogeniumConfig.get().leavesCulling = false;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "leaves-off");
			context.waitTicks(20);
			long leavesOff = context.computeOnClient(client -> FaceCulling.lastSubmittedQuads() + FaceCulling.lastCulledQuads());
			Path leavesOffShot = context.takeScreenshot("nitrogenium-leaves-culling-off");
			context.runOnClient(client -> {
				NitrogeniumConfig.get().leavesCulling = true;
				RegionRenderer.requestReload();
			});
			context.waitTicks(10);
			waitForTerrain(context, "leaves-on");
			context.waitTicks(20);
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] leaves culling: {} quads in view with, {} without, image difference {}%",
					leavesOn, leavesOff,
					String.format(java.util.Locale.ROOT, "%.2f", imageDiff(regions, leavesOffShot) * 100));
			if (leavesOn >= leavesOff) throw new AssertionError("Leaves culling removed nothing");
			if (batched == 0) throw new AssertionError("The terrain draw list hooks did not run");
			if (pathDiff > 0.03 || againDiff > 0.03) {
				throw new AssertionError("Grouping faces changed the image: " + pathDiff * 100 + "% / " + againDiff * 100 + "%");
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

			if (culled == 0 || culled2 == 0) throw new AssertionError("Face culling left nothing out");

			// 1b) Utilities: render scale, zoom, free look (still at viewpoint 2, HUD hidden).
			context.runOnClient(client -> {
				NitrogeniumConfig.get().renderScale = 0.5;
				NitrogeniumConfig.get().upscaleFilter = NitrogeniumConfig.UpscaleFilter.BILINEAR;
			});
			context.waitTicks(5);
			Path half = context.takeScreenshot("nitrogenium-scale-50");
			double active = context.computeOnClient(client -> NitrogeniumRuntime.activeRenderScale());
			double scaleDiff = imageDiff(off2, half);
			// the plain (nearest) stretch, without the bicubic shader, must look the same
			context.runOnClient(client -> NitrogeniumConfig.get().upscaleFilter = NitrogeniumConfig.UpscaleFilter.NEAREST);
			context.waitTicks(3);
			Path halfNearest = context.takeScreenshot("nitrogenium-scale-50-nearest");
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] render scale 50% nearest: brightness {}",
					String.format(java.util.Locale.ROOT, "%.1f", brightness(halfNearest)));
			if (Math.abs(brightness(off2) - brightness(halfNearest)) > 12) {
				throw new AssertionError("Scaled world (nearest) looks wrong (brightness changed)");
			}
			context.runOnClient(client -> NitrogeniumConfig.get().upscaleFilter = NitrogeniumConfig.UpscaleFilter.BILINEAR);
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
				((dev.nitrogenium.mixin.client.HudAccessor) client.gui.hud).nitrogenium$setHidden(false);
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
			boolean sortButton = context.computeOnClient(client -> client.gui.screen() != null
					&& net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(client.gui.screen()).stream()
					.anyMatch(b -> "\u21c5".equals(b.getMessage().getString())));
			context.runOnClient(client -> dev.nitrogenium.util.inv.InventoryTweaks.sort(client,
					(net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) client.gui.screen()));
			context.waitTicks(5);
			context.takeScreenshot("nitrogenium-util-inventory");
			context.runOnClient(client -> client.gui.hud.getChat().addClientSystemMessage(net.minecraft.network.chat.Component.literal("Base at 120 64 -340, ask " + client.getUser().getName())));
			context.setScreen(() -> new net.minecraft.client.gui.screens.ChatScreen("", false));
			context.waitTicks(5);
			boolean chatButton = context.computeOnClient(client -> client.gui.screen() != null
					&& net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(client.gui.screen()).stream()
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

			// 2-shaders) Built-in shaders: every quality level against the plain image.
			world.getServer().runCommand("tp @a -6 -52 -6 -40 8");
			world.getServer().runCommand("setblock 4 -44 0 glowstone");
			world.getServer().runCommand("setblock 4 -43 0 lava");
			context.runOnClient(client -> ((dev.nitrogenium.mixin.client.HudAccessor) client.gui.hud).nitrogenium$setHidden(true));
			context.waitTicks(40);
			waitForTerrain(context, "shaders");
			Path plain = context.takeScreenshot("nitrogenium-shader-off");
			for (LightSettings.Preset preset : new LightSettings.Preset[]{LightSettings.Preset.LOW, LightSettings.Preset.MEDIUM,
					LightSettings.Preset.ULTRA, LightSettings.Preset.HIGH}) {
				shaders(context, s -> {
					s.apply(preset);
					s.applyLook(LightSettings.Look.NEUTRAL);
					s.autoReduce = false;
				});
				context.waitTicks(8);
				waitForTerrain(context, "shader-" + preset);
				Path shot = context.takeScreenshot("nitrogenium-shader-" + preset.name().toLowerCase(java.util.Locale.ROOT));
				float ms = measureFrameMs(context);
				boolean on = context.computeOnClient(client -> Lighting.running() && Lighting.finished());
				double diff = imageDiff(plain, shot);
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] shader {}: on {}, failure {}, obstacle {}, {} sources changed, frame {} ms, difference to plain {}%, brightness {}",
						preset, on, context.computeOnClient(client -> String.valueOf(Lighting.failure())), context.computeOnClient(client -> String.valueOf(Lighting.obstacle())),
						context.computeOnClient(client -> Lighting.patchedCount()), String.format(java.util.Locale.ROOT, "%.1f", ms),
						String.format(java.util.Locale.ROOT, "%.2f", diff * 100), String.format(java.util.Locale.ROOT, "%.1f", brightness(shot)));
				if (companion) {
					// Sodium draws the world: the shaders must say so and leave the picture alone
					if (on || context.computeOnClient(client -> Lighting.obstacle() == null)) throw new AssertionError("Built-in shaders run on top of Sodium");
					break;
				}
				if (!on || diff < 0.01) throw new AssertionError("Built-in shaders " + preset + " had no effect");
			}

			// a pond, a tree, grass, crops and a tower to cast shadows
			for (String cmd : new String[]{"fill -10 -61 -12 20 -40 20 air replace lava", "fill -10 -61 -12 20 -40 20 air replace glowstone",
					"fill -10 -61 -12 20 -61 20 grass_block replace air", "fill 0 -61 6 6 -61 12 water", "fill -4 -60 8 -2 -57 10 oak_leaves[persistent=true]",
					"fill 8 -60 4 14 -60 12 short_grass", "setblock 9 -60 6 poppy", "setblock 11 -60 9 dandelion", "fill 7 -60 13 9 -60 15 wheat[age=7]",
					"fill 60 -60 60 60 -52 60 oak_log", "fill 57 -52 57 63 -49 63 oak_leaves[persistent=true] replace air"}) {
				world.getServer().runCommand(cmd);
			}
			world.getServer().runCommand("tick unfreeze");
			world.getServer().runCommand("time set 6000");
			if (!companion) {
				// wind and waves move the picture, and stop when they are switched off
				world.getServer().runCommand("tp @a 3 -58 1 0 30");
				// nothing else may move: no clouds and their shadows, no averaged frames, no eye that adapts
				shaders(context, s -> {
					s.clouds = s.smoothEdges = false;
					s.adaptation = 0;
				});
				context.waitTicks(60);
				waitForTerrain(context, "shader-wind");
				Path windA = context.takeScreenshot("nitrogenium-shader-wind-a");
				context.waitTicks(12);
				Path windB = context.takeScreenshot("nitrogenium-shader-wind-b");
				shaders(context, s -> s.windLeaves = s.windPlants = s.waves = 0);
				context.waitTicks(40);
				Path calmA = context.takeScreenshot("nitrogenium-shader-calm-a");
				context.waitTicks(12);
				Path calmB = context.takeScreenshot("nitrogenium-shader-calm-b");
				shaders(context, s -> {
					s.windLeaves = s.windPlants = s.waves = 1;
					s.clouds = s.smoothEdges = true;
					s.adaptation = new LightSettings().adaptation;
				});
				compare("wind", windA, windB, "calm", calmA, calmB);
				if (imageDiff(windA, windB) < imageDiff(calmA, calmB)) throw new AssertionError("The wind does not move plants and water");

				// shadows: a tower of leaves in the morning sun
				world.getServer().runCommand("time set 2500");
				world.getServer().runCommand("tp @a 70 -48 50 50 32");
				context.waitTicks(30);
				waitForTerrain(context, "shader-shadows");
				context.waitTicks(10);
				Path shadowOn = context.takeScreenshot("nitrogenium-shader-shadows-on");
				int maps = context.computeOnClient(client -> SunShadows.maps()), draws = context.computeOnClient(client -> SunShadows.drawCalls());
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] shadows: {} maps, {} draws, {} quads of creatures, {}", maps, draws,
						context.computeOnClient(client -> SunShadows.entityQuads()), context.computeOnClient(client -> EntityCapture.bounds()));
				LightSettings.Shadows quality = context.computeOnClient(client -> NitrogeniumConfig.get().shaders.shadows);
				shaders(context, s -> s.shadows = LightSettings.Shadows.OFF);
				context.waitTicks(12);
				Path shadowOff = context.takeScreenshot("nitrogenium-shader-shadows-off");
				shaders(context, s -> s.shadows = quality);
				double shade = imageDiff(shadowOn, shadowOff);
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] shadows change {}% of the picture", String.format(java.util.Locale.ROOT, "%.2f", shade * 100));
				if (maps == 0 || shade < 0.005) throw new AssertionError("Shadows did not render");

				// the shore and the tree in the water
				world.getServer().runCommand("time set 5000");
				world.getServer().runCommand("fill 52 -61 46 68 -61 54 water");
				world.getServer().runCommand("tp @a 60 -59 42 0 12");
				context.waitTicks(30);
				waitForTerrain(context, "shader-water");
				Path mirrorOn = context.takeScreenshot("nitrogenium-shader-mirror-on");
				shaders(context, s -> s.mirror = false);
				context.waitTicks(12);
				Path mirrorOff = context.takeScreenshot("nitrogenium-shader-mirror-off");
				shaders(context, s -> s.mirror = true);
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] reflections change {}% of the picture",
						String.format(java.util.Locale.ROOT, "%.2f", imageDiff(mirrorOn, mirrorOff) * 100));

				// own shadow in first person (sun behind, looking at the ground ahead)
				world.getServer().runCommand("time set 1500");
				world.getServer().runCommand("tp @a 40 -60 70 90 50");
				context.waitTicks(20);
				waitForTerrain(context, "shader-own-shadow");
				Path ownOn = context.takeScreenshot("nitrogenium-shader-own-shadow");
				shaders(context, s -> s.ownShadow = false);
				context.waitTicks(16);
				Path ownOff = context.takeScreenshot("nitrogenium-shader-own-shadow-off");
				shaders(context, s -> s.ownShadow = true);
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] own shadow changes {}% of the picture, brightness {} vs {}",
						String.format(java.util.Locale.ROOT, "%.2f", imageDiff(ownOn, ownOff) * 100),
						String.format(java.util.Locale.ROOT, "%.1f", brightness(ownOn)), String.format(java.util.Locale.ROOT, "%.1f", brightness(ownOff)));
				if (imageDiff(ownOn, ownOff) < 0.02) throw new AssertionError("The own shadow is missing");

				// coloured light: a closed stone room at night
				for (String cmd : new String[]{"fill 80 -61 80 92 -54 92 stone hollow", "setblock 82 -60 87 soul_lantern", "setblock 90 -60 87 redstone_torch",
						"setblock 86 -60 91 torch", "setblock 86 -60 87 amethyst_cluster"}) {
					world.getServer().runCommand(cmd);
				}
				world.getServer().runCommand("time set 18000");
				world.getServer().runCommand("tp @a 86 -56 81 0 38");
				context.waitTicks(40);
				waitForTerrain(context, "shader-colours");
				Path colours = context.takeScreenshot("nitrogenium-shader-colored-light");
				shaders(context, s -> s.coloredLight = false);
				context.waitTicks(40);
				waitForTerrain(context, "shader-colours-off");
				Path oneColour = context.takeScreenshot("nitrogenium-shader-colored-light-off");
				shaders(context, s -> s.coloredLight = true);
				Nitrogenium.LOGGER.info("[Nitrogenium-Test] coloured light changes {}% of the picture",
						String.format(java.util.Locale.ROOT, "%.2f", imageDiff(colours, oneColour) * 100));
				if (imageDiff(colours, oneColour) < 0.01) throw new AssertionError("Coloured light had no effect");
			}

			// showcase: trees, pond and a hill at noon, sunset and in rain (for eyes, not asserts)
			for (String cmd : new String[]{"place feature minecraft:oak -7 -60 14", "place feature minecraft:birch 11 -60 18",
					"place feature minecraft:oak 1 -60 20", "place feature minecraft:fancy_oak -12 -60 24",
					"fill 16 -60 16 24 -56 26 stone", "fill 17 -55 17 23 -53 25 stone", "fill 17 -52 17 23 -52 25 grass_block",
					"setblock 7 -60 9 torch", "fill 7 -60 2 9 -58 4 stone_bricks hollow", "setblock 8 -59 3 lantern"}) {
				world.getServer().runCommand(cmd);
			}
			world.getServer().runCommand("tp @a 3 -55 -6 0 18");
			String[][] moments = {{"noon", "time set 6000", "weather clear"}, {"sunset", "time set 12250", "weather clear"}, {"rain", "time set 6000", "weather rain"}};
			for (String[] moment : moments) {
				if (companion) break;
				world.getServer().runCommand(moment[1]);
				world.getServer().runCommand(moment[2]);
				context.waitTicks(moment[0].equals("rain") ? 120 : 30);
				waitForTerrain(context, "showcase");
				context.takeScreenshot("nitrogenium-showcase-" + moment[0]);
			}
			world.getServer().runCommand("weather clear");
			// held item against the sky: must stay solid
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:diamond_sword");
			world.getServer().runCommand("tp @a 3 -55 -6 30 -35");
			context.runOnClient(client -> ((dev.nitrogenium.mixin.client.HudAccessor) client.gui.hud).nitrogenium$setHidden(false));
			context.waitTicks(30);
			context.takeScreenshot("nitrogenium-shader-hand");
			String shaderFailure = context.computeOnClient(client -> String.valueOf(Lighting.failure()));
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] shader failure: {}", shaderFailure);
			if (!"null".equals(shaderFailure)) throw new AssertionError("Shaders failed: " + shaderFailure);
			world.getServer().runCommand("item replace entity @a weapon.mainhand with minecraft:air");
			world.getServer().runCommand("tp @a 3 -55 -6 0 18");
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("tick freeze");
			shaders(context, s -> s.apply(LightSettings.Preset.OFF));
			context.waitTicks(4);
			context.takeScreenshot("nitrogenium-shader-off-again");
			if (context.computeOnClient(client -> Lighting.running())) throw new AssertionError("The shaders did not switch off");

			// 2a) Entity culling: an armor stand and a chest behind a stone wall.
			world.getServer().runCommand("tp @a -30 -60 34 -90 0");
			if (companion) allChunks(context, world);
			context.runOnClient(client -> ((dev.nitrogenium.mixin.client.HudAccessor) client.gui.hud).nitrogenium$setHidden(true));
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
			context.runOnClient(client -> ((dev.nitrogenium.mixin.client.HudAccessor) client.gui.hud).nitrogenium$setHidden(true));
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
				((dev.nitrogenium.mixin.client.HudAccessor) client.gui.hud).nitrogenium$setHidden(false);
			});
			world.getServer().runCommand("time set 6000");
			world.getServer().runCommand("tp @a -24 -60 31 -90 30");
			context.waitTicks(20);
			context.takeScreenshot("nitrogenium-info-hud");
			context.runOnClient(client -> NitrogeniumConfig.get().infoHud = false);

			testBenchmark(context, companion);
			// digging needs ground: with a shader pack on a software GPU 1.21.8 to 1.21.11 load too few chunks in time
			int chunks = context.computeOnClient(client -> client.level.getChunkSource().getLoadedChunksCount());
			if (companion && chunks < 100) Nitrogenium.LOGGER.info("[Nitrogenium-Test] utilities not tested: only {} chunks", chunks);
			else testUtilities(context, world);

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

	/** Vulkan backend: nothing may call OpenGL (that aborts the process), the rest of the mod keeps working. */
	private static void vulkanTest(ClientGameTestContext context) {
		Path plain = context.takeScreenshot("nitrogenium-vulkan-world");
		context.runOnClient(client -> {
			NitrogeniumConfig cfg = NitrogeniumConfig.get();
			cfg.shaders.enabled = true;
			cfg.renderScale = 0.5;
			cfg.lightOverlay = true;
			cfg.minimap = true;
			cfg.infoHud = true;
			cfg.durabilityHud = true;
		});
		context.waitTicks(60);
		Path all = context.takeScreenshot("nitrogenium-vulkan-everything-on");
		boolean active = context.computeOnClient(client -> Lighting.running());
		double scale = context.computeOnClient(client -> dev.nitrogenium.render.scale.RenderScaler.wantedScale());
		Nitrogenium.LOGGER.info("[Nitrogenium-Test] vulkan: shaders active {}, render scale {}, brightness {} -> {}", active, scale,
				brightness(plain), brightness(all));
		if (active || scale != 1.0) throw new AssertionError("OpenGL-only features ran on Vulkan");
		for (OptionPages.Tab tab : OptionPages.Tab.values()) {
			context.setScreen(() -> NitrogeniumOptionsScreen.openOn(null, tab));
			context.waitTicks(10);
			context.takeScreenshot("nitrogenium-vulkan-menu-" + tab.name().toLowerCase(java.util.Locale.ROOT));
		}
		context.setScreen(() -> null);
		context.runOnClient(client -> {
			NitrogeniumConfig cfg = NitrogeniumConfig.get();
			cfg.shaders.enabled = false;
			cfg.renderScale = 1.0;
			cfg.lightOverlay = false;
		});
		context.waitTicks(20);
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
				var builder = client.levelRenderer.sectionRenderDispatcher();
				return "upload=0 scheduled=" + builder.getCompileQueueSize()
						+ " complete=" + client.levelRenderer.hasRenderedAllSections()
						+ " built=" + client.levelExtractor.countRenderedSections()
						+ " budget=" + NitrogeniumConfig.get().budgetedChunkUploads;
			});
			Nitrogenium.LOGGER.info("[Nitrogenium-Test] terrain {} t={}s {}", label, second, state);
			if (second >= 5 && context.computeOnClient(client -> client.levelRenderer.hasRenderedAllSections()
					&& client.levelExtractor.countRenderedSections() > 50)) return;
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

	/** Changes the shader settings; they take effect with the next frame. */
	/** With a shader pack on a software GPU the client is slow, and the game sends slow clients hardly any chunks. */
	private static void allChunks(ClientGameTestContext context, TestSingleplayerContext world) {
		int last = -1, same = 0;
		for (int i = 0; i < 60 && same < 3; i++) {
			world.getServer().runOnServer(server -> {
				for (var player : server.getPlayerList().getPlayers()) {
					try {
						for (String f : new String[]{"desiredChunksPerTick", "batchQuota"}) {
							var field = player.connection.chunkSender.getClass().getDeclaredField(f);
							field.setAccessible(true);
							field.setFloat(player.connection.chunkSender, 64f);
						}
					} catch (ReflectiveOperationException e) {
						throw new AssertionError(e);
					}
				}
			});
			context.waitTicks(10);
			int n = context.computeOnClient(client -> client.level.getChunkSource().getLoadedChunksCount());
			same = n == last ? same + 1 : 0;
			last = n;
		}
		Nitrogenium.LOGGER.info("[Nitrogenium-Test] {} chunks on the client", last);
		context.waitTicks(40);
	}

	private static void shaders(ClientGameTestContext context, java.util.function.Consumer<LightSettings> change) {
		context.runOnClient(client -> change.accept(NitrogeniumConfig.get().shaders));
	}

	private static void compare(String a, Path a1, Path a2, String b, Path b1, Path b2) {
		Nitrogenium.LOGGER.info("[Nitrogenium-Test] change between two moments: {} {}%, {} {}%", a, String.format(java.util.Locale.ROOT, "%.2f", imageDiff(a1, a2) * 100),
				b, String.format(java.util.Locale.ROOT, "%.2f", imageDiff(b1, b2) * 100));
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
