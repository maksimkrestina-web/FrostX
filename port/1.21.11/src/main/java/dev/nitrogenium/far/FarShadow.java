package dev.nitrogenium.far;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.opengl.GlBuffer;
import com.mojang.blaze3d.opengl.GlTexture;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.render.post.GlProgram;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * The land behind the game's chunks in the shadow maps: without it shadows would end where the chunks do. Raw GL like the maps
 * themselves, between the states the caller saves and restores.
 */
public final class FarShadow {
	private static final List<Nodes.Node> FIELDS = new ArrayList<>();
	private static final int[] PARTS = new int[12];
	private static final float[] CORNER = new float[4];
	private static int vao;

	private FarShadow() {
	}

	public static boolean wanted() {
		return FarWorld.on() && NitrogeniumConfig.get().farShadows;
	}

	/**
	 * @param atlas   the texture of the blocks
	 * @param clip    turns places relative to (x, y, z) into the map
	 * @param half    half the width of the map in blocks
	 * @param indices binds the indices of so many quads
	 * @return draw calls
	 */
	public static int cast(GlProgram program, int atlas, float[] clip, double x, double y, double z, float half, float lightX, float lightY, float lightZ, IntConsumer indices) {
		FIELDS.clear();
		FarWorld.around(x, z, half * 1.5f + 32f, FIELDS);
		if (FIELDS.isEmpty()) return 0;
		if (vao == 0) vao = GL30.glGenVertexArrays();
		int calls = 0, most = 0;
		for (Nodes.Node n : FIELDS) most = Math.max(most, Math.max(n.solidCount, Math.max(n.thinCount, n.modelCount)));
		GL20.glUseProgram(program.id);
		program.set("LightMat", clip);
		program.set("Atlas", 0);
		GL30.glBindVertexArray(vao);
		indices.accept(most);
		GL20.glEnableVertexAttribArray(0);
		GL20.glEnableVertexAttribArray(1);
		boolean things = !Far.android() && NitrogeniumConfig.get().farPlants != NitrogeniumConfig.FarPlants.OFF && Pictures.view() != null, pictures = Pictures.view() != null;
		GL13.glActiveTexture(GL13.GL_TEXTURE0);
		if (pictures) GL11.glBindTexture(GL11.GL_TEXTURE_2D, ((GlTexture) Pictures.view().texture()).glId());
		program.set("Real", 0);
		for (Nodes.Node n : FIELDS) {
			double s = Field.N << n.level;
			float x0 = (float) (n.x * s - x), z0 = (float) (n.z * s - z);
			if (!inside(clip, x0, (float) (n.low - y), z0, (float) s, n.high + 1 - n.low)) continue;
			program.set("Corner", x0, (float) -y, z0, 1 << n.level);
			if (n.solidCount > 0) {
				attributes(n.solid);
				program.set("Holes", 0);
				int ranges = Nodes.facing(n, x + lightX * 1e6, y + lightY * 1e6, z + lightZ * 1e6, PARTS);
				for (int r = 0; r < ranges; r += 2, calls++) draw(PARTS[r], PARTS[r + 1] - PARTS[r]);
			}
			if (n.thinCount > 0 && (things || pictures && (n.made & Shell.FINE) != 0)) {
				attributes(n.thin);
				program.set("Holes", 1);
				draw(0, n.thinCount);
				calls++;
			}
		}
		// what comes with its real model: stairs always, plants where they are wanted
		boolean any = false;
		for (Nodes.Node n : FIELDS) {
			int from = things ? 0 : n.modelPlants;
			if (n.modelCount <= from) continue;
			double s = Field.N << n.level;
			float x0 = (float) (n.x * s - x), z0 = (float) (n.z * s - z);
			if (!inside(clip, x0, (float) (n.low - y), z0, (float) s, n.high + 1 - n.low)) continue;
			if (!any) {
				any = true;
				GL11.glBindTexture(GL11.GL_TEXTURE_2D, atlas);
				program.set("Real", 1);
				GL20.glEnableVertexAttribArray(2);
			}
			program.set("Corner", x0, (float) -y, z0, 1);
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, ((GlBuffer) n.model).handle);
			GL20.glVertexAttribPointer(2, 2, GL11.GL_FLOAT, false, 20, 0L);
			GL30.glVertexAttribIPointer(0, 2, GL11.GL_SHORT, 20, 8L);
			GL30.glVertexAttribIPointer(1, 2, GL11.GL_SHORT, 20, 12L);
			draw(from, n.modelCount - from);
			calls++;
		}
		if (any) GL20.glDisableVertexAttribArray(2);
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
		return calls;
	}

	private static void draw(int from, int quads) {
		GL11.glDrawElements(GL11.GL_TRIANGLES, quads * 6, GL11.GL_UNSIGNED_INT, from * 24L);
	}

	private static void attributes(GpuBuffer b) {
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, ((GlBuffer) b).handle);
		GL30.glVertexAttribIPointer(0, 2, GL11.GL_SHORT, 12, 0L);
		GL30.glVertexAttribIPointer(1, 2, GL11.GL_SHORT, 12, 4L);
	}

	/** Whether a box can throw a shadow into the map, sideways of the light. */
	private static boolean inside(float[] m, float x, float y, float z, float side, float high) {
		for (int axis = 0; axis < 2; axis++) {
			float a = m[axis] * side, b = m[4 + axis] * high, c = m[8 + axis] * side, at = m[axis] * x + m[4 + axis] * y + m[8 + axis] * z + m[12 + axis];
			float low = at + Math.min(a, 0f) + Math.min(b, 0f) + Math.min(c, 0f), top = at + Math.max(a, 0f) + Math.max(b, 0f) + Math.max(c, 0f);
			if (low > 1f || top < -1f) return false;
		}
		return true;
	}
}
