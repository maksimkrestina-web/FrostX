package dev.nitrogenium.mixin.render.terrain;

import net.minecraft.client.renderer.culling.Frustum;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** What the camera sees, as the matrix the game made its planes from. */
@Mixin(Frustum.class)
public interface FrustumAccessor {
	@Accessor("matrix")
	Matrix4f nitrogenium$matrix();
}
