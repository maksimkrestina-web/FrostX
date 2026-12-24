package dev.nitrogenium.mixin.util;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.nitrogenium.util.AreaList;
import java.util.ArrayList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The element lists of a GUI layer are {@link AreaList}s. */
@Mixin(targets = "net.minecraft.client.gui.render.state.GuiRenderState$Node")
public abstract class GuiNodeMixin {
	@WrapOperation(method = {"submitItem", "submitText", "submitPicturesInPictureState", "submitGuiElement"}, at = @At(value = "NEW", target = "()Ljava/util/ArrayList;"))
	private ArrayList<?> nitrogenium$areaList(Operation<ArrayList<?>> original) {
		return new AreaList<>();
	}
}
