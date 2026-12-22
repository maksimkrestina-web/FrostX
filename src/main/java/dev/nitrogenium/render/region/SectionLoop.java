package dev.nitrogenium.render.region;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;

/**
 * The visible sections as the game's draw loop sees them: only those with something left to draw the game's
 * way. The others, almost all, are noted for the region renderer while the loop looks for its next section, so
 * they cost a few field reads instead of a trip through the loop for every layer. Nothing happens before the
 * loop asks for its first section (on some versions finished meshes are uploaded just before that).
 */
public final class SectionLoop implements ObjectListIterator<SectionRenderDispatcher.RenderSection> {
	private final ObjectArrayList<SectionRenderDispatcher.RenderSection> sections;
	private final net.minecraft.client.renderer.RenderType layer;
	private final int index;
	private int cursor;
	private SectionRenderDispatcher.RenderSection next;

	public SectionLoop(ObjectArrayList<SectionRenderDispatcher.RenderSection> sections, net.minecraft.client.renderer.RenderType layer, int index) {
		this.sections = sections;
		this.layer = layer;
		this.index = index;
	}

	@Override
	public boolean hasNext() {
		while (next == null && cursor < sections.size()) {
			SectionRenderDispatcher.RenderSection s = sections.get(cursor++);
			if (RegionRenderer.visit(s, layer, index)) next = s;
		}
		return next != null;
	}

	@Override
	public SectionRenderDispatcher.RenderSection next() {
		if (!hasNext()) throw new java.util.NoSuchElementException();
		SectionRenderDispatcher.RenderSection s = next;
		next = null;
		return s;
	}

	@Override
	public int nextIndex() {
		return cursor;
	}

	@Override
	public boolean hasPrevious() {
		return false;
	}

	@Override
	public SectionRenderDispatcher.RenderSection previous() {
		throw new java.util.NoSuchElementException();
	}

	@Override
	public int previousIndex() {
		return -1;
	}
}
