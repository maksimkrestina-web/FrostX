package dev.nitrogenium.gui.hud;

import dev.nitrogenium.governor.ThermalProbe;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;

import java.util.Locale;

/** Formats the temperature readings for the HUD panels. */
public final class Temperatures {
	private Temperatures() {
	}

	/**
	 * "CPU 62° · GPU 55° · Battery 38°", each value coloured by how close it is to the throttling
	 * point; null when no sensor is readable (or, with {@code placeholder}, a "not available" line).
	 */
	public static Text line(boolean placeholder) {
		float cpu = ThermalProbe.cpuTemperature();
		float gpu = ThermalProbe.gpuTemperature();
		float dev = ThermalProbe.deviceTemperature();
		if (Float.isNaN(cpu) && Float.isNaN(gpu) && Float.isNaN(dev)) {
			return placeholder ? Text.translatable("nitrogenium.temp.unavailable").formatted(Formatting.GRAY) : null;
		}
		MutableText out = Text.empty();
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

	private static boolean add(MutableText out, boolean first, String key, float value, float hot) {
		if (!first) out.append(Text.literal("  ·  ").formatted(Formatting.DARK_GRAY));
		Formatting color = value >= hot ? Formatting.RED : value >= hot - 8 ? Formatting.GOLD : Formatting.GREEN;
		out.append(Text.translatable(key).formatted(Formatting.GRAY)).append(" ")
				.append(Text.literal(String.format(Locale.ROOT, "%.0f°", value)).formatted(color));
		return false;
	}
}
