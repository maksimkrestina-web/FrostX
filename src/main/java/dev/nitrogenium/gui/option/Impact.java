package dev.nitrogenium.gui.option;

import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.Locale;

/** What an option costs or saves: FPS impact, which component it relieves, battery/thermal impact. */
public record Impact(Level fps, Target target, Level battery) {
	public enum Level {
		NONE(Formatting.GRAY), LOW(Formatting.GREEN), MEDIUM(Formatting.YELLOW), HIGH(Formatting.GOLD);

		private final Formatting color;

		Level(Formatting color) {
			this.color = color;
		}

		Text text() {
			return Text.translatable("nitrogenium.impact.level." + name().toLowerCase(Locale.ROOT)).formatted(color);
		}
	}

	public enum Target { GPU, CPU, MEMORY, GPU_CPU, NONE }

	public static Impact of(Level fps, Target target, Level battery) {
		return new Impact(fps, target, battery);
	}

	MutableText lines() {
		MutableText t = Text.empty();
		t.append(Text.translatable("nitrogenium.impact.fps", fps.text()).formatted(Formatting.GRAY));
		t.append("\n");
		t.append(Text.translatable("nitrogenium.impact.target",
				Text.translatable("nitrogenium.impact.target." + target.name().toLowerCase(Locale.ROOT)).formatted(Formatting.AQUA))
				.formatted(Formatting.GRAY));
		t.append("\n");
		t.append(Text.translatable("nitrogenium.impact.battery", battery.text()).formatted(Formatting.GRAY));
		return t;
	}
}
