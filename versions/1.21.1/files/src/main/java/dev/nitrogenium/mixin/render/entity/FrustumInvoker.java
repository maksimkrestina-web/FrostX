package dev.nitrogenium.mixin.render.entity;

import net.minecraft.client.renderer.culling.Frustum;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The primitive box test behind {@code Frustum#isVisible(Box)}. */
@Mixin(Frustum.class)
public interface FrustumInvoker {
	@Invoker("cubeInFrustum")
	boolean nitrogenium$intersectAab(double minX, double minY, double minZ, double maxX, double maxY, double maxZ);
}
