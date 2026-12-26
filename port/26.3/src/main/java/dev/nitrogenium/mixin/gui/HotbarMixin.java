package dev.nitrogenium.mixin.gui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.theme.Theme;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.gui.Hud;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** The frame around the chosen slot glides to the next one. */
@Mixin(Hud.class)
public abstract class HotbarMixin {
	@Unique
	private float nitrogenium$at = Float.NaN;
	@Unique
	private long nitrogenium$last;

	@WrapOperation(method = "extractItemHotbar", at = @At(value = "INVOKE", ordinal = 1,
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIII)V"))
	private void nitrogenium$glide(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, Operation<Void> original) {
		if (!Theme.hud() || !Theme.smooth()) {
			nitrogenium$at = Float.NaN;
			original.call(g, pipeline, sprite, x, y, w, h);
			return;
		}
		long now = System.nanoTime();
		float dt = Math.min(0.1f, (now - nitrogenium$last) / 1e9f), from = x - g.guiWidth() / 2;
		nitrogenium$last = now;
		nitrogenium$at = Float.isNaN(nitrogenium$at) ? from : CryoTheme.approach(nitrogenium$at, from, 26f, dt);
		Ui.push(g);
		Ui.move(g, nitrogenium$at - from, 0f);
		original.call(g, pipeline, sprite, x, y, w, h);
		Ui.pop(g);
	}
}
