package dev.nitrogenium.util.shots;

import com.mojang.blaze3d.platform.NativeImage;
import dev.nitrogenium.util.IoExecutor;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Screenshots as small pictures and one or two large ones: read and shrunk on the thread for files, brought to the graphics chip a
 * few in each frame. Of those not looked at for the longest time the memory is given back. Render thread.
 */
public final class Thumbs {
	public static final int SMALL = 224, LARGE = 1600;
	private static final int MOST = 48, MOST_LARGE = 3;

	public record Thumb(ResourceLocation id, int width, int height) {
	}

	/** @param image null: it cannot be read */
	private record Read(String key, NativeImage image) {
	}

	private static final LinkedHashMap<String, Thumb> THERE = new LinkedHashMap<>(64, 0.75f, true);
	private static final Set<String> COMING = new HashSet<>(), BROKEN = new HashSet<>();
	private static final ConcurrentLinkedQueue<Read> READ = new ConcurrentLinkedQueue<>();
	private static int serial;

	private Thumbs() {
	}

	private static String key(Path file, long time, int size) {
		return size + "|" + time + "|" + file.toAbsolutePath();
	}

	/** Null if it is not there yet; then it is on its way. */
	public static Thumb get(Path file, long time, int size) {
		String key = key(file, time, size);
		Thumb t = THERE.get(key);
		if (t != null || BROKEN.contains(key) || !COMING.add(key)) return t;
		IoExecutor.submit(() -> READ.add(read(key, file, size)));
		return null;
	}

	public static boolean broken(Path file, long time, int size) {
		return BROKEN.contains(key(file, time, size));
	}

	private static Read read(String key, Path file, int size) {
		try (InputStream in = Files.newInputStream(file); NativeImage whole = NativeImage.read(in)) {
			int w = whole.getWidth(), h = whole.getHeight();
			float k = Math.min(1f, size / (float) Math.max(w, h));
			NativeImage small = new NativeImage(Math.max(1, Math.round(w * k)), Math.max(1, Math.round(h * k)), false);
			whole.resizeSubRectTo(0, 0, w, h, small);
			return new Read(key, small);
		} catch (IOException | RuntimeException | OutOfMemoryError e) {
			return new Read(key, null);
		}
	}

	/** Takes over what has been read, at most so many. */
	public static void pump(Minecraft client, int most) {
		Read r;
		for (int i = 0; i < most && (r = READ.poll()) != null; i++) {
			COMING.remove(r.key);
			if (r.image == null) {
				BROKEN.add(r.key);
				continue;
			}
			ResourceLocation id = Ui.id("shot/" + serial++);
			DynamicTexture picture = Ui.texture("screenshot", r.image);
			client.getTextureManager().register(id, picture);
			THERE.put(r.key, new Thumb(id, r.image.getWidth(), r.image.getHeight()));
			trim(client);
		}
	}

	private static void trim(Minecraft client) {
		int large = 0;
		for (String k : THERE.keySet()) if (k.startsWith(LARGE + "|")) large++;
		for (Iterator<Map.Entry<String, Thumb>> i = THERE.entrySet().iterator(); i.hasNext() && (THERE.size() > MOST || large > MOST_LARGE); ) {
			Map.Entry<String, Thumb> e = i.next();
			boolean big = e.getKey().startsWith(LARGE + "|");
			if (!big && THERE.size() <= MOST) continue;
			if (big) large--;
			i.remove();
			client.getTextureManager().release(e.getValue().id);
		}
	}

	/** The file is gone. */
	public static void forget(Minecraft client, Path file, long time) {
		for (int size : new int[]{SMALL, LARGE}) {
			String key = key(file, time, size);
			Thumb t = THERE.remove(key);
			if (t != null) client.getTextureManager().release(t.id);
			BROKEN.remove(key);
		}
	}
}
