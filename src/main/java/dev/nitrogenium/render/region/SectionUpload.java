package dev.nitrogenium.render.region;

import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;

/** Implemented by mixin on vanilla's render section: the private steps after a mesh reached the GPU. */
public interface SectionUpload {
	/** Shows the mesh if all its layers are uploaded, and releases the one shown before. */
	void nitrogenium$checkSectionMesh(CompiledSectionMesh mesh);

	void nitrogenium$releaseSectionMesh(SectionMesh mesh);
}
