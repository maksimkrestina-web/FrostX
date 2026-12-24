package dev.nitrogenium.mixin.render.vertex;

import dev.nitrogenium.render.vertex.Shape;
import dev.nitrogenium.render.vertex.ShapeHolder;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Remembers how a box is written, from the first time it is drawn. */
@Mixin(ModelPart.Cube.class)
public abstract class ModelCubeMixin implements ShapeHolder {
	@Shadow
	@Final
	public ModelPart.Polygon[] polygons;
	@Unique
	private Shape nitrogenium$shape;
	@Unique
	private boolean nitrogenium$looked;

	@Override
	public Shape nitrogenium$shape() {
		if (!nitrogenium$looked) {
			nitrogenium$looked = true;
			// other mods have boxes of their own kind
			if ((Object) this.getClass() == ModelPart.Cube.class) nitrogenium$shape = nitrogenium$prepare();
		}
		return nitrogenium$shape;
	}

	@Unique
	private Shape nitrogenium$prepare() {
		byte[] sides = new byte[polygons.length];
		float[] points = new float[polygons.length * 20];
		int at = 0;
		for (int i = 0; i < polygons.length; i++) {
			ModelPart.Polygon side = polygons[i];
			if (side == null || side.vertices().length != 4) return null;
			sides[i] = Shape.side(side.normal().x(), side.normal().y(), side.normal().z());
			for (ModelPart.Vertex v : side.vertices()) {
				points[at++] = v.pos().x() / 16f;
				points[at++] = v.pos().y() / 16f;
				points[at++] = v.pos().z() / 16f;
				points[at++] = v.u();
				points[at++] = v.v();
			}
		}
		return Shape.of(points, sides);
	}
}
