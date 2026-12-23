package dev.nitrogenium.mixin.client;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.nitrogenium.governor.FrameProfiler;
import dev.nitrogenium.governor.SectionFiller;
import net.minecraft.client.Minecraft;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Times the client tick, and lets the stutter profiler hear the marks the game sets for its own profiler. */
@Mixin(Minecraft.class)
public abstract class ClientTickTimingMixin {
	/** Without F3 profiling the game's own profiler is the inactive one, and combine() returns ours alone. */
	@ModifyReturnValue(method = "constructProfiler", at = @At("RETURN"), require = 0)
	private ProfilerFiller nitrogenium$listenToMarks(ProfilerFiller filler) {
		return ProfilerFiller.combine(filler, SectionFiller.INSTANCE);
	}

	@Inject(method = "tick()V", at = @At("HEAD"), require = 0)
	private void nitrogenium$tickStart(CallbackInfo ci) {
		FrameProfiler.begin(FrameProfiler.TICK);
	}

	@Inject(method = "tick()V", at = @At("RETURN"), require = 0)
	private void nitrogenium$tickEnd(CallbackInfo ci) {
		FrameProfiler.end(FrameProfiler.TICK);
	}
}
