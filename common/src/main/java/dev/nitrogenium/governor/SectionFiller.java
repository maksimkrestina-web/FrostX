package dev.nitrogenium.governor;

import java.util.function.Supplier;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.util.profiling.metrics.MetricCategory;

/** Passes the marks Minecraft sets for its own profiler on to {@link FrameSections}. */
public final class SectionFiller implements ProfilerFiller {
	public static final SectionFiller INSTANCE = new SectionFiller();

	private SectionFiller() {
	}

	@Override
	public void startTick() {
	}

	@Override
	public void endTick() {
	}

	@Override
	public void push(String name) {
		FrameSections.push(name);
	}

	@Override
	public void push(Supplier<String> name) {
		FrameSections.pushUnnamed();
	}

	@Override
	public void pop() {
		FrameSections.leave();
	}

	@Override
	public void popPush(String name) {
		FrameSections.leave();
		FrameSections.push(name);
	}

	@Override
	public void popPush(Supplier<String> name) {
		FrameSections.leave();
		FrameSections.pushUnnamed();
	}

	@Override
	public void markForCharting(MetricCategory category) {
	}

	@Override
	public void incrementCounter(String name, int by) {
	}

	@Override
	public void incrementCounter(Supplier<String> name, int by) {
	}
}
