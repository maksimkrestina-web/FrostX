package dev.nitrogenium.render.still;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.Faults;
import dev.nitrogenium.cull.Hidden;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Chests, signs, beds, pots, heads that stand still. The game asks each of them in every frame what it looks like, turns its
 * model and writes all its vertices. Here this happens once; after that the finished vertices are only moved to where the
 * camera sees the block. What moves (a lid, a pot that was hit) is left to the game for as long as it moves. Render thread
 * only.
 */
public final class StillModels {
	/** Things made ready per frame: entering a room full of chests must not stop the picture. */
	private static final int PER_FRAME = 24;

	private static final Map<RenderType, Bucket> BUCKETS = new IdentityHashMap<>();
	private static final StillCollector COLLECTOR = new StillCollector();
	private static final CameraRenderState NO_CAMERA = new CameraRenderState();
	private static boolean failed;
	private static Vec3 camera = Vec3.ZERO;
	private static float partial;
	private static double limit;
	private static int budget, shown;

	private StillModels() {
	}

	static Bucket bucket(RenderType type) {
		return BUCKETS.computeIfAbsent(type, Bucket::new);
	}

	/** Chunks are built anew: textures and render types may be others. */
	public static void clear() {
		BUCKETS.clear();
	}

	/** Before the things of a frame are gone through. */
	public static void begin(Vec3 camera, float partial) {
		StillModels.camera = camera;
		StillModels.partial = partial;
		limit = NitrogeniumConfig.get().blockEntityDistance;
		budget = PER_FRAME;
		shown = 0;
		for (Bucket b : BUCKETS.values()) if (b.size > 0) b.clear();
	}

	/**
	 * Puts a thing into the picture if it stands still. False if the game has to draw it.
	 *
	 * @param made where finished things of its chunk are kept, {@code i}: its place there
	 */
	public static boolean show(BlockEntity be, Still[] made, int i) {
		Still s = made[i];
		if (s == Still.NEVER || failed) return false;
		if (s != null && !Stillness.unchanged(be, s, partial)) made[i] = s = null;
		if (s == null) {
			if (budget <= 0 || !Stillness.resting(be, partial)) return false;
			budget--;
			made[i] = s = make(be);
			if (s == Still.NEVER || !Stillness.unchanged(be, s, partial)) return false;
		}
		BlockPos pos = be.getBlockPos();
		double x = pos.getX() - camera.x, y = pos.getY() - camera.y, z = pos.getZ() - camera.z, far = Math.min(s.far, limit);
		shown++;
		if ((x + 0.5) * (x + 0.5) + (y + 0.5) * (y + 0.5) + (z + 0.5) * (z + 0.5) >= far * far) return true;
		if (Hidden.hides(be)) return true;
		for (Still.Part p : s.parts) p.into.add(p, (float) x, (float) y, (float) z);
		return true;
	}

	private static <T extends BlockEntity, S extends BlockEntityRenderState> Still make(T be) {
		BlockEntityRenderer<T, S> renderer = Minecraft.getInstance().getBlockEntityRenderDispatcher().getRenderer(be);
		if (renderer == null || !be.hasLevel() || !be.getType().isValid(be.getBlockState()) || !Stillness.known(be, renderer)) return Still.NEVER;
		COLLECTOR.begin();
		try {
			S state = renderer.createRenderState();
			renderer.extractRenderState(be, state, partial, camera, null);
			renderer.submit(state, new PoseStack(), COLLECTOR, NO_CAMERA);
			Still s = COLLECTOR.finish();
			if (s == Still.NEVER) return s;
			s.far = renderer.getViewDistance();
			Stillness.note(be, s);
			return s;
		} catch (Throwable t) {
			failed = true;
			Faults.report("still_models");
			Nitrogenium.LOGGER.warn("[Nitrogenium] Chests and signs are drawn by the game itself now", t);
			return Still.NEVER;
		}
	}

	/** Hands everything that was shown to the game's renderer. */
	public static void submit(SubmitNodeCollector to) {
		PoseStack pose = null;
		for (Bucket b : BUCKETS.values()) {
			if (b.size == 0) continue;
			if (pose == null) pose = new PoseStack();
			to.submitCustomGeometry(pose, b.type, b);
		}
	}

	/** Things that stood still in the last frame (diagnostics). */
	public static int shown() {
		return shown;
	}
}
