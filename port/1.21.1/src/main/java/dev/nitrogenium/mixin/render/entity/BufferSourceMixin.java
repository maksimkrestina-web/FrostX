package dev.nitrogenium.mixin.render.entity;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.nitrogenium.render.entity.Groups;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.SequencedMap;

/** Creatures that look alike go into the same buffer: see {@link Groups}. Whoever wants something drawn now gets all of it. */
@Mixin(MultiBufferSource.BufferSource.class)
public abstract class BufferSourceMixin implements Groups.Source {
	@Shadow
	@Final
	protected SequencedMap<RenderType, ByteBufferBuilder> fixedBuffers;

	@Shadow
	private void endBatch(RenderType type, BufferBuilder written) {
	}

	@Inject(method = "getBuffer", at = @At("HEAD"), cancellable = true)
	private void nitrogenium$together(RenderType type, CallbackInfoReturnable<VertexConsumer> cir) {
		if (!Groups.collects(this)) return;
		VertexConsumer b = Groups.find(type);
		if (b == null) {
			if (fixedBuffers.containsKey(type)) return;
			b = Groups.add(type);
		}
		cir.setReturnValue(b);
	}

	@Inject(method = {"endLastBatch", "endBatch(Lnet/minecraft/client/renderer/RenderType;)V"}, at = @At("HEAD"))
	private void nitrogenium$now(CallbackInfo ci) {
		if (Groups.collects(this)) Groups.finish();
	}

	@Override
	public void nitrogenium$draw(RenderType type, BufferBuilder written) {
		endBatch(type, written);
	}
}
