package dev.nitrogenium.gui.hud;

import dev.nitrogenium.governor.ThermalProbe;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

/** Formats the temperature readings for the HUD panels. */
public final class Temperatures {
	private Temperatures() {
	}

	/**
	 * "CPU 62° · GPU 55° · Battery 38°", each value coloured by how close it is to the throttling
	 * point; null when no sensor is readable (or, with {@code placeholder}, a "not available" line).
	 */
	public static Component line(boolean placeholder) {
		float cpu = ThermalProbe.cpuTemperature();
		float gpu = ThermalProbe.gpuTemperature();
		float dev = ThermalProbe.deviceTemperature();
		if (Float.isNaN(cpu) && Float.isNaN(gpu) && Float.isNaN(dev)) {
			return placeholder ? Component.translatable("nitrogenium.temp.unavailable").withStyle(ChatFormatting.GRAY) : null;
		}
		MutableComponent out = Component.empty();
		boolean first = true;
		if (!Float.isNaN(cpu)) {
			first = add(out, first, "nitrogenium.temp.cpu", cpu, ThermalProbe.cpuHot());
		}
		if (!Float.isNaN(gpu)) {
			first = add(out, first, "nitrogenium.temp.gpu", gpu, ThermalProbe.gpuHot());
		}
		if (!Float.isNaN(dev)) {
			add(out, first, ThermalProbe.deviceIsBattery() ? "nitrogenium.temp.battery" : "nitrogenium.temp.body",
					dev, ThermalProbe.deviceHot());
		}
		return out;
	}

	private static boolean add(MutableComponent out, boolean first, String key, float value, float hot) {
		if (!first) out.append(Component.literal("  ·  ").withStyle(ChatFormatting.DARK_GRAY));
		ChatFormatting color = value >= hot ? ChatFormatting.RED : value >= hot - 8 ? ChatFormatting.GOLD : ChatFormatting.GREEN;
		out.append(Component.translatable(key).withStyle(ChatFormatting.GRAY)).append(" ")
				.append(Component.literal(String.format(Locale.ROOT, "%.0f°", value)).withStyle(color));
		return false;
	}
}
