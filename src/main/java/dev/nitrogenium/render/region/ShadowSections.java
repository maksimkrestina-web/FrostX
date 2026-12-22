package dev.nitrogenium.render.region;

import com.mojang.renderpearl.backend.opengl.GlBuffer;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.joml.Matrix4f;

/**
 * The section layers inside the light's view, with where their mesh lies in vanilla's shared buffers.
 * Collected anew for every shadow map: sections move between buffers when they are rebuilt. Not limited to
 * what the camera sees, a tree behind you casts its shadow in front of you. Render thread only.
 */
final class ShadowSections {
	/** Radius of the sphere around a section, plus overhanging model parts. */
	private static final float RADIUS = 14.5f;

	int count;
	int[] buffer = new int[256];
	int[] quads = new int[256];
	long[] offset = new long[256];
	float[] x = new float[256], y = new float[256], z = new float[256];
	int maxQuads;
	private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

	/** @param light maps positions relative to the origin into the light's clip space (orthographic) */
	void collect(Minecraft client, ChunkSectionLayer layer, Matrix4f light, int originX, int originY, int originZ, float distance) {
		count = 0;
		maxQuads = 0;
		SectionRenderDispatcher dispatcher = client.levelRenderer.sectionRenderDispatcher();
		ViewArea sections = client.levelRenderer.viewArea();
		if (dispatcher == null || sections == null || client.level == null) return;
		int reach = (int) Math.ceil(distance / 16f) + 1;
		// a low sun throws long shadows: casters are looked for further away along its direction
		int extra = Math.min(6, (int) Math.ceil(distance / 32f) + 1);
		int cx = SectionPos.blockToSectionCoord(originX), cz = SectionPos.blockToSectionCoord(originZ);
		int minY = client.level.getMinSectionY(), maxY = client.level.getMaxSectionY();
		float mx = 1f + RADIUS * length(light.m00(), light.m10(), light.m20());
		float my = 1f + RADIUS * length(light.m01(), light.m11(), light.m21());
		dispatcher.lock();
		try {
			for (int sx = cx - reach - extra; sx <= cx + reach + extra; sx++) {
				for (int sz = cz - reach - extra; sz <= cz + reach + extra; sz++) {
					for (int sy = minY; sy <= maxY; sy++) {
						float px = (sx << 4) - originX, py = (sy << 4) - originY, pz = (sz << 4) - originZ;
						float qx = px + 8f, qy = py + 8f, qz = pz + 8f;
						float lx = light.m00() * qx + light.m10() * qy + light.m20() * qz + light.m30();
						float ly = light.m01() * qx + light.m11() * qy + light.m21() * qz + light.m31();
						if (Math.abs(lx) > mx || Math.abs(ly) > my) continue;
						var section = sections.getRenderSectionAt(pos.set(sx << 4, sy << 4, sz << 4));
						if (section == null) continue;
						SectionMesh mesh = section.getSectionMesh();
						SectionMesh.SectionDraw draw = mesh.getSectionDraw(layer);
						if (draw == null || draw.indexCount() < 6) continue;
						BlockPos at = section.getRenderOrigin();
						if (at.getX() != sx << 4 || at.getZ() != sz << 4) continue; // outside the loaded area the grid wraps around
						var slice = dispatcher.getRenderSectionSlice(mesh, layer);
						if (slice == null || !(slice.vertexBuffer() instanceof GlBuffer gl) || gl.isClosed()) continue;
						add(gl.handle, draw.indexCount() / 6, slice.vertexBufferOffset(), px, py, pz);
					}
				}
			}
		} finally {
			dispatcher.unlock();
		}
	}

	private void add(int handle, int n, long at, float px, float py, float pz) {
		if (count == buffer.length) {
			int size = count * 2;
			buffer = Arrays.copyOf(buffer, size);
			quads = Arrays.copyOf(quads, size);
			offset = Arrays.copyOf(offset, size);
			x = Arrays.copyOf(x, size);
			y = Arrays.copyOf(y, size);
			z = Arrays.copyOf(z, size);
		}
		buffer[count] = handle;
		quads[count] = n;
		offset[count] = at;
		x[count] = px;
		y[count] = py;
		z[count] = pz;
		count++;
		if (n > maxQuads) maxQuads = n;
	}

	private static float length(float a, float b, float c) {
		return (float) Math.sqrt(a * a + b * b + c * c);
	}
}
