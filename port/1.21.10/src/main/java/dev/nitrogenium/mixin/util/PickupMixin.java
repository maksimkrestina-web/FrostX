package dev.nitrogenium.mixin.util;

import dev.nitrogenium.util.hud.PickupLog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundTakeItemEntityPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Pickup log: read the item before the game takes it off the ground (past the switch to the game thread). */
@Mixin(ClientPacketListener.class)
public abstract class PickupMixin {
	@Inject(method = "handleTakeItemEntity", at = @At(value = "INVOKE", ordinal = 0,
			target = "Lnet/minecraft/client/multiplayer/ClientLevel;getEntity(I)Lnet/minecraft/world/entity/Entity;"))
	private void nitrogenium$pickup(ClientboundTakeItemEntityPacket packet, CallbackInfo ci) {
		PickupLog.onPickup(Minecraft.getInstance(), packet.getItemId(), packet.getPlayerId(), packet.getAmount());
	}
}
