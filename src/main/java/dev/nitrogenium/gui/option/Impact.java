package dev.nitrogenium.gui.option;

import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** What an option costs or saves: FPS impact, which component it relieves, battery/thermal impact. */
public record Impact(Level fps, Target target, Level battery) {
	public enum Level {
		NONE(ChatFormatting.GRAY), LOW(ChatFormatting.GREEN), MEDIUM(ChatFormatting.YELLOW), HIGH(ChatFormatting.GOLD);

		private final ChatFormatting color;

		Level(ChatFormatting color) {
			this.color = color;
		}

		Component text() {
			return Component.translatable("nitrogenium.impact.level." + name().toLowerCase(Locale.ROOT)).withStyle(color);
		}
	}

	public enum Target { GPU, CPU, MEMORY, GPU_CPU, NONE }

	public static Impact of(Level fps, Target target, Level battery) {
		return new Impact(fps, target, battery);
	}

	MutableComponent lines() {
		MutableComponent t = Component.empty();
		t.append(Component.translatable("nitrogenium.impact.fps", fps.text()).withStyle(ChatFormatting.GRAY));
		t.append("\n");
		t.append(Component.translatable("nitrogenium.impact.target",
				Component.translatable("nitrogenium.impact.target." + target.name().toLowerCase(Locale.ROOT)).withStyle(ChatFormatting.AQUA))
				.withStyle(ChatFormatting.GRAY));
		t.append("\n");
		t.append(Component.translatable("nitrogenium.impact.battery", battery.text()).withStyle(ChatFormatting.GRAY));
		return t;
	}
}
