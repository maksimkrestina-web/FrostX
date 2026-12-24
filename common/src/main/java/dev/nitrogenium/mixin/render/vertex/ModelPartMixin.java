package dev.nitrogenium.mixin.render.vertex;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nitrogenium.render.vertex.ModelWriter;
import dev.nitrogenium.render.vertex.PartHolder;
import dev.nitrogenium.render.vertex.Shape;
import dev.nitrogenium.render.vertex.ShapeHolder;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

/** Models are written as a whole by {@link ModelWriter}. */
@Mixin(ModelPart.class)
public abstract class ModelPartMixin implements PartHolder {
	@Unique
	private static final Shape[] NITROGENIUM$NO_SHAPES = {};
	@Unique
	private static final PartHolder[] NITROGENIUM$NO_CHILDREN = {};

	@Shadow
	@Final
	private List<ModelPart.Cube> cubes;
	@Shadow
	@Final
	private Map<String, ModelPart> children;
	@Unique
	private Shape[] nitrogenium$shapes;
	@Unique
	private PartHolder[] nitrogenium$children;
	/** -1: some part below is not the game's own. */
	@Unique
	private int nitrogenium$depth;

	@Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$write(PoseStack poses, VertexConsumer out, int light, int overlay, int color, CallbackInfo ci) {
		if (ModelWriter.write((ModelPart) (Object) this, poses, out, light, overlay, color)) ci.cancel();
	}

	@Override
	public boolean nitrogenium$plain() {
		if (nitrogenium$shapes == null) nitrogenium$look();
		return nitrogenium$depth >= 0 && nitrogenium$depth < ModelWriter.deepest();
	}

	@Override
	public Shape[] nitrogenium$shapes() {
		return nitrogenium$shapes;
	}

	@Override
	public PartHolder[] nitrogenium$children() {
		return nitrogenium$children;
	}

	@Override
	public int nitrogenium$depth() {
		return nitrogenium$depth;
	}

	/** Once, when the part is first drawn. */
	@Unique
	private void nitrogenium$look() {
		int depth = (Object) getClass() == ModelPart.class ? 0 : -1;
		Shape[] shapes = cubes.isEmpty() ? NITROGENIUM$NO_SHAPES : new Shape[cubes.size()];
		for (int i = 0; i < shapes.length; i++) {
			shapes[i] = ((ShapeHolder) cubes.get(i)).nitrogenium$shape();
			if (shapes[i] == null) depth = -1;
		}
		PartHolder[] all = children.isEmpty() ? NITROGENIUM$NO_CHILDREN : new PartHolder[children.size()];
		int i = 0;
		for (ModelPart child : children.values()) {
			PartHolder c = (PartHolder) (Object) child;
			all[i++] = c;
			c.nitrogenium$plain();
			depth = depth < 0 || c.nitrogenium$depth() < 0 ? -1 : Math.max(depth, c.nitrogenium$depth() + 1);
		}
		nitrogenium$depth = depth;
		nitrogenium$children = all;
		nitrogenium$shapes = shapes;
	}
}
