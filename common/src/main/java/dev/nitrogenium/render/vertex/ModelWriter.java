package dev.nitrogenium.render.vertex;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.mixin.render.vertex.SpriteCoordinateExpanderAccessor;
import dev.nitrogenium.render.light.EntityCapture;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SpriteCoordinateExpander;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;
import java.nio.ByteOrder;

/**
 * Creatures, chests, signs, armour: a whole model goes into the vertex buffer in one go. The game climbs through the parts
 * of a model with a stack of matrices, a quaternion for every turn, and hands over each corner of each side number by
 * number. Here the matrices are plain numbers, a turn is worked out once for both of them, and boxes are written as a
 * whole ({@link Shape}). What ends up in the buffer is what the game would have written.
 */
public final class ModelWriter {
	private static final int DEEPEST = 24;
	/** For each level: three columns and the place of the pose, three columns of the normals. Render thread only. */
	private static final int LEVEL = 21;
	private static final float[] STACK = new float[(DEEPEST + 1) * LEVEL];
	private static final int[] NORMALS = new int[6];
	private static final boolean POSSIBLE = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN && alone();

	private static VertexRoom room;
	private static float u, du, v, dv;
	private static int abgr;
	private static long lights;
	private static boolean shadow;

	private ModelWriter() {
	}

	/** Other mods change how a part is drawn (moving hair, thick skins): then their code has to run for every part. */
	private static boolean alone() {
		try {
			for (Method m : ModelPart.class.getDeclaredMethods()) {
				for (Annotation a : m.getDeclaredAnnotations()) {
					if (!a.annotationType().getSimpleName().equals("MixinMerged")) continue;
					String mixin = String.valueOf(a.annotationType().getMethod("mixin").invoke(a));
					if (mixin.startsWith("dev.nitrogenium.")) continue;
					Nitrogenium.LOGGER.info("[Nitrogenium] Models are written by the game itself: {} changes how they are drawn", mixin);
					return false;
				}
			}
			return true;
		} catch (ReflectiveOperationException | LinkageError e) {
			return true;
		}
	}

	/** A model with all its parts. False if the game has to do it. */
	public static boolean write(ModelPart root, PoseStack poses, VertexConsumer out, int light, int overlay, int color) {
		if (!POSSIBLE || !RenderSystem.isOnRenderThread()) return false;
		u = v = 0f;
		du = dv = 1f;
		if (out instanceof SpriteCoordinateExpander inAtlas) {
			TextureAtlasSprite sprite = ((SpriteCoordinateExpanderAccessor) inAtlas).nitrogenium$sprite();
			u = sprite.getU0();
			du = sprite.getU1() - u;
			v = sprite.getV0();
			dv = sprite.getV1() - v;
			out = ((SpriteCoordinateExpanderAccessor) inAtlas).nitrogenium$delegate();
		}
		if (!(out instanceof VertexRoom r) || !r.nitrogenium$takes(DefaultVertexFormat.NEW_ENTITY) || !((PartHolder) (Object) root).nitrogenium$plain()) return false;
		PoseStack.Pose pose = poses.last();
		Matrix4f m = pose.pose();
		if (m.m03() != 0f || m.m13() != 0f || m.m23() != 0f || m.m33() != 1f) return false;
		float[] s = STACK;
		s[0] = m.m00();
		s[1] = m.m01();
		s[2] = m.m02();
		s[3] = m.m10();
		s[4] = m.m11();
		s[5] = m.m12();
		s[6] = m.m20();
		s[7] = m.m21();
		s[8] = m.m22();
		s[9] = m.m30();
		s[10] = m.m31();
		s[11] = m.m32();
		Matrix3f n = pose.normal();
		s[12] = n.m00();
		s[13] = n.m01();
		s[14] = n.m02();
		s[15] = n.m10();
		s[16] = n.m11();
		s[17] = n.m12();
		s[18] = n.m20();
		s[19] = n.m21();
		s[20] = n.m22();
		room = r;
		abgr = color & 0xFF00FF00 | (color & 0xFF0000) >>> 16 | (color & 0xFF) << 16;
		lights = overlay & 0xFFFFFFFFL | (long) light << 32;
		shadow = EntityCapture.capturing() && color >>> 24 == 255;
		float k = even(s);
		if (k > 0f) part((PartHolder) (Object) root, 0, k);
		else skewed((PartHolder) (Object) root, 0);
		room = null;
		return true;
	}

