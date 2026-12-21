package dev.nitrogenium.mixin.util;

import net.minecraft.client.gui.screen.DisconnectedScreen;
import net.minecraft.network.DisconnectionInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Reason of a disconnect, so auto-reconnect can stay away from bans and whitelists. */
@Mixin(DisconnectedScreen.class)
public interface DisconnectedScreenAccessor {
	@Accessor("info")
	DisconnectionInfo nitrogenium$info();
}
