package dev.nitrogenium.render.vertex;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.nitrogenium.anim.Animations;
import dev.nitrogenium.render.light.EntityCapture;
import net.minecraft.client.model.geom.builders.UVPair;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.util.ARGB;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteOrder;

/** Items and blocks held, dropped, framed or carried: a side of the model goes into the vertex buffer in one piece. */
public final class QuadWriter {
	private static final boolean POSSIBLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;

	private QuadWriter() {
	}

	/** One side with one light and one colour. False if the game has to do it. */
	public static boolean write(VertexRoom room, PoseStack.Pose pose, BakedQuad quad, float r, float g, float b, float a, int light, int overlay) {
		if (!POSSIBLE) return false;
		long p = room.nitrogenium$room(4, DefaultVertexFormat.NEW_ENTITY);
		if (p == 0L) return false;
		Matrix4f m = pose.pose();
		Vector3f n = pose.transformNormal(quad.direction().getUnitVec3f(), new Vector3f());
		int normal = Shape.pack(n.x * 127f, n.y * 127f, n.z * 127f), argb = ARGB.colorFromFloat(a, r, g, b), abgr = argb & 0xFF00FF00 | (argb & 0xFF0000) >>> 16 | (argb & 0xFF) << 16;
		long lights = overlay & 0xFFFFFFFFL | (long) LightTexture.lightCoordsWithEmission(light, quad.lightEmission()) << 32;
		float m00 = m.m00(), m01 = m.m01(), m02 = m.m02(), m10 = m.m10(), m11 = m.m11(), m12 = m.m12(), m20 = m.m20(), m21 = m.m21(), m22 = m.m22(), m30 = m.m30(), m31 = m.m31(), m32 = m.m32();
		Animations.used(quad.sprite());
		long first = p;
		for (int i = 0; i < 4; i++, p += Shape.VERTEX) {
			Vector3fc at = quad.position(i);
			long uv = quad.packedUV(i);
			float x = at.x(), y = at.y(), z = at.z();
			MemoryUtil.memPutFloat(p, m00 * x + (m10 * y + (m20 * z + m30)));
			MemoryUtil.memPutFloat(p + 4, m01 * x + (m11 * y + (m21 * z + m31)));
			MemoryUtil.memPutFloat(p + 8, m02 * x + (m12 * y + (m22 * z + m32)));
			MemoryUtil.memPutInt(p + 12, abgr);
			MemoryUtil.memPutFloat(p + 16, UVPair.unpackU(uv));
			MemoryUtil.memPutFloat(p + 20, UVPair.unpackV(uv));
			MemoryUtil.memPutLong(p + 24, lights);
			MemoryUtil.memPutInt(p + 32, normal);
		}
		if (argb >>> 24 == 255 && EntityCapture.capturing()) EntityCapture.add(first, 4);
		return true;
	}
}
