package dev.nitrogenium.gametest.mixin;

import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(MouseHandler.class)
public interface MouseHandlerInvoker {
	@Invoker("onScroll")
	void nitrogeniumTest$scroll(long window, double horizontal, double vertical);

	@Invoker("onMove")
	void nitrogeniumTest$move(long window, double x, double y);
}