	/** If the normals are the columns of the pose, only shorter or longer: by how much. 0 if not (stretched models). */
	private static float even(float[] s) {
		float size = s[0] * s[0] + s[1] * s[1] + s[2] * s[2];
		if (!(size > 1e-12f)) return 0f;
		float k = (float) (1.0 / Math.sqrt(size));
		for (int i = 0; i < 9; i++) if (!(Math.abs(s[i] * k - s[i + 12]) < 1e-3f)) return 0f;
		return k;
	}

	/** One part and what hangs on it. {@code from}: where the pose of its parent is; {@code k}: what makes its columns one long. */
	private static void part(PartHolder part, int from, float k) {
		ModelPart p = (ModelPart) (Object) part;
		if (!p.visible) return;
		Shape[] shapes = part.nitrogenium$shapes();
		PartHolder[] children = part.nitrogenium$children();
		if (shapes.length == 0 && children.length == 0) return;
		float[] s = STACK;
		int to = from + LEVEL;
		float wide = p.xScale, high = p.yScale, deep = p.zScale;
		boolean scaled = wide != 1f || high != 1f || deep != 1f;
		if (scaled && (Math.abs(wide) != Math.abs(high) || Math.abs(high) != Math.abs(deep) || wide == 0f)) {
			for (int i = from; i < from + 9; i++) s[i + 12] = s[i] * k;
			skewed(part, from);
			return;
		}
		float a0 = s[from], a1 = s[from + 1], a2 = s[from + 2], b0 = s[from + 3], b1 = s[from + 4], b2 = s[from + 5], c0 = s[from + 6], c1 = s[from + 7], c2 = s[from + 8];
		float x = p.x * (1f / 16), y = p.y * (1f / 16), z = p.z * (1f / 16);
		float t0 = a0 * x + (b0 * y + (c0 * z + s[from + 9])), t1 = a1 * x + (b1 * y + (c1 * z + s[from + 10])), t2 = a2 * x + (b2 * y + (c2 * z + s[from + 11]));
		float angle = p.zRot;
		if (angle != 0f) {
			int q = quarter(angle);
			double r = angle - q * QUARTER, sin = sine(r), cos = cosine(r);
			if (q != 0) {
				double i = (q & 1) == 0 ? sin : cos, j = (q & 1) == 0 ? cos : -sin;
				sin = (q & 2) == 0 ? i : -i;
				cos = (q & 2) == 0 ? j : -j;
			}
			float sn = (float) sin, cs = (float) cos;
			float i0 = a0 * cs + b0 * sn, i1 = a1 * cs + b1 * sn, i2 = a2 * cs + b2 * sn;
			b0 = b0 * cs - a0 * sn;
			b1 = b1 * cs - a1 * sn;
			b2 = b2 * cs - a2 * sn;
			a0 = i0;
			a1 = i1;
			a2 = i2;
		}
		angle = p.yRot;
		if (angle != 0f) {
			int q = quarter(angle);
			double r = angle - q * QUARTER, sin = sine(r), cos = cosine(r);
			if (q != 0) {
				double i = (q & 1) == 0 ? sin : cos, j = (q & 1) == 0 ? cos : -sin;
				sin = (q & 2) == 0 ? i : -i;
				cos = (q & 2) == 0 ? j : -j;
			}
			float sn = (float) sin, cs = (float) cos;
			float i0 = a0 * cs - c0 * sn, i1 = a1 * cs - c1 * sn, i2 = a2 * cs - c2 * sn;
			c0 = c0 * cs + a0 * sn;
			c1 = c1 * cs + a1 * sn;
			c2 = c2 * cs + a2 * sn;
			a0 = i0;
			a1 = i1;
			a2 = i2;
		}
		angle = p.xRot;
		if (angle != 0f) {
			int q = quarter(angle);
			double r = angle - q * QUARTER, sin = sine(r), cos = cosine(r);
			if (q != 0) {
				double i = (q & 1) == 0 ? sin : cos, j = (q & 1) == 0 ? cos : -sin;
				sin = (q & 2) == 0 ? i : -i;
				cos = (q & 2) == 0 ? j : -j;
			}
			float sn = (float) sin, cs = (float) cos;
			float i0 = b0 * cs + c0 * sn, i1 = b1 * cs + c1 * sn, i2 = b2 * cs + c2 * sn;
			c0 = c0 * cs - b0 * sn;
			c1 = c1 * cs - b1 * sn;
			c2 = c2 * cs - b2 * sn;
			b0 = i0;
			b1 = i1;
			b2 = i2;
		}
		if (scaled) {
			a0 *= wide;
			a1 *= wide;
			a2 *= wide;
			b0 *= high;
			b1 *= high;
			b2 *= high;
			c0 *= deep;
			c1 *= deep;
			c2 *= deep;
			k /= Math.abs(wide);
		}
		if (shapes.length > 0 && !p.skipDraw) {
			int[] normals = NORMALS;
			float l = k * 127f;
			int n = Shape.pack(a0 * l, a1 * l, a2 * l);
			normals[5] = n;
			normals[4] = Shape.opposite(n);
			n = Shape.pack(b0 * l, b1 * l, b2 * l);
			normals[1] = n;
			normals[0] = Shape.opposite(n);
			n = Shape.pack(c0 * l, c1 * l, c2 * l);
			normals[3] = n;
			normals[2] = Shape.opposite(n);
			for (Shape shape : shapes) {
				long at = room.nitrogenium$room(shape.vertices, DefaultVertexFormat.NEW_ENTITY);
				if (at == 0L) return;
				shape.write(at, a0, a1, a2, b0, b1, b2, c0, c1, c2, t0, t1, t2, normals, abgr, lights, u, du, v, dv);
				if (shadow) EntityCapture.add(at, shape.vertices);
			}
		}
		if (children.length == 0) return;
		s[to] = a0;
		s[to + 1] = a1;
		s[to + 2] = a2;
		s[to + 3] = b0;
		s[to + 4] = b1;
		s[to + 5] = b2;
		s[to + 6] = c0;
		s[to + 7] = c1;
		s[to + 8] = c2;
		s[to + 9] = t0;
		s[to + 10] = t1;
		s[to + 11] = t2;
		for (PartHolder child : children) part(child, to, k);
	}

