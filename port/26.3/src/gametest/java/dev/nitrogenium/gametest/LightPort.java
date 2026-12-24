package dev.nitrogenium.gametest;

import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import com.mojang.blaze3d.vertex.QuadInstance;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.util.ARGB;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import org.joml.Quaternionf;

/** What the mod writes into vertex buffers against what the game writes, for every model there is. */
public class LightPort implements FabricClientGameTest {
	/** Hands everything on: the mod does not know it, so the game's own code runs. */
	private record Plain(BufferBuilder to) implements VertexConsumer {
		@Override
		public VertexConsumer addVertex(float x, float y, float z) {
			to.addVertex(x, y, z);
			return this;
		}

		@Override
		public VertexConsumer setColor(int r, int g, int b, int a) {
			to.setColor(r, g, b, a);
			return this;
		}

		@Override
		public VertexConsumer setColor(int c) {
			to.setColor(c);
			return this;
		}

		@Override
		public VertexConsumer setUv(float u, float v) {
			to.setUv(u, v);
			return this;
		}

		@Override
		public VertexConsumer setUv1(int u, int v) {
			to.setUv1(u, v);
			return this;
		}

		@Override
		public VertexConsumer setUv2(int u, int v) {
			to.setUv2(u, v);
			return this;
		}

		@Override
		public VertexConsumer setNormal(float x, float y, float z) {
			to.setNormal(x, y, z);
			return this;
		}

		@Override
		public VertexConsumer setUv3(float u, float v) {
			to.setUv3(u, v);
			return this;
		}

		@Override
		public VertexConsumer setLineWidth(float w) {
			to.setLineWidth(w);
			return this;
		}

		@Override
		public void addVertex(float x, float y, float z, int c, float u, float v, int o, int l, float nx, float ny, float nz) {
			to.addVertex(x, y, z, c, u, v, o, l, nx, ny, nz);
		}
	}

	private static void say(String s, Object... a) {
		System.out.println("[Light] " + String.format(Locale.ROOT, s, a));
	}

	private static BufferBuilder begin(ByteBufferBuilder memory) {
		return new BufferBuilder(memory, PrimitiveTopology.QUADS, DefaultVertexFormat.ENTITY);
	}

	private static void pose(ModelPart part, Random r, int depth) {
		if (r.nextInt(3) > 0) part.setRotation(r.nextFloat() * 6f - 3f, r.nextFloat() * 6f - 3f, r.nextFloat() * 6f - 3f);
		if (r.nextInt(4) == 0) part.xScale = part.yScale = part.zScale = 0.5f + r.nextFloat();
		if (r.nextInt(9) == 0) part.xScale = 1.7f;
	}

	private int vertices, wrong;
	private double worst;

	private void compare(String what, MeshData a, MeshData b) {
		if (a == null && b == null) return;
		if (a == null || b == null || a.drawState().vertexCount() != b.drawState().vertexCount()) {
			wrong++;
			say("%s: %s against %s vertices", what, a == null ? 0 : a.drawState().vertexCount(), b == null ? 0 : b.drawState().vertexCount());
			return;
		}
		ByteBuffer x = a.vertexBuffer(), y = b.vertexBuffer();
		int n = a.drawState().vertexCount();
		boolean bad = false;
		for (int i = 0; i < n; i++) {
			int p = i * 36;
			for (int k = 0; k < 36; k += 4) {
				boolean f = k < 12 || k == 16 || k == 20;
				if (f) {
					double d = Math.abs(x.getFloat(p + k) - y.getFloat(p + k));
					worst = Math.max(worst, d);
					bad |= d > 1e-4;
				} else if (k == 32) {
					for (int q = 0; q < 3; q++) bad |= Math.abs(x.get(p + 32 + q) - y.get(p + 32 + q)) > 0;
				} else {
					bad |= x.getInt(p + k) != y.getInt(p + k);
				}
			}
			if (bad) {
				wrong++;
				StringBuilder s = new StringBuilder();
				for (ByteBuffer z : new ByteBuffer[]{x, y}) {
					s.append(String.format(Locale.ROOT, " | %f %f %f %08x %f %f %08x %08x %06x", z.getFloat(p), z.getFloat(p + 4), z.getFloat(p + 8), z.getInt(p + 12), z.getFloat(p + 16), z.getFloat(p + 20), z.getInt(p + 24),
							z.getInt(p + 28), z.getInt(p + 32) & 0xFFFFFF));
				}
				if (wrong < 12) say("%s: vertex %d of %d%s", what, i, n, s);
				break;
			}
		}
		vertices += n;
	}

