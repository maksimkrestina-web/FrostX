package dev.nitrogenium.render.vertex;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;

/** Smoke, flames, drops, splinters: the four corners of a particle go into the vertex buffer in one piece. */
public final class ParticleWriter {
	private static final boolean POSSIBLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

	private ParticleWriter() {
	}

	/**
	 * @param x     its middle, {@code size}: half the length of a side
	 * @param qx    how it is turned
	 * @param color alpha, red, green, blue
	 * @return false if the game has to do it
	 */
	public static boolean write(VertexConsumer out, float x, float y, float z, float qx, float qy, float qz, float qw, float size, float u0, float u1, float v0, float v1, int color, int light) {
		if (!POSSIBLE || !(out instanceof VertexRoom room)) return false;
		long p = room.nitrogenium$room(4, DefaultVertexFormat.PARTICLE);
		if (p == 0L) return false;
		float xx = qx * qx, yy = qy * qy, zz = qz * qz, ww = qw * qw, xy = qx * qy, xz = qx * qz, yz = qy * qz, xw = qx * qw, yw = qy * qw, zw = qz * qw, k = size / (xx + yy + zz + ww), t = 2f * k;
		// where its right and its upper edge are, seen from the middle
		float rx = (xx - yy - zz + ww) * k, ry = (xy + zw) * t, rz = (xz - yw) * t, ux = (xy - zw) * t, uy = (yy - xx - zz + ww) * k, uz = (yz + xw) * t;
		int abgr = color & 0xFF00FF00 | (color & 0xFF0000) >>> 16 | (color & 0xFF) << 16;
		corner(p, x + rx - ux, y + ry - uy, z + rz - uz, u1, v1, abgr, light);
		corner(p + 28, x + rx + ux, y + ry + uy, z + rz + uz, u1, v0, abgr, light);
		corner(p + 56, x - rx + ux, y - ry + uy, z - rz + uz, u0, v0, abgr, light);
		corner(p + 84, x - rx - ux, y - ry - uy, z - rz - uz, u0, v1, abgr, light);
		return true;
	}

	private static void corner(long p, float x, float y, float z, float u, float v, int abgr, int light) {
		MemoryUtil.memPutFloat(p, x);
		MemoryUtil.memPutFloat(p + 4, y);
		MemoryUtil.memPutFloat(p + 8, z);
		MemoryUtil.memPutFloat(p + 12, u);
		MemoryUtil.memPutFloat(p + 16, v);
		MemoryUtil.memPutInt(p + 20, abgr);
		MemoryUtil.memPutInt(p + 24, light);
	}
}
