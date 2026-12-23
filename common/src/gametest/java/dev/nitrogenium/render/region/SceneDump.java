package dev.nitrogenium.render.region;

import com.mojang.blaze3d.opengl.GlBuffer;
import com.mojang.blaze3d.opengl.GlTexture;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.post.ShaderSettings;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPOutputStream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.client.renderer.chunk.*;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.*;
import net.minecraft.world.level.levelgen.Heightmap;
import org.lwjgl.opengl.*;

public class SceneDump implements FabricClientGameTest {
	record Scene(String name, ResourceKey<Biome> biome, boolean build) {}

	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(client -> {
			client.options.renderDistance().set(10);
			client.options.chunkSectionFadeInTime().set(0.0);
			client.options.menuBackgroundBlurriness().set(0);
			NitrogeniumConfig.get().telemetryHud = false;
			ShaderSettings s = NitrogeniumConfig.get().shaders;
			s.apply(ShaderSettings.Preset.LOW);
			s.coloredLight = true;
			s.water = true;
			s.waving = true;
			NitrogeniumConfig.get().directionalFaceCulling = false;
		});
		try (TestSingleplayerContext world = context.worldBuilder().setUseConsistentSettings(false).adjustSettings(c -> {
			c.setSeed("nitro-light-7");
			c.setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
			c.setAllowCommands(true);
		}).create()) {
			var server = world.getServer();
			for (String c : new String[] {"gamerule doDaylightCycle false", "gamerule doWeatherCycle false", "gamerule doMobSpawning false", "time set 6000", "weather clear", "gamemode spectator @a", "kill @e[type=!player]"}) server.runCommand(c);
			for (Scene s : List.of(new Scene("cherry", Biomes.CHERRY_GROVE, false), new Scene("river", Biomes.RIVER, false), new Scene("savanna", Biomes.SAVANNA, false),
					new Scene("beach", Biomes.BEACH, true))) {
				int[] at = server.computeOnServer(mc -> {
					var level = mc.overworld();
					var found = level.findClosestBiome3d(h -> h.is(s.biome), new BlockPos(0, 70, 0), 6400, 32, 64);
					BlockPos p = found == null ? BlockPos.ZERO : found.getFirst();
					level.getChunk(p.getX() >> 4, p.getZ() >> 4);
					return new int[] {p.getX(), level.getHeight(Heightmap.Types.MOTION_BLOCKING, p.getX(), p.getZ()), p.getZ(), found == null ? 0 : 1};
				});
				System.out.println("[Dump] " + s.name + " at " + Arrays.toString(at));
				server.runCommand("tp @a " + at[0] + " " + (at[1] + 6) + " " + at[2] + " 0 20");
				context.waitTicks(60);
				if (s.build) {
					int x = at[0], z = at[2], y = at[1];
					for (String c : new String[] {
							"fill X0 Y0 Z0 X12 Y0 Z12 stone_bricks", "fill X0 Y1 Z0 X12 Y6 Z12 air", "fill X0 Y6 Z0 X12 Y6 Z12 dark_oak_planks",
							"fill X0 Y1 Z0 X0 Y5 Z0 quartz_pillar", "fill X12 Y1 Z0 X12 Y5 Z0 quartz_pillar", "fill X0 Y1 Z12 X0 Y5 Z12 white_concrete", "fill X12 Y1 Z12 X12 Y5 Z12 white_concrete",
							"fill X0 Y1 Z6 X6 Y5 Z6 oak_planks", "fill X6 Y1 Z6 X6 Y5 Z12 cobblestone", "setblock X2 Y3 Z7 wall_torch[facing=south]", "setblock X9 Y5 Z9 lantern[hanging=true]",
							"setblock X3 Y1 Z3 glowstone", "setblock X9 Y1 Z3 sea_lantern", "setblock X10 Y1 Z10 iron_block", "setblock X8 Y1 Z10 gold_block", "setblock X4 Y1 Z9 soul_lantern",
							"fill X7 Y1 Z6 X11 Y4 Z6 light_blue_stained_glass", "fill X0 Y1 Z7 X0 Y4 Z11 glass", "setblock X11 Y1 Z2 redstone_torch", "fill X13 Y0 Z2 X18 Y0 Z8 water", "fill X13 Y-1 Z2 X18 Y-3 Z8 gravel",
							"setblock X2 Y1 Z10 lava_cauldron", "setblock X5 Y1 Z1 shroomlight", "fill X1 Y5 Z0 X11 Y5 Z0 oak_leaves[persistent=true]", "setblock X10 Y1 Z7 diamond_block", "setblock X1 Y1 Z1 campfire"}) {
						String t = c;
						java.util.regex.Matcher m = java.util.regex.Pattern.compile("([XYZ])(-?\\d+)").matcher(c);
						StringBuilder b = new StringBuilder();
						while (m.find()) m.appendReplacement(b, Integer.toString((m.group(1).equals("X") ? x : m.group(1).equals("Y") ? y : z) + Integer.parseInt(m.group(2))));
						m.appendTail(b);
						server.runCommand(b.toString());
					}
				}
				for (int k = 0; k < 10; k++) {
					server.runCommand("tp @a " + at[0] + " " + (at[1] + (k < 5 ? 6 : 30)) + " " + at[2] + " " + (k * 72) + " " + (k < 5 ? 15 : 45));
					context.waitTicks(30);
					for (int i = 0; i < 60; i++) {
						context.waitTicks(5);
						if (context.computeOnClient(c -> c.levelRenderer.hasRenderedAllSections())) break;
					}
				}
				server.runCommand("tp @a " + at[0] + " " + (at[1] + 6) + " " + at[2] + " 0 15");
				context.waitTicks(20);
				context.takeScreenshot("dump-" + s.name);
				context.runOnClient(c -> dump(c, s.name, at));
			}
		}
	}

	private static SectionRenderDispatcher.RenderSection[] sections(Minecraft c) {
		try {
			var f = net.minecraft.client.renderer.LevelRenderer.class.getDeclaredField("viewArea");
			f.setAccessible(true);
			Object area = f.get(c.levelRenderer);
			var g = area.getClass().getDeclaredField("sections");
			g.setAccessible(true);
			return (SectionRenderDispatcher.RenderSection[]) g.get(area);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	private static byte[] read(int handle, long off, int len) {
		ByteBuffer b = org.lwjgl.system.MemoryUtil.memAlloc(len);
		GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER, handle);
		GL15.glGetBufferSubData(GL31.GL_COPY_READ_BUFFER, off, b);
		byte[] r = new byte[len];
		b.get(r);
		org.lwjgl.system.MemoryUtil.memFree(b);
		return r;
	}

	private static void dump(Minecraft c, String name, int[] at) {
		try {
			dump0(c, name, at);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static void dump0(Minecraft c, String name, int[] at) throws IOException {
		StringBuilder head = new StringBuilder();
		ByteArrayOutputStream body = new ByteArrayOutputStream(1 << 26);
		for (int li = 0; li < 2; li++) {
			for (int i = 0; i < RegionRenderer.regionListSize(); i++) {
				Region r = RegionRenderer.regionAt(i);
				RegionArena a = r.arenas[li];
				if (a == null || !(a.buffer instanceof GlBuffer gl)) continue;
				int n = 0;
				for (ArenaSlice s : a.live) {
					byte[] d = read(gl.handle, (long) s.offset * 4 * a.vertexStride, s.quads * 4 * a.vertexStride);
					body.write(d);
					n += s.quads * 4;
				}
				head.append(li).append(' ').append(r.originX - at[0]).append(' ').append(r.originY).append(' ').append(r.originZ - at[2]).append(' ').append(n).append(' ').append(a.vertexStride).append('\n');
			}
		}
		for (var s : sections(c)) {
			SectionBuffers b = s.getSectionMesh().getBuffers(ChunkSectionLayer.TRANSLUCENT);
			if (b == null || !(b.getVertexBuffer() instanceof GlBuffer gl)) continue;
			int n = b.getIndexCount() / 6 * 4;
			body.write(read(gl.handle, 0, n * 32));
			var o = s.getRenderOrigin();
			head.append(2).append(' ').append(o.getX() - at[0]).append(' ').append(o.getY()).append(' ').append(o.getZ() - at[2]).append(' ').append(n).append(" 32\n");
		}
		int atlas = ((GlTexture) c.getTextureManager().getTexture(TextureAtlas.LOCATION_BLOCKS).getTexture()).glId();
		GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas);
		int w = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_WIDTH), h = GL11.glGetTexLevelParameteri(GL11.GL_TEXTURE_2D, 0, GL11.GL_TEXTURE_HEIGHT);
		for (int l = 0; l < 5; l++) {
			int lw = w >> l, lh = h >> l;
			ByteBuffer b = org.lwjgl.system.MemoryUtil.memAlloc(lw * lh * 4);
			GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
			GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
			GL11.glGetTexImage(GL11.GL_TEXTURE_2D, l, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, b);
			byte[] d = new byte[lw * lh * 4];
			b.get(d);
			org.lwjgl.system.MemoryUtil.memFree(b);
			body.write(d);
		}
		head.insert(0, "atlas " + w + " " + h + " 5\norigin " + at[0] + " " + at[1] + " " + at[2] + "\n");
		Files.createDirectories(Path.of("scenes"));
		Files.writeString(Path.of("scenes/" + name + ".txt"), head.toString());
		Files.write(Path.of("scenes/" + name + ".bin"), body.toByteArray());
		System.out.println("[Dump] " + name + " bytes " + body.size());
	}
}
