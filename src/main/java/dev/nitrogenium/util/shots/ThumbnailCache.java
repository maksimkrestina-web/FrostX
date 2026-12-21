package dev.nitrogenium.util.shots;

import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.util.IoExecutor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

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
 * Screenshot thumbnails for the gallery screen. A missing thumbnail is decoded and scaled down on
 * {@link IoExecutor} (PNG decoding never runs on the render thread), handed back through a queue,
 * and turned into a texture on the render thread in {@link #pump}. At most {@link #MAX} textures
 * are kept, least recently drawn first out; {@link #clear} frees all of them. Render thread only,
 * apart from the decoding task.
 */
public final class ThumbnailCache {
	public static final int MAX = 48;
	/** Longest side of a thumbnail in pixels. */
	public static final int SIZE = 192;

	public record Thumb(Identifier id, int width, int height) {
	}

	private record Decoded(String key, NativeImage image, boolean failed) {
	}

	private static final LinkedHashMap<String, Thumb> CACHE = new LinkedHashMap<>(64, 0.75f, true);
	private static final Set<String> PENDING = new HashSet<>();
	private static final Set<String> FAILED = new HashSet<>();
	private static final ConcurrentLinkedQueue<Decoded> DONE = new ConcurrentLinkedQueue<>();
	private static int serial;

	private ThumbnailCache() {
	}

	static String key(Path file, long modified) {
		return file.toAbsolutePath() + "|" + modified;
	}

	/** The thumbnail if ready; otherwise starts decoding it and returns null. */
	public static Thumb get(Path file, long modified) {
		String key = key(file, modified);
		Thumb t = CACHE.get(key);
		if (t != null || PENDING.contains(key) || FAILED.contains(key)) return t;
		PENDING.add(key);
		IoExecutor.submit(() -> DONE.add(decode(key, file)));
		return null;
	}

	public static boolean failed(Path file, long modified) {
		return FAILED.contains(key(file, modified));
	}

	private static Decoded decode(String key, Path file) {
		try (InputStream in = Files.newInputStream(file); NativeImage full = NativeImage.read(in)) {
			int w = full.getWidth(), h = full.getHeight();
			float k = Math.min(1f, SIZE / (float) Math.max(w, h));
			int tw = Math.max(1, Math.round(w * k)), th = Math.max(1, Math.round(h * k));
			NativeImage small = new NativeImage(tw, th, false);
			full.resizeSubRectTo(0, 0, w, h, small);
			return new Decoded(key, small, false);
		} catch (Throwable t) {
			return new Decoded(key, null, true);
		}
	}

	/** Render thread, once per frame of the gallery: turns decoded images into textures. */
	public static void pump(MinecraftClient client, int maxPerFrame) {
		for (int i = 0; i < maxPerFrame; i++) {
			Decoded d = DONE.poll();
			if (d == null) return;
			PENDING.remove(d.key());
			if (d.failed() || d.image() == null) {
				FAILED.add(d.key());
				continue;
			}
			try {
				Identifier id = Identifier.of(Nitrogenium.MOD_ID, "shot/" + (serial++));
				NativeImage img = d.image();
				Thumb thumb = new Thumb(id, img.getWidth(), img.getHeight());
				client.getTextureManager().registerTexture(id, new NativeImageBackedTexture(() -> "nitrogenium screenshot thumbnail", img));
				CACHE.put(d.key(), thumb);
			} catch (Throwable t) {
				d.image().close();
				FAILED.add(d.key());
				continue;
			}
			evict(client);
		}
	}

	private static void evict(MinecraftClient client) {
		Iterator<Map.Entry<String, Thumb>> it = CACHE.entrySet().iterator();
		while (CACHE.size() > MAX && it.hasNext()) {
			Thumb t = it.next().getValue();
			it.remove();
			client.getTextureManager().destroyTexture(t.id());
		}
	}

	/** Forgets one file (deleted). */
	public static void forget(MinecraftClient client, Path file, long modified) {
		String key = key(file, modified);
		Thumb t = CACHE.remove(key);
		if (t != null) client.getTextureManager().destroyTexture(t.id());
		FAILED.remove(key);
	}

	/** Frees every thumbnail texture (gallery closed for good, resource reload). */
	public static void clear(MinecraftClient client) {
		for (Thumb t : CACHE.values()) client.getTextureManager().destroyTexture(t.id());
		CACHE.clear();
		FAILED.clear();
		// images still being decoded are freed when they arrive
		Decoded d;
		while ((d = DONE.poll()) != null) {
			PENDING.remove(d.key());
			if (d.image() != null) d.image().close();
		}
	}
}
