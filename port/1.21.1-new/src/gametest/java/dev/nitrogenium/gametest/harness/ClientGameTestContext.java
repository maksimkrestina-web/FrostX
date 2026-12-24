package dev.nitrogenium.gametest.harness;

import com.mojang.blaze3d.platform.NativeImage;
import dev.nitrogenium.gametest.mixin.MouseHandlerInvoker;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/** What the test may do with the client, from the test thread. */
public final class ClientGameTestContext {
	private final Minecraft client = Minecraft.getInstance();
	private final Input input = new Input();
	private int shots;

	public void runOnClient(Consumer<Minecraft> action) {
		client.submit(() -> action.accept(client)).join();
	}

	public <T> T computeOnClient(Function<Minecraft, T> action) {
		return client.submit(() -> action.apply(client)).join();
	}

	public void waitTicks(int n) {
		TestRunner.await(n);
	}

	public void waitFor(String what, Predicate<Minecraft> condition, int seconds) {
		long deadline = System.nanoTime() + seconds * 1_000_000_000L;
		while (!computeOnClient(condition::test)) {
			if (System.nanoTime() > deadline) throw new AssertionError("Timeout " + what);
			try {
				Thread.sleep(50);
			} catch (InterruptedException e) {
				throw new IllegalStateException(e);
			}
		}
	}

	void waitForTitleScreen() {
		runOnClient(c -> {
			c.options.onboardAccessibility = false;
			c.options.pauseOnLostFocus = false;
			c.options.skipMultiplayerWarning = true;
			c.options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
			c.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
			c.options.cloudStatus().set(CloudStatus.OFF); // drifting clouds would differ between two pictures
			c.options.bobView().set(false);
		});
		waitFor("loading the title screen", c -> c.getOverlay() == null, 180);
		runOnClient(c -> c.setScreen(new TitleScreen()));
		waitTicks(5);
	}

	public void setScreen(Supplier<Screen> screen) {
		runOnClient(c -> c.setScreen(screen.get()));
	}

	/** Saves the last finished frame. */
	public Path takeScreenshot(String name) {
		waitTicks(0);
		return computeOnClient(c -> {
			try {
				Path dir = c.gameDirectory.toPath().resolve("screenshots");
				Files.createDirectories(dir);
				Path file = dir.resolve(String.format(java.util.Locale.ROOT, "%04d_%s.png", shots++, name));
				try (NativeImage img = Screenshot.takeScreenshot(c.getMainRenderTarget())) {
					img.writeToFile(file);
				}
				return file;
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
	}

	public Input getInput() {
		return input;
	}

	/** A creative superflat world with a fixed seed, no structures, mobs or weather. */
	public TestSingleplayerContext createFlatWorld() {
		waitFor("loading resources", c -> c.getOverlay() == null, 180);
		client.execute(() -> {
			GameRules rules = new GameRules();
			rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
			rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
			rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
			String name = "nitrogenium-test-" + System.currentTimeMillis();
			client.createWorldOpenFlows().createFreshLevel(name,
					new LevelSettings(name, GameType.CREATIVE, false, Difficulty.EASY, true, rules, WorldDataConfiguration.DEFAULT),
					new WorldOptions(1L, false, false),
					registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
					client.screen);
		});
		waitFor("loading world", c -> c.level != null && c.player != null && c.screen == null && c.getSingleplayerServer() != null, 180);
		waitTicks(10);
		return new TestSingleplayerContext(this);
	}

	/** A creative superflat world with a fixed seed, no structures, mobs or weather. */
	public TestSingleplayerContext createWorld(String seed) {
		waitFor("loading resources", c -> c.getOverlay() == null, 180);
		client.execute(() -> {
			GameRules rules = new GameRules();
			rules.getRule(GameRules.RULE_DAYLIGHT).set(false, null);
			rules.getRule(GameRules.RULE_WEATHER_CYCLE).set(false, null);
			rules.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, null);
			String name = "nitrogenium-test-" + System.currentTimeMillis();
			client.createWorldOpenFlows().createFreshLevel(name,
					new LevelSettings(name, GameType.CREATIVE, false, Difficulty.EASY, true, rules, WorldDataConfiguration.DEFAULT),
					new WorldOptions(WorldOptions.parseSeed(seed).getAsLong(), false, false),
					registries -> registries.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.NORMAL).value().createWorldDimensions(),
					client.screen);
		});
		waitFor("loading world", c -> c.level != null && c.player != null && c.screen == null && c.getSingleplayerServer() != null, 180);
		waitTicks(10);
		return new TestSingleplayerContext(this);
	}

	public final class Input {
		public void holdKey(KeyMapping key) {
			runOnClient(c -> key.setDown(true));
		}

		public void releaseKey(KeyMapping key) {
			runOnClient(c -> key.setDown(false));
		}

		/** One of the game's own keys, pressed as the player would: with a click and the mouse grabbed. */
		public void holdKey(Function<net.minecraft.client.Options, KeyMapping> key) {
			runOnClient(c -> {
				c.setWindowActive(true);
				c.mouseHandler.grabMouse();
				KeyMapping k = key.apply(c.options);
				k.setDown(true);
				KeyMapping.click(k.getDefaultKey());
			});
		}

		public void releaseKey(Function<net.minecraft.client.Options, KeyMapping> key) {
			runOnClient(c -> key.apply(c.options).setDown(false));
		}

		/** A short press through the game's keyboard handler. */
		public void pressKey(Function<net.minecraft.client.Options, KeyMapping> key) {
			runOnClient(c -> {
				int code = key.apply(c.options).getDefaultKey().getValue();
				long window = c.getWindow().getWindow();
				c.keyboardHandler.keyPress(window, code, 0, 1, 0);
				c.keyboardHandler.keyPress(window, code, 0, 0, 0);
			});
			waitTicks(1);
		}

		public void scroll(double amount) {
			runOnClient(c -> ((MouseHandlerInvoker) c.mouseHandler).nitrogeniumTest$scroll(c.getWindow().getWindow(), 0, amount));
		}

		/** A real mouse move: the window must count as active and the cursor as grabbed. */
		public void moveCursor(double dx, double dy) {
			runOnClient(c -> {
				c.setWindowActive(true);
				c.mouseHandler.grabMouse();
				MouseHandlerInvoker mouse = (MouseHandlerInvoker) c.mouseHandler;
				long window = c.getWindow().getWindow();
				double x = c.mouseHandler.xpos(), y = c.mouseHandler.ypos();
				mouse.nitrogeniumTest$move(window, x, y); // the first move after a grab only sets the position
				mouse.nitrogeniumTest$move(window, x + dx, y + dy);
			});
		}
	}
}
