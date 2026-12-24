package dev.nitrogenium.gametest;

import dev.nitrogenium.gametest.harness.ClientGameTestContext;
import dev.nitrogenium.gametest.harness.TestSingleplayerContext;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import dev.nitrogenium.engine.Format;
import dev.nitrogenium.engine.Host;
import dev.nitrogenium.engine.Mesh;
import dev.nitrogenium.engine.Packer;
import dev.nitrogenium.mesh.Looks;
import dev.nitrogenium.mesh.Mesher;
import dev.nitrogenium.mesh.Tints;
import dev.nitrogenium.terrain.LiveRegion;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.client.renderer.RenderType;
import dev.nitrogenium.terrain.TerrainPass;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.material.FluidState;
import org.lwjgl.system.MemoryUtil;

/** Sections made by the mod's mesher against the same sections made by the game's own block renderer, quad by quad. */
public class LightPort {
	private static final RenderType[] LAYERS = RenderType.chunkBufferLayers().toArray(new RenderType[0]);
	private static final Format[] FORMATS = new Format[LAYERS.length];
	private static final boolean[] SORTED = new boolean[LAYERS.length];

	static {
		Arrays.fill(FORMATS, Format.NARROW);
		SORTED[TerrainPass.index(RenderType.translucent())] = true;
		FORMATS[TerrainPass.index(RenderType.translucent())] = Format.WIDE;
	}

	private Constructor<Mesh> make;
	private Field parts, address, quads, low, high;
	private Method free;
	private long exact, near, wrong, misplaced, linksWrong, sections;
	private int shown;
	private final Map<String, Integer> kinds = new TreeMap<>();

	private static void say(String f, Object... a) {
		System.out.printf(Locale.ROOT, "[Light] " + f + "%n", a);
	}