	private void test(Minecraft client) {
		Random r = new Random(5);
		List<ModelPart> parts = new ArrayList<>();
		List<String> names = new ArrayList<>();
		for (ModelLayerLocation l : ModelLayers.getKnownLocations().toList()) {
			try {
				parts.add(client.getEntityModels().bakeLayer(l));
				names.add(l.toString());
			} catch (IllegalArgumentException e) {
				say("no model for %s", l);
			}
		}
		try (ByteBufferBuilder one = new ByteBufferBuilder(1 << 20); ByteBufferBuilder two = new ByteBufferBuilder(1 << 20)) {
			for (int round = 0; round < 3; round++) {
				for (int i = 0; i < parts.size(); i++) {
					ModelPart root = parts.get(i);
					for (ModelPart p : root.getAllParts()) pose(p, r, 0);
					PoseStack stack = new PoseStack();
					stack.translate(r.nextFloat() * 60 - 30, r.nextFloat() * 60 - 30, r.nextFloat() * 60 - 30);
					stack.rotate(new Quaternionf().rotationZYX(r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6));
					if (round == 1) stack.scale(-1f, -1f, 1f);
					if (round == 2) stack.scale(0.4f, 1.3f, 2f);
					int light = r.nextInt(16) << 4 | r.nextInt(16) << 20, overlay = r.nextInt(16) | r.nextInt(16) << 16, color = r.nextInt();
					BufferBuilder a = begin(one), b = begin(two);
					root.render(stack, a, light, overlay, color);
					root.render(stack, new Plain(b), light, overlay, color);
					try (MeshData x = a.build(); MeshData y = b.build()) {
						compare(names.get(i), x, y);
					}
				}
			}
			say("models: %d layers, %d vertices, %d wrong, positions differ by at most %.2e", parts.size(), vertices, wrong, worst);
			vertices = wrong = 0;
			worst = 0;
			List<BakedQuad> quads = new ArrayList<>();
			/*QUADS*/
			RandomSource random = RandomSource.create(3);
			for (var block : BuiltInRegistries.BLOCK) {
				var model = client.getModelManager().getBlockStateModelSet().get(block.defaultBlockState());
				List<BlockStateModelPart> pieces = new ArrayList<>();
				model.collectParts(random, pieces);
				for (var part : pieces) {
					for (Direction d : Direction.values()) quads.addAll(part.getQuads(d));
					quads.addAll(part.getQuads(null));
				}
			}
			/*END*/
			for (BakedQuad q : quads) {
				PoseStack stack = new PoseStack();
				stack.translate(r.nextFloat() * 60 - 30, r.nextFloat() * 60 - 30, r.nextFloat() * 60 - 30);
				stack.rotate(new Quaternionf().rotationZYX(r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6));
				if (r.nextBoolean()) stack.scale(0.4f, 1.3f, 2f);
				int light = r.nextInt(16) << 4 | r.nextInt(16) << 20, overlay = r.nextInt(16) | r.nextInt(16) << 16;
				float cr = r.nextInt(256) / 255f, cg = r.nextInt(256) / 255f, cb = r.nextInt(256) / 255f, ca = r.nextInt(256) / 255f;
				BufferBuilder a = begin(one), b = begin(two);
				put(a, stack.last(), q, cr, cg, cb, ca, light, overlay);
				put(new Plain(b), stack.last(), q, cr, cg, cb, ca, light, overlay);
				try (MeshData x = a.build(); MeshData y = b.build()) {
					compare("quad", x, y);
				}
			}
			say("sides of blocks: %d, %d vertices, %d wrong, positions differ by at most %.2e", quads.size(), vertices, wrong, worst);
			// how long it takes
			for (int k = 0; k < 6; k++) {
				double[] ns = new double[4];
				int n = 0;
				for (int way = 0; way < 2; way++) {
					long t = System.nanoTime();
					int count = 0;
					for (int rep = 0; rep < 40; rep++) {
						BufferBuilder a = begin(one);
						VertexConsumer to = way == 0 ? a : new Plain(a);
						PoseStack stack = new PoseStack();
						for (int i = 0; i < parts.size(); i++) parts.get(i).render(stack, to, 0xF000F0, 0xA0000, -1);
						try (MeshData m = a.build()) {
							count += m.drawState().vertexCount();
						}
					}
					ns[way] = (System.nanoTime() - t) / (double) count;
					t = System.nanoTime();
					count = 0;
					for (int rep = 0; rep < 20; rep++) {
						BufferBuilder a = begin(one);
						VertexConsumer to = way == 0 ? a : new Plain(a);
						PoseStack stack = new PoseStack();
						for (BakedQuad q : quads) put(to, stack.last(), q, 1f, 1f, 1f, 1f, 0xF000F0, 0xA0000);
						try (MeshData m = a.build()) {
							count += m.drawState().vertexCount();
						}
					}
					ns[2 + way] = (System.nanoTime() - t) / (double) count;
				}
				say("per vertex: models %.2f ns, the game %.2f; sides %.2f ns, the game %.2f", ns[0], ns[1], ns[2], ns[3]);
			}
		}
	}

	private static void put(VertexConsumer to, PoseStack.Pose pose, BakedQuad q, float r, float g, float b, float a, int light, int overlay) {
		QuadInstance in = new QuadInstance();
		in.setColor(ARGB.colorFromFloat(a, r, g, b));
		in.setLightCoords(light);
		in.setOverlayCoords(overlay);
		to.putBakedQuad(pose, q, in);
	}

	@Override
	public void runTest(ClientGameTestContext c) {
		c.runOnClient(this::test);
		say("end");
	}
}
