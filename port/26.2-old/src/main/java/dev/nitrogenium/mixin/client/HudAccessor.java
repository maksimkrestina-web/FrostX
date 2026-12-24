package dev.nitrogenium.mixin.client;

import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Minecraft 26.2 replaced {@code Options.hideGui} with a flag on {@link Hud}. */
@Mixin(Hud.class)
public interface HudAccessor {
	@Accessor("isHidden")
	void nitrogenium$setHidden(boolean hidden);
}