	public void runTest(ClientGameTestContext c) {
		try {
			make = Mesh.class.getDeclaredConstructor(int.class, int.class, int.class, int.class, int.class, boolean.class, int.class);
			make.setAccessible(true);
			parts = Mesh.class.getDeclaredField("parts");
			parts.setAccessible(true);
			Class<?> part = parts.getType().getComponentType();
			address = part.getDeclaredField("address");
			quads = part.getDeclaredField("quads");
			low = part.getDeclaredField("low");
			high = part.getDeclaredField("high");
			for (Field f : new Field[]{address, quads, low, high}) f.setAccessible(true);
			free = Mesh.class.getDeclaredMethod("free");
			free.setAccessible(true);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
		c.runOnClient(client -> {
			client.options.renderDistance().set(8);
			client.options.enableVsync().set(false);
			client.options.framerateLimit().set(30);
		});
		try (TestSingleplayerContext sp = c.createWorld("nitro-light-7")) {
			sp.getServer().runOnServer(server -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), "gamemode spectator @a"));
			c.waitTicks(300);
			for (int i = 0, same = 0, last = 0; i < 60 && same < 5; i++) {
				c.waitTicks(20);
				int n = c.computeOnClient(client -> client.level.getChunkSource().getLoadedChunksCount());
				same = n == last ? same + 1 : 0;
				last = n;
			}
			c.runOnClient(this::world);
			for (int mode = 0; mode < 3; mode++) {
				int m = mode;
				c.runOnClient(client -> soup(client, m));
			}
			c.runOnClient(this::time);
		} catch (Throwable t) {
			say("failed: %s", t);
			t.printStackTrace(System.out);
		}
		say("end");
	}

	private Mesh mesh(int x, int y, int z) {
		try {
			return make.newInstance((x & 7) | (z & 7) << 3 | (y & 3) << 6, 0, x, y, z, false, LAYERS.length);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	/** Everything that was generated around the player. */
	private void world(Minecraft client) {
		ClientLevel level = client.level;
		Mesher mesher = new Mesher(new Looks(level), FORMATS, SORTED);
		int px = client.player.chunkPosition().x, pz = client.player.chunkPosition().z;
		for (int z = pz - 5; z <= pz + 5; z++) for (int x = px - 5; x <= px + 5; x++) for (int y = level.getMinSection(); y < level.getMaxSection(); y++) compare(client, mesher, x, y, z);
		mesher.close();
		report("world");
	}

	/** Random blocks of all kinds in random light. 0: anything next to anything, 1: a few kinds per section, 2: blocks with their relatives. */
	private void soup(Minecraft client, int mode) {
		ClientLevel level = client.level;
		Random r = new Random(mode);
		List<BlockState> all = new ArrayList<>();
		for (BlockState s : Block.BLOCK_STATE_REGISTRY) all.add(s);
		List<Block> blocks = new ArrayList<>();
		for (Block b : net.minecraft.core.registries.BuiltInRegistries.BLOCK) blocks.add(b);
		int k = 0;
		int px = client.player.chunkPosition().x, pz = client.player.chunkPosition().z, base = 8, n = 0;
		for (int round = 0; round < (mode == 0 ? 6 : 12); round++) {
			for (int cz = -2; cz <= 2; cz++) {
				for (int cx = -2; cx <= 2; cx++) {
					LevelChunk chunk = level.getChunk(px + cx, pz + cz);
					for (int cy = -2; cy <= 2; cy++) {
						LevelChunkSection s = chunk.getSection(chunk.getSectionIndexFromSectionY(base + cy));
						BlockState[] few = new BlockState[1 + r.nextInt(7)];
						Block one = blocks.get(k++ % blocks.size());
						for (int i = 0; i < few.length; i++) {
							List<BlockState> its = one.getStateDefinition().getPossibleStates();
							few[i] = mode == 2 && i > 0 ? its.get(r.nextInt(its.size())) : all.get(r.nextInt(all.size()));
						}
						int empty = r.nextInt(4);
						for (int i = 0; i < 4096; i++) {
							BlockState b = r.nextInt(8) < empty ? LiveRegion.AIR : mode == 0 ? all.get(n++ % all.size()) : few[r.nextInt(few.length)];
							s.setBlockState(i & 15, i >> 8, i >> 4 & 15, b, false);
						}
						// biomes: one, a few, or anything in every corner
						List<Holder<Biome>> kinds = new ArrayList<>();
						level.registryAccess().lookupOrThrow(Registries.BIOME).listElements().forEach(kinds::add);
						Holder<Biome> main = kinds.get(r.nextInt(kinds.size())), second = kinds.get(r.nextInt(kinds.size()));
						@SuppressWarnings("unchecked")
						PalettedContainer<Holder<Biome>> biomes = (PalettedContainer<Holder<Biome>>) s.getBiomes();
						for (int i = 0; i < 64; i++) biomes.getAndSetUnchecked(i & 3, i >> 4, i >> 2 & 3, round % 3 == 0 ? main : round % 3 == 1 ? (r.nextInt(3) == 0 ? second : main) : kinds.get(r.nextInt(kinds.size())));
						for (LightLayer l : LightLayer.values()) {
							DataLayer d = level.getLightEngine().getLayerListener(l).getDataLayerData(SectionPos.of(px + cx, base + cy, pz + cz));
							if (d == null) continue;
							for (int i = 0; i < 4096; i++) d.set(i & 15, i >> 8, i >> 4 & 15, r.nextInt(3) == 0 ? 0 : r.nextInt(16));
						}
					}
				}
			}
			level.clearTintCaches();
			Mesher mesher = new Mesher(new Looks(level), FORMATS, SORTED);
			for (int cz = -2; cz <= 2; cz++) for (int cx = -2; cx <= 2; cx++) for (int cy = -2; cy <= 2; cy++) if (mode == 2 || Math.max(Math.max(Math.abs(cx), Math.abs(cz)), Math.abs(cy)) < 2) compare(client, mesher, px + cx, base + cy, pz + cz);
			mesher.close();
		}
		for (int cz = -2; cz <= 2; cz++) for (int cx = -2; cx <= 2; cx++) for (int cy = -2; cy <= 2; cy++) {
			LevelChunk chunk = level.getChunk(px + cx, pz + cz);
			LevelChunkSection s = chunk.getSection(chunk.getSectionIndexFromSectionY(base + cy));
			for (int i = 0; i < 4096; i++) s.setBlockState(i & 15, i >> 8, i >> 4 & 15, LiveRegion.AIR, false);
		}
		report("soup " + mode);
	}

	private void report(String what) {
		say("%s: %d sections, quads: %d the same, %d nearly, %d wrong; %d in a wrong group, %d wrong links", what, sections, exact, near, wrong, misplaced, linksWrong);
		int n = 0;
		for (Map.Entry<String, Integer> e : kinds.entrySet()) if (n++ < 30) say("   %s: %d", e.getKey(), e.getValue());
		exact = near = wrong = misplaced = linksWrong = sections = 0;
		kinds.clear();
	}

	// ---- the game's way ----

	private final ByteBufferBuilder[] memory = new ByteBufferBuilder[LAYERS.length];
	private final Packer packer = new Packer();

	private long game(Minecraft client, LiveRegion region, Mesh to) {
		BufferBuilder[] out = new BufferBuilder[LAYERS.length];
		ModelBlockRenderer blocks = new ModelBlockRenderer(client.getBlockColors());
		VisGraph graph = new VisGraph();
		PoseStack pose = new PoseStack();
		RandomSource random = RandomSource.create();
		BlockPos from = new BlockPos(to.x << 4, to.y << 4, to.z << 4);
		ModelBlockRenderer.enableCaching();
		for (BlockPos p : BlockPos.betweenClosed(from, from.offset(15, 15, 15))) {
			BlockState s = region.getBlockState(p);
			if (s.isSolidRender(region, p)) graph.setOpaque(p);
			FluidState f = s.getFluidState();
			if (!f.isEmpty()) client.getBlockRenderer().renderLiquid(p, region, layer(out, ItemBlockRenderTypes.getRenderLayer(f)), s, f);
			if (s.getRenderShape() != RenderShape.MODEL) continue;
			random.setSeed(s.getSeed(p));
			BakedModel list = new Shown(client.getBlockRenderer().getBlockModel(s), region, p.immutable());
			pose.pushPose();
			pose.translate((float) (p.getX() & 15), (float) (p.getY() & 15), (float) (p.getZ() & 15));
			blocks.tesselateBlock(region, list, s, p, pose, layer(out, ItemBlockRenderTypes.getChunkRenderType(s)), true, random, s.getSeed(p), OverlayTexture.NO_OVERLAY);
			pose.popPose();
		}
		ModelBlockRenderer.clearCache();
		VertexFormat v = DefaultVertexFormat.BLOCK;
		Packer.Source source = new Packer.Source(v.getVertexSize(), v.getOffset(VertexFormatElement.POSITION), v.getOffset(VertexFormatElement.COLOR), v.getOffset(VertexFormatElement.UV0), v.getOffset(VertexFormatElement.UV2));
		for (int l = 0; l < out.length; l++) {
			if (out[l] == null) continue;
			MeshData data = out[l].build();
			if (data == null) continue;
			packer.pack(to, l, false, FORMATS[l], source, MemoryUtil.memAddress(data.vertexBuffer()), data.drawState().vertexCount() / 4, 0f, 0f, 0f);
			data.close();
		}
		java.util.BitSet bits = ((dev.nitrogenium.mixin.render.terrain.VisibilitySetAccessor) graph.resolve()).nitrogenium$data();
		return bits.isEmpty() ? 0L : bits.toLongArray()[0];
	}

	/** 1.21.1 also draws sides that lie flat against a whole block: nobody can see them, and the mesher leaves them out. */
	private record Shown(BakedModel of, LiveRegion in, BlockPos at) implements BakedModel {
		@Override
		public List<BakedQuad> getQuads(BlockState s, Direction d, RandomSource r) {
			if (d != null) {
				BlockPos n = at.relative(d);
				BlockState b = in.getBlockState(n);
				if (b.canOcclude() && Block.isShapeFullBlock(b.getFaceOcclusionShape(in, n, d.getOpposite()))) return List.of();
			}
			return of.getQuads(s, d, r);
		}

		@Override
		public boolean useAmbientOcclusion() {
			return of.useAmbientOcclusion();
		}

		@Override
		public boolean isGui3d() {
			return of.isGui3d();
		}

		@Override
		public boolean usesBlockLight() {
			return of.usesBlockLight();
		}

		@Override
		public boolean isCustomRenderer() {
			return false;
		}

		@Override
		public TextureAtlasSprite getParticleIcon() {
			return of.getParticleIcon();
		}

		@Override
		public ItemTransforms getTransforms() {
			return of.getTransforms();
		}

		@Override
		public ItemOverrides getOverrides() {
			return of.getOverrides();
		}
	}

	private BufferBuilder layer(BufferBuilder[] out, RenderType layer) {
		int l = TerrainPass.index(layer);
		if (memory[l] == null) memory[l] = new ByteBufferBuilder(1 << 20);
		if (out[l] == null) out[l] = new BufferBuilder(memory[l], VertexFormat.Mode.QUADS, DefaultVertexFormat.BLOCK);
		return out[l];
	}

	// ---- comparison ----

	private Tints tints;

	private void compare(Minecraft client, Mesher mesher, int x, int y, int z) {
		ClientLevel level = client.level;
		if (tints == null) tints = new Tints(level);
		LiveRegion region = new LiveRegion(level, x, y, z, Map.of(), tints), plain = new LiveRegion(level, x, y, z, Map.of(), null);
		Mesh ours = mesh(x, y, z), theirs = mesh(x, y, z);
		if (!mesher.build(ours, region, 8f, 8f, 8f)) {
			kinds.merge("left to the game", 1, Integer::sum);
			return;
		}
		long links = game(client, plain, theirs);
		sections++;
		if ((links ^ ours.links) << 28 != 0) linksWrong++;
		for (int l = 0; l < LAYERS.length; l++) {
			long[][] a = quads(ours, l, true), b = quads(theirs, l, false);
			Arrays.sort(a, Arrays::compare);
			Arrays.sort(b, Arrays::compare);
			List<long[]> left = new ArrayList<>(), right = new ArrayList<>();
			int i = 0, j = 0;
			while (i < a.length || j < b.length) {
				int k = i == a.length ? 1 : j == b.length ? -1 : Arrays.compare(a[i], b[j]);
				if (k == 0) {
					exact++;
					i++;
					j++;
				} else if (k < 0) {
					left.add(a[i++]);
				} else {
					right.add(b[j++]);
				}
			}
			for (long[] q : left) {
				int best = -1, least = Integer.MAX_VALUE;
				for (int n = 0; n < right.size(); n++) {
					int d = distance(q, right.get(n));
					if (d < least) {
						least = d;
						best = n;
					}
				}
				if (best >= 0 && least < 1000) {
					near++;
					String how = what(q, right.get(best));
					kinds.merge("differs by " + how, 1, Integer::sum);
					if (!how.contains("colour 0 lamp 0 sky 0") && !how.contains("colour 1 lamp 0 sky 0")) {
						complain("other light", q, region, x, y, z, l);
						if (shown < 40) say("   colours %08x %08x %08x %08x against %08x %08x %08x %08x", (int) q[1], (int) q[3], (int) q[5], (int) q[7], (int) right.get(best)[1], (int) right.get(best)[3], (int) right.get(best)[5], (int) right.get(best)[7]);
					}
					right.remove(best);
				} else {
					wrong++;
					complain("too much", q, region, x, y, z, l);
				}
			}
			for (long[] q : right) {
				wrong++;
				complain("missing", q, region, x, y, z, l);
			}
		}
		try {
			free.invoke(ours);
			free.invoke(theirs);
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	/** Greatest difference of a place or texture coordinate; colours and lights are allowed to differ and count little. */
	private static int distance(long[] a, long[] b) {
		int d = 0;
		for (int v = 0; v < 4; v++) {
			for (int s = 0; s < 48; s += 16) {
				int k = Math.abs((int) (a[v * 2] >>> s & 0xFFFF) - (int) (b[v * 2] >>> s & 0xFFFF));
				if (k > 2) return Integer.MAX_VALUE - 1;
				d += k * 100;
			}
			for (int s = 32; s < 64; s += 16) {
				int k = Math.abs((int) (a[v * 2 + 1] >>> s & 0xFFFF) - (int) (b[v * 2 + 1] >>> s & 0xFFFF));
				if (k > 2) return Integer.MAX_VALUE - 1;
				d += k * 100;
			}
			for (int s = 0; s < 24; s += 8) d += Math.min(5, Math.abs((int) (a[v * 2 + 1] >>> s & 0xFF) - (int) (b[v * 2 + 1] >>> s & 0xFF)));
			if (a[v * 2] >>> 48 != b[v * 2] >>> 48) d++;
		}
		return a[8] == b[8] && a[9] == b[9] ? d : Integer.MAX_VALUE - 1;
	}

	private static String what(long[] a, long[] b) {
		int place = 0, texture = 0, color = 0, lamp = 0, sky = 0;
		for (int v = 0; v < 4; v++) {
			for (int s = 0; s < 48; s += 16) place = Math.max(place, Math.abs((int) (a[v * 2] >>> s & 0xFFFF) - (int) (b[v * 2] >>> s & 0xFFFF)));
			for (int s = 32; s < 64; s += 16) texture = Math.max(texture, Math.abs((int) (a[v * 2 + 1] >>> s & 0xFFFF) - (int) (b[v * 2 + 1] >>> s & 0xFFFF)));
			for (int s = 0; s < 24; s += 8) color = Math.max(color, Math.abs((int) (a[v * 2 + 1] >>> s & 0xFF) - (int) (b[v * 2 + 1] >>> s & 0xFF)));
			lamp = Math.max(lamp, Math.abs((int) (a[v * 2] >>> 48 & 127) - (int) (b[v * 2] >>> 48 & 127)));
			sky = Math.max(sky, Math.abs((int) (a[v * 2] >>> 55 & 127) - (int) (b[v * 2] >>> 55 & 127)));
		}
		return "place " + place + " texture " + texture + " colour " + color + " lamp " + lamp + " sky " + sky;
	}

	private void complain(String what, long[] q, LiveRegion region, int x, int y, int z, int layer) {
		float cx = 0, cy = 0, cz = 0;
		for (int v = 0; v < 4; v++) {
			cx += ((q[v * 2] & 0xFFFF) / 2048f - 8f) / 4;
			cy += ((q[v * 2] >>> 16 & 0xFFFF) / 2048f - 8f) / 4;
			cz += ((q[v * 2] >>> 32 & 0xFFFF) / 2048f - 8f) / 4;
		}
		BlockPos p = new BlockPos((x << 4) + (int) Math.floor(cx), (y << 4) + (int) Math.floor(cy), (z << 4) + (int) Math.floor(cz));
		String name = String.valueOf(region.getBlockState(p).getBlock());
		kinds.merge(String.format("%s %.24s %s", what, LAYERS[layer], name), 1, Integer::sum);
		if (shown++ < 40) say("%s: %.24s, middle %.3f %.3f %.3f, %s; above %s", what, LAYERS[layer], cx, cy, cz, region.getBlockState(p), region.getBlockState(p.above()));
	}

	private long[][] quads(Mesh m, int l, boolean check) {
		try {
			Object part = ((Object[]) parts.get(m))[l];
			if (part == null) return new long[0][];
			long p = address.getLong(part), lo = low.getLong(part), hi = high.getLong(part);
			long[][] all = new long[quads.getInt(part)][10];
			int stride = FORMATS[l].stride;
			for (int q = 0; q < all.length; q++) {
				for (int v = 0; v < 4; v++, p += stride) {
					all[q][v * 2] = MemoryUtil.memGetLong(p);
					all[q][v * 2 + 1] = MemoryUtil.memGetLong(p + 8);
					if (stride == 20) all[q][8 + v / 2] |= (MemoryUtil.memGetInt(p + 16) & 0xFFFFFFFFL) << (v & 1) * 32;
				}
			}
			if (check && !SORTED[l] && hi >= 0) { // a negative number: too many quads to say where they look
				for (int g = 0, q = 0; g < 7; g++) {
					int n = (int) (g < 4 ? lo >>> g * 16 : hi >>> (g - 4) * 16) & 0xFFFF;
					for (int i = 0; i < n; i++, q++) {
						if (g == 3) continue;
						float[] f = new float[12];
						for (int v = 0; v < 4; v++) for (int a = 0; a < 3; a++) f[v * 3 + a] = (all[q][v * 2] >>> a * 16 & 0xFFFF) / 2048f - 8f;
						int real = Packer.side(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7], f[8], f[9], f[10], f[11]);
						if (real == g) continue;
						misplaced++;
						if (shown++ < 25) say("group %d, really %d: %s", g, real, Arrays.toString(f));
					}
				}
			}
			return all;
		} catch (ReflectiveOperationException e) {
			throw new RuntimeException(e);
		}
	}

	// ---- time ----

	private void time(Minecraft client) {
		try {
			ClientLevel level = client.level;
			Class<?> type = Class.forName("dev.nitrogenium.terrain.LevelHost");
			Constructor<?> k = type.getDeclaredConstructor(ClientLevel.class, int.class, Format[].class, boolean[].class);
			k.setAccessible(true);
			Host mod = (Host) k.newInstance(level, 1, FORMATS, SORTED), game = (Host) k.newInstance(level, 1, FORMATS, SORTED);
			Field looks = type.getDeclaredField("looks");
			looks.setAccessible(true);
			looks.set(game, null);
			Host.Worker a = mod.worker(), b = game.worker();
			int px = client.player.chunkPosition().x, pz = client.player.chunkPosition().z;
			Host.Camera camera = new Host.Camera(client.player.getX(), client.player.getY(), client.player.getZ());
			for (int round = 0; round < 6; round++) {
				long[] ns = new long[2];
				int n = 0;
				for (int i = 0; i < 2; i++) {
					Host h = i == 0 ? mod : game;
					Host.Worker w = i == 0 ? a : b;
					n = 0;
					for (int z = pz - 5; z <= pz + 5; z++) for (int x = px - 5; x <= px + 5; x++) for (int y = level.getMinSection(); y < level.getMaxSection(); y++) {
						if (h.empty(x, y, z)) continue;
						Object prepared = h.prepare(x, y, z);
						Mesh m = mesh(x, y, z);
						long t = System.nanoTime();
						w.build(m, prepared, camera);
						ns[i] += System.nanoTime() - t;
						free.invoke(m);
						n++;
					}
				}
				say("time per section: ours %.1f us, the game's way %.1f us (%d sections)", ns[0] / 1e3 / n, ns[1] / 1e3 / n, n);
			}
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}
}
