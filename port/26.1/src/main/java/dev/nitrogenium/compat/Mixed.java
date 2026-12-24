package dev.nitrogenium.compat;

import java.lang.annotation.Annotation;
import java.lang.reflect.Method;

/** Finds out whether another mod has changed a class of the game: then the game's code has to run, not a replacement for it. */
public final class Mixed {
	private Mixed() {
	}

	/**
	 * The mixin of another mod that adds something to the class, null if there is none. The loader's own API does not count.
	 *
	 * @param parameter only what takes one of these; null: everything
	 */
	public static String other(Class<?> target, Class<?> parameter) {
		try {
			for (Method m : target.getDeclaredMethods()) {
				for (Annotation a : m.getDeclaredAnnotations()) {
					if (!a.annotationType().getSimpleName().equals("MixinMerged")) continue;
					String mixin = String.valueOf(a.annotationType().getMethod("mixin").invoke(a));
					if (mixin.startsWith("dev.nitrogenium.") || mixin.startsWith("net.fabricmc.")) continue;
					if (parameter == null) return mixin;
					for (Class<?> p : m.getParameterTypes()) if (p == parameter) return mixin;
				}
			}
		} catch (ReflectiveOperationException | LinkageError e) {
			// nothing can be said: as if there were none
		}
		return null;
	}
}
