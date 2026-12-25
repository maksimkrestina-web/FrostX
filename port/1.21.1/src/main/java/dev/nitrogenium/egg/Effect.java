package dev.nitrogenium.egg;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.gfx.Buf;
import dev.nitrogenium.gfx.Paint;
import dev.nitrogenium.gfx.Pass;
import dev.nitrogenium.gfx.Pic;
import net.minecraft.client.Minecraft;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/** One effect at a time over the finished picture of the world, below the interface. Costs nothing while there is none. */
public final class Effect {
	/** Time stands still; the way up from the deep; a jerk of the picture; green light at the horizon. */
	public static final int STOP = 1, CURSE = 2, JERK = 3, FLASH = 4;
	private static final float[] LENGTH = {0, 4.6f, 3.2f, 0.45f, 3.5f};

	private static int kind;
	private static long began;
	private static boolean failed;
	private static Paint paint;
	private static Pic copy;
	private static Buf numbers;

	private Effect() {
	}

	/** False if there is one already. */
	public static boolean start(int what) {
		if (failed || kind != 0) return false;
		kind = what;
		began = System.nanoTime();
		return true;
	}

	public static boolean running() {
		return kind != 0;
	}

	/** The world is drawn, the interface is not. */
	public static void draw(Minecraft client) {
		if (kind == 0) return;
		float t = (System.nanoTime() - began) / 1e9f;
		if (t >= LENGTH[kind] || client.level == null) {
			kind = 0;
			free();
			return;
		}
		ByteBuffer b = MemoryUtil.memAlloc(32);
		try {
			Pic screen = Pic.screen();
			int w = screen.width(), h = screen.height();
			if (paint == null) paint = Paint.of("egg", Paint.Form.ALL, "far/finish", "egg/effect").numbers("Egg").pictures("Picture").flat().make();
			if (copy == null || copy.width() != w || copy.height() != h) {
				free();
				copy = Pic.color("egg", w, h, 1);
				numbers = Buf.numbers("egg", 32);
			}
			float pitch = client.gameRenderer.getMainCamera().getXRot(), fov = client.options.fov().get();
			float horizon = 0.5f + 0.5f * (float) (Math.tan(Math.toRadians(Math.max(-60, Math.min(60, pitch)))) / Math.tan(Math.toRadians(fov / 2)));
			b.putFloat(kind).putFloat(t).putFloat(LENGTH[kind]).putFloat((float) w / h).putFloat(horizon).putFloat(h).putFloat(0f).putFloat(0f).flip();
			numbers.write(b);
			copy.copyScreen();
			try (Pass p = Pass.into("egg", screen, false, null, false)) {
				p.paint(paint);
				p.numbers("Egg", numbers, 0, 32);
				p.picture("Picture", copy, Pass.Read.SOFT);
				p.all();
			}
		} catch (Throwable e) {
			failed = true;
			kind = 0;
			Nitrogenium.LOGGER.warn("[Nitrogenium] An effect is switched off", e);
		} finally {
			MemoryUtil.memFree(b);
		}
	}

	private static void free() {
		if (copy == null) return;
		copy.close();
		numbers.close();
		copy = null;
		numbers = null;
	}
}
