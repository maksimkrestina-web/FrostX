package dev.nitrogenium.mixin.gui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.nitrogenium.gui.cryo.CryoTheme;
import dev.nitrogenium.gui.theme.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Buttons light up slowly instead of at once. */
@Mixin(AbstractButton.class)
public abstract class AbstractButtonMixin extends AbstractWidget {
	@Shadow
	@Final
	private static WidgetSprites SPRITES;
	@Unique
	private float nitrogenium$lit;
	@Unique
	private long nitrogenium$last;

	private AbstractButtonMixin(int x, int y, int w, int h, Component text) {
		super(x, y, w, h, text);
	}

	@WrapOperation(method = "extractDefaultSprite", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V"))
	private void nitrogenium$fade(GuiGraphicsExtractor g, RenderPipeline pipeline, Identifier sprite, int x, int y, int w, int h, int color, Operation<Void> original) {
		if (!Theme.menus() || !Theme.smooth() || !active) {
			original.call(g, pipeline, sprite, x, y, w, h, color);
			return;
		}
		Identifier calm = SPRITES.get(true, false), bright = SPRITES.get(true, true);
		long now = System.nanoTime();
		float dt = nitrogenium$last == 0 ? 1f : Math.min(0.1f, (now - nitrogenium$last) / 1e9f);
		nitrogenium$last = now;
		nitrogenium$lit = CryoTheme.approach(nitrogenium$lit, sprite.equals(bright) ? 1f : 0f, 16f, dt);
		if (nitrogenium$lit < 0.99f) original.call(g, pipeline, calm, x, y, w, h, color);
		if (nitrogenium$lit > 0.01f) original.call(g, pipeline, bright, x, y, w, h, Math.round((color >>> 24) * nitrogenium$lit) << 24 | color & 0xffffff);
	}
}