	/** The same for a stretched model: the normals have a matrix of their own. */
	private static void skewed(PartHolder part, int from) {
		ModelPart p = (ModelPart) (Object) part;
		if (!p.visible) return;
		Shape[] shapes = part.nitrogenium$shapes();
		PartHolder[] children = part.nitrogenium$children();
		if (shapes.length == 0 && children.length == 0) return;
		float[] s = STACK;
		int to = from + LEVEL;
		float a0 = s[from], a1 = s[from + 1], a2 = s[from + 2], b0 = s[from + 3], b1 = s[from + 4], b2 = s[from + 5], c0 = s[from + 6], c1 = s[from + 7], c2 = s[from + 8];
		float n0 = s[from + 12], n1 = s[from + 13], n2 = s[from + 14], o0 = s[from + 15], o1 = s[from + 16], o2 = s[from + 17], q0 = s[from + 18], q1 = s[from + 19], q2 = s[from + 20];
		float x = p.x / 16f, y = p.y / 16f, z = p.z / 16f;
		float t0 = a0 * x + (b0 * y + (c0 * z + s[from + 9])), t1 = a1 * x + (b1 * y + (c1 * z + s[from + 10])), t2 = a2 * x + (b2 * y + (c2 * z + s[from + 11]));
		float rx = p.xRot, ry = p.yRot, rz = p.zRot;
		if (rx != 0f || ry != 0f || rz != 0f) {
			// turned around x, then y, then z
			double sx = 0, cx = 1, sy = 0, cy = 1, sz = 0, cz = 1;
			if (rx != 0f) {
				sx = Math.sin(rx);
				cx = Math.cos(rx);
			}
			if (ry != 0f) {
				sy = Math.sin(ry);
				cy = Math.cos(ry);
			}
			if (rz != 0f) {
				sz = Math.sin(rz);
				cz = Math.cos(rz);
			}
			double sxsy = sx * sy, cxsy = cx * sy;
			float r00 = (float) (cz * cy), r01 = (float) (sz * cy), r02 = (float) -sy;
			float r10 = (float) (cz * sxsy - sz * cx), r11 = (float) (sz * sxsy + cz * cx), r12 = (float) (cy * sx);
			float r20 = (float) (cz * cxsy + sz * sx), r21 = (float) (sz * cxsy - cz * sx), r22 = (float) (cy * cx);
			float i0 = a0 * r00 + b0 * r01 + c0 * r02, i1 = a1 * r00 + b1 * r01 + c1 * r02, i2 = a2 * r00 + b2 * r01 + c2 * r02;
			float j0 = a0 * r10 + b0 * r11 + c0 * r12, j1 = a1 * r10 + b1 * r11 + c1 * r12, j2 = a2 * r10 + b2 * r11 + c2 * r12;
			c0 = a0 * r20 + b0 * r21 + c0 * r22;
			c1 = a1 * r20 + b1 * r21 + c1 * r22;
			c2 = a2 * r20 + b2 * r21 + c2 * r22;
			a0 = i0;
			a1 = i1;
			a2 = i2;
			b0 = j0;
			b1 = j1;
			b2 = j2;
			i0 = n0 * r00 + o0 * r01 + q0 * r02;
			i1 = n1 * r00 + o1 * r01 + q1 * r02;
			i2 = n2 * r00 + o2 * r01 + q2 * r02;
			j0 = n0 * r10 + o0 * r11 + q0 * r12;
			j1 = n1 * r10 + o1 * r11 + q1 * r12;
			j2 = n2 * r10 + o2 * r11 + q2 * r12;
			q0 = n0 * r20 + o0 * r21 + q0 * r22;
			q1 = n1 * r20 + o1 * r21 + q1 * r22;
			q2 = n2 * r20 + o2 * r21 + q2 * r22;
			n0 = i0;
			n1 = i1;
			n2 = i2;
			o0 = j0;
			o1 = j1;
			o2 = j2;
		}
		x = p.xScale;
		y = p.yScale;
		z = p.zScale;
		if (x != 1f || y != 1f || z != 1f) {
			a0 *= x;
			a1 *= x;
			a2 *= x;
			b0 *= y;
			b1 *= y;
			b2 *= y;
			c0 *= z;
			c1 *= z;
			c2 *= z;
			if (Math.abs(x) == Math.abs(y) && Math.abs(y) == Math.abs(z)) {
				x = Math.signum(x);
				y = Math.signum(y);
				z = Math.signum(z);
			} else {
				x = 1f / x;
				y = 1f / y;
				z = 1f / z;
			}
			n0 *= x;
			n1 *= x;
			n2 *= x;
			o0 *= y;
			o1 *= y;
			o2 *= y;
			q0 *= z;
			q1 *= z;
			q2 *= z;
		}
		if (shapes.length > 0 && !p.skipDraw) {
			int[] normals = NORMALS;
			float l = (float) (127.0 / Math.sqrt(n0 * n0 + (n1 * n1 + n2 * n2)));
			normals[5] = Shape.pack(n0 * l, n1 * l, n2 * l);
			l = (float) (127.0 / Math.sqrt(o0 * o0 + (o1 * o1 + o2 * o2)));
			normals[1] = Shape.pack(o0 * l, o1 * l, o2 * l);
			l = (float) (127.0 / Math.sqrt(q0 * q0 + (q1 * q1 + q2 * q2)));
			normals[3] = Shape.pack(q0 * l, q1 * l, q2 * l);
			normals[4] = Shape.opposite(normals[5]);
			normals[0] = Shape.opposite(normals[1]);
			normals[2] = Shape.opposite(normals[3]);
			for (Shape shape : shapes) {
				long at = room.nitrogenium$room(shape.vertices, DefaultVertexFormat.NEW_ENTITY);
				if (at == 0L) return;
				shape.write(at, a0, a1, a2, b0, b1, b2, c0, c1, c2, t0, t1, t2, normals, abgr, lights, u, du, v, dv);
				if (shadow) EntityCapture.add(at, shape.vertices);
			}
		}
		if (children.length == 0) return;
		s[to] = a0;
		s[to + 1] = a1;
		s[to + 2] = a2;
		s[to + 3] = b0;
		s[to + 4] = b1;
		s[to + 5] = b2;
		s[to + 6] = c0;
		s[to + 7] = c1;
		s[to + 8] = c2;
		s[to + 9] = t0;
		s[to + 10] = t1;
		s[to + 11] = t2;
		s[to + 12] = n0;
		s[to + 13] = n1;
		s[to + 14] = n2;
		s[to + 15] = o0;
		s[to + 16] = o1;
		s[to + 17] = o2;
		s[to + 18] = q0;
		s[to + 19] = q1;
		s[to + 20] = q2;
		for (PartHolder child : children) skewed(child, to);
	}

	// ---- sine and cosine, exact enough for a float ----

	private static final double QUARTER = Math.PI / 2;

	private static int quarter(float a) {
		return (int) (a * (2 / Math.PI) + (a < 0f ? -0.5 : 0.5));
	}

	/** Sine of an angle between -45 and 45 degrees. */
	private static double sine(double r) {
		double q = r * r;
		return r * (1 + q * (-1.0 / 6 + q * (1.0 / 120 + q * (-1.0 / 5040 + q * (1.0 / 362880)))));
	}

	private static double cosine(double r) {
		double q = r * r;
		return 1 + q * (-0.5 + q * (1.0 / 24 + q * (-1.0 / 720 + q * (1.0 / 40320 + q * (-1.0 / 3628800)))));
	}

	/** Deepest model that can be written; one part more than this and the game does it. */
	public static int deepest() {
		return DEEPEST;
	}
}
