package dev.nitrogenium.mixin.render.terrain;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.profiling.ClientMetricsSamplersProvider;
import net.minecraft.util.profiling.metrics.MetricCategory;
import net.minecraft.util.profiling.metrics.MetricSampler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.ToDoubleFunction;

/** The profiler (F3+L) asks the game's own chunk builder for numbers; while the engine works there is none. */
@Mixin(ClientMetricsSamplersProvider.class)
public abstract class MetricsMixin {
	@WrapOperation(method = "registerStaticSamplers", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/util/profiling/metrics/MetricSampler;create(Ljava/lang/String;Lnet/minecraft/util/profiling/metrics/MetricCategory;Ljava/lang/Object;Ljava/util/function/ToDoubleFunction;)Lnet/minecraft/util/profiling/metrics/MetricSampler;"))
	private MetricSampler nitrogenium$nobody(String name, MetricCategory category, Object of, ToDoubleFunction<Object> value, Operation<MetricSampler> original) {
		return of == null ? MetricSampler.create(name, category, () -> 0.0) : original.call(name, category, of, value);
	}
}
