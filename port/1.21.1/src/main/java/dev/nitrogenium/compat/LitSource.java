package dev.nitrogenium.compat;

import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import dev.nitrogenium.render.light.Lighting;
import java.io.IOException;
import java.io.Reader;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;

/** 1.21.1: the last step before a stage of a shader is compiled. The game puts its imports in, then we our light. */
public final class LitSource extends GlslPreprocessor {
	private final GlslPreprocessor game;
	private final boolean vertex;
	private final String name;
	private final ResourceProvider resources;
	private List<String> plain;
	private boolean changed;

	public LitSource(GlslPreprocessor game, boolean vertex, String name, ResourceProvider resources) {
		this.game = game;
		this.vertex = vertex;
		this.name = name;
		this.resources = resources;
	}

	@Override
	public List<String> process(String source) {
		plain = game.process(source);
		String own = String.join("", plain);
		ResourceLocation id = ResourceLocation.tryParse(name);
		if (id == null) return plain;
		String lit = Lighting.patch(id.getNamespace(), "core/" + id.getPath(), vertex, own, other(id));
		changed = !lit.equals(own);
		return changed ? List.of(lit) : plain;
	}

	/** The other stage decides too: both are changed or neither. Its imports do not matter for that. */
	private String other(ResourceLocation id) {
		ResourceLocation file = id.withPath("shaders/core/" + id.getPath() + (vertex ? ".fsh" : ".vsh"));
		try (Reader r = resources.openAsReader(file)) {
			return org.apache.commons.io.IOUtils.toString(r);
		} catch (IOException e) {
			return null; // unreadable, or a pair with two names: leave both untouched
		}
	}

	@Override
	public String applyImport(boolean relative, String path) {
		return game.applyImport(relative, path);
	}

	/** Whether our code is in it. */
	public boolean changed() {
		return changed;
	}

	/** Hands out the stage as the game has it, whatever it is asked to process. */
	public GlslPreprocessor plain() {
		return new GlslPreprocessor() {
			@Override
			public List<String> process(String source) {
				return plain;
			}

			@Override
			public String applyImport(boolean relative, String path) {
				return null;
			}
		};
	}
}
