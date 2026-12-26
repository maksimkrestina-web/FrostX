package dev.nitrogenium.mixin.gui;

import dev.nitrogenium.gui.theme.ThemeTextures;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The pictures of the interface get the style of the mod before they go to the graphics chip. */
@Mixin(TextureAtlas.class)
public abstract class TextureAtlasMixin {
	@Inject(method = "upload", at = @At("HEAD"))
	private void nitrogenium$dress(SpriteLoader.Preparations preparations, CallbackInfo ci) {
		ThemeTextures.atlas((TextureAtlas) (Object) this, preparations.regions().values());
	}
}
