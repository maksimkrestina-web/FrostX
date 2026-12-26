package dev.nitrogenium.gui.theme;

import com.mojang.blaze3d.platform.NativeImage;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.ReloadableTexture;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Brings painted pictures to the graphics chip and the game's own back. Render thread. */
public final class ThemeTextures {
	private static final String FOLDER = "textures/gui/";
	private static TextureAtlas atlas;
	private static Iterable<TextureAtlasSprite> sprites = List.of();
	/** What the painted ones looked like before. */
	private static final Map<SpriteContents, int[]> BEFORE = new IdentityHashMap<>();

	private ThemeTextures() {
	}

	/** An atlas has been put together and is about to go to the chip. */
	public static void atlas(TextureAtlas a, Iterable<TextureAtlasSprite> all) {
		if (!a.location().getPath().equals("textures/atlas/gui.png")) return;
		atlas = a;
		sprites = all;
		BEFORE.clear();
		Theme.read();
		dress();
	}

	private static void dress() {
		for (TextureAtlasSprite s : sprites) {
			SpriteContents c = s.contents();
			ResourceLocation id = c.name();
			NativeImage image = c.byMipLevel[0];
			if (!id.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE) || image == null || image.getWidth() != c.width() || image.getHeight() != c.height()) continue;
			int[] was = BEFORE.get(c), own = was != null ? was : read(image);
			int[] now = Theme.paint("sprites/" + id.getPath(), true, own, c.width(), c.height());
			if (now != null) {
				if (was == null) BEFORE.put(c, own);
				write(image, now);
			} else if (was != null) {
				write(image, was);
				BEFORE.remove(c);
			}
		}
	}

	/** A picture of its own has been read and is about to go to the chip. */
	public static void single(ResourceLocation id, NativeImage image) {
		String p = id.getPath();
		if (!Theme.on() || !p.startsWith(FOLDER) || !p.endsWith(".png")) return;
		int[] now = Theme.paint(p.substring(FOLDER.length(), p.length() - 4), id.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE), read(image), image.getWidth(), image.getHeight());
		if (now != null) write(image, now);
	}

	/** Another style, or none. */
	static void refresh() {
		Minecraft client = Minecraft.getInstance();
		if (atlas == null || client.getTextureManager() == null) return;
		try {
			dress();
			for (TextureAtlasSprite s : sprites) s.uploadFirstFrame(atlas.getTexture());
			List<ReloadableTexture> own = new ArrayList<>();
			for (Map.Entry<ResourceLocation, AbstractTexture> e : client.getTextureManager().byPath.entrySet()) {
				if (e.getValue() instanceof ReloadableTexture t && e.getKey().getPath().startsWith(FOLDER) && !e.getKey().getPath().startsWith(FOLDER + "title/")) own.add(t);
			}
			for (ReloadableTexture t : own) {
				try {
					t.apply(t.loadContents(client.getResourceManager()));
				} catch (IOException e) { // it is gone: it stays as it is
					Nitrogenium.LOGGER.debug("[Nitrogenium] {} cannot be read again", t.resourceId());
				}
			}
		} catch (RuntimeException e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] The interface keeps its old pictures", e);
		}
	}

	private static int[] read(NativeImage image) {
		int w = image.getWidth(), h = image.getHeight();
		int[] p = new int[w * h];
		for (int i = 0; i < p.length; i++) p[i] = Ui.get(image, i % w, i / w);
		return p;
	}

	private static void write(NativeImage image, int[] p) {
		int w = image.getWidth();
		for (int i = 0; i < p.length; i++) Ui.put(image, i % w, i / w, p[i]);
	}
}
