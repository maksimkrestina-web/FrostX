package dev.nitrogenium.film;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;
import dev.nitrogenium.core.detect.EnvironmentDetector;
import dev.nitrogenium.far.FarWorld;
import dev.nitrogenium.gfx.Canvas;
import dev.nitrogenium.render.light.LightSettings;
import dev.nitrogenium.util.Ui;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Films of the world, made picture by picture: the way of the camera comes first, and then every picture takes as long as it needs,
 * at full resolution and with everything there. How fast the game runs does not matter for how the film looks.
 * <p>
 * Meanwhile {@link Clock} moves by one picture at a time, and the server of the world only gets as much time as the film has shown,
 * so mobs, water and clouds go at their usual pace. The player is a spectator until it is done and then stands where he stood before.
 */
public final class Film {
	public enum State { OFF, STARTS, SHOOTS, PREVIEW, ENDS }

	/** What the film shall be like. */
	public static final class Wish {
		public int lines = 1080, rate = 30, shape, seconds = 10;
		public boolean ultra = true;

		public int width() {
			return switch (shape) {
				case 0 -> even(lines * 16 / 9);
				default -> lines;
			};
		}

		public int height() {
			return switch (shape) {
				case 0, 2 -> lines;
				default -> even(lines * 16 / 9);
			};
		}

		private static int even(int v) {
			return v + 1 & ~1;
		}

		public int pictures() {
			return seconds * rate;
		}
	}

	public static final Track TRACK = new Track();
	public static final Wish WISH = new Wish();
	public static final Identifier PICTURE = Ui.id("film");
	private static final Path GALLERY = Path.of("/storage/emulated/0/Movies/Minecraft");
	/** Pictures before the first that is kept: eyes and averages get used to the place. */
	private static final int BEFORE = 24;

	private static State state = State.OFF;
	private static boolean recording;
	private static String place;

	// ---- the film being made
	private static Canvas canvas;
	private static boolean drawing;
	private static int picture, drawn;
	private static long since, started, paid;
	private static boolean dropped;
	private static NitrogeniumConfig config;
	private static boolean gui, vsync;
	private static CameraType view;
	private static double[] now;
	private static Vec3 told;
	private static String waits = "";

	// ---- the thread that writes it
	private static ExecutorService writer, threads;
	private static ArrayBlockingQueue<byte[]> sheets;
	private static Mp4 file;
	private static Path path;
	private static volatile Throwable broken;
	private static volatile Component result;
	private static volatile Path made;

	private Film() {
	}

	// ---------------------------------------------------------------- questions

	public static State state() {
		return state;
	}

	public static boolean busy() {
		return state != State.OFF;
	}

	public static boolean recording() {
		return recording;
	}

	public static int done() {
		return Math.max(0, picture);
	}

	/** Seconds until it is done, or -1. */
	public static int left() {
		if (picture < 5) return -1;
		double each = (System.nanoTime() - started) / 1e9 / picture;
		return (int) Math.ceil(each * (WISH.pictures() - picture));
	}

	/** What it is waiting for at the moment, as a key; empty if nothing. */
	public static String waits() {
		return waits;
	}

	public static Component result() {
		return result;
	}

	/** The last film that was made. */
	public static Path made() {
		return made;
	}

	public static boolean possible(Minecraft client) {
		return client.player != null && client.level != null && client.hasSingleplayerServer() && !client.getSingleplayerServer().isPublished();
	}

	// ---------------------------------------------------------------- the way of the camera

	private static String where(Minecraft client) {
		return Ui.dimension(client.level) + System.identityHashCode(client.level);
	}

	private static void here(Minecraft client) {
		if (!where(client).equals(place)) TRACK.clear();
		place = where(client);
	}

	public static void setPoint(Minecraft client) {
		here(client);
		var c = client.gameRenderer.getMainCamera();
		Vec3 p = c.position();
		TRACK.set(p.x, p.y, p.z, c.yRot(), c.xRot());
	}

	public static void record(Minecraft client) {
		here(client);
		TRACK.clear();
		recording = true;
		client.setScreen(null);
	}

	public static void stopRecording() {
		if (!recording) return;
		recording = false;
		TRACK.trim();
		if (TRACK.size() < 2) TRACK.clear();
		else WISH.seconds = Math.max(2, Math.min(120, (int) Math.round(TRACK.seconds())));
	}

	public static void onTick(Minecraft client) {
		if (client.player == null || client.level == null) return;
		if (!busy()) Stay.restore(client);
		if (!recording || !Ui.noScreen(client)) return;
		var c = client.gameRenderer.getMainCamera();
		Vec3 p = c.position();
		if (!where(client).equals(place) || !TRACK.fly(p.x, p.y, p.z, c.yRot(), c.xRot())) {
			stopRecording();
			return;
		}
		if (TRACK.size() % 10 == 1) Ui.overlay(client, Component.translatable("nitrogenium.film.recording", (int) TRACK.seconds()));
	}

	// ---------------------------------------------------------------- from the beginning to the end

	public static void preview(Minecraft client) {
		if (busy() || TRACK.empty() || !possible(client)) return;
		result = null;
		begin(client);
	}

	private static boolean wantsFile;

	public static void shoot(Minecraft client) {
		wantsFile = true;
		preview(client);
		wantsFile &= busy();
	}

	private static void begin(Minecraft client) {
		if (client.player.isPassenger()) client.player.stopRiding();
		Stay.leave(client);
		view = client.options.getCameraType();
		client.options.setCameraType(CameraType.FIRST_PERSON);
		gui = client.options.hideGui;
		client.options.hideGui = true;
		state = State.STARTS;
		since = System.nanoTime();
		told = null;
		now = TRACK.at(0);
	}

	private static void roll(Minecraft client) {
		if (!wantsFile) {
			state = State.PREVIEW;
			since = System.nanoTime();
			return;
		}
		wantsFile = false;
		try {
			open(client);
		} catch (Throwable t) {
			broken = t;
			Nitrogenium.LOGGER.error("[Nitrogenium] A film could not be begun", t);
			state = State.SHOOTS;
			stop(client, true);
			return;
		}
		config = NitrogeniumConfig.get();
		NitrogeniumConfig.save();
		NitrogeniumConfig.holdSaving(true);
		NitrogeniumConfig c = config.copy();
		c.governorEnabled = false;
		c.dynamicResolution = false;
		c.renderScale = 1;
		c.backgroundFpsLimit = 0;
		c.lightOverlay = false;
		c.chunkBorders = false;
		if (WISH.ultra && c.shaders.enabled) c.shaders.apply(LightSettings.Preset.ULTRA);
		NitrogeniumConfig.set(c);
		vsync = client.options.enableVsync().get();
		client.options.enableVsync().set(false);
		picture = -BEFORE;
		drawn = 0;
		paid = 0;
		OWED.set(0);
		dropped = false;
		started = since = System.nanoTime();
		Clock.hold();
		state = State.SHOOTS;
	}

	private static void open(Minecraft client) throws IOException {
		int w = WISH.width(), h = WISH.height();
		broken = null;
		made = null;
		canvas = new Canvas(PICTURE, w, h);
		Path folder = client.gameDirectory.toPath().resolve("films");
		Files.createDirectories(folder);
		path = folder.resolve("film-" + DateTimeFormatter.ofPattern("yyyy-MM-dd_HH.mm.ss").format(LocalDateTime.now()) + ".mp4");
		int cores = Math.max(1, Math.min(8, Runtime.getRuntime().availableProcessors() - 1));
		threads = Executors.newFixedThreadPool(cores, r -> thread(r, "Nitrogenium film band"));
		writer = Executors.newSingleThreadExecutor(r -> thread(r, "Nitrogenium film"));
		Encoder encoder = new Encoder(w, h, WISH.rate, 0.2, threads, cores);
		file = new Mp4(path, w, h, WISH.rate, encoder.sequence(), encoder.picture());
		coder = encoder;
		sheets = new ArrayBlockingQueue<>(3);
		for (int i = 0; i < 3; i++) sheets.add(new byte[w * h * 4]);
	}

	private static Encoder coder;

	private static Thread thread(Runnable r, String name) {
		Thread t = new Thread(r, name);
		t.setDaemon(true);
		t.setPriority(Thread.NORM_PRIORITY - 1);
		return t;
	}

	/** Ends it now. {@code drop}: nothing of it is kept. */
	public static void stop(Minecraft client, boolean drop) {
		if (state == State.OFF || state == State.ENDS) return;
		boolean shot = state == State.SHOOTS;
		if (shot && config != null) {
			NitrogeniumConfig.set(config);
			NitrogeniumConfig.holdSaving(false);
			config = null;
			client.options.enableVsync().set(vsync);
			Clock.release();
		}
		client.options.hideGui = gui;
		client.options.setCameraType(view);
		wantsFile = false;
		waits = "";
		since = System.nanoTime();
		dropped = drop || picture < 2;
		state = State.ENDS;
		if (client.player != null) Stay.back(client);
		if (!shot) state = State.OFF;
	}

	/** Leaving the world. */
	public static void leave(Minecraft client) {
		stopRecording();
		if (!busy()) return;
		stop(client, true);
		if (state == State.ENDS) finish(client);
		state = State.OFF;
	}

	/** All pictures are on their way to the disk: closes the file. */
	private static void finish(Minecraft client) {
		if (canvas != null) canvas.close();
		canvas = null;
		drawing = false;
		state = State.OFF;
		sheets = null;
		coder = null;
		if (file == null) {
			if (threads != null) threads.shutdown();
			if (writer != null) writer.shutdown();
			result = Component.translatable("nitrogenium.film.failed", String.valueOf(broken));
			return;
		}
		Mp4 f = file;
		Path p = path;
		boolean drop = dropped;
		ExecutorService bands = threads;
		file = null;
		result = drop && broken == null ? Component.translatable("nitrogenium.film.dropped") : null;
		writer.submit(() -> {
			try {
				f.close();
				if (drop || broken != null) {
					Files.deleteIfExists(p);
				} else {
					boolean there = EnvironmentDetector.get().android() && copy(p);
					String size = String.format(java.util.Locale.ROOT, "%.1f", Files.size(p) / 1048576.0);
					made = p;
					result = there ? Component.translatable("nitrogenium.film.done_phone", p.getFileName().toString(), size) : Component.translatable("nitrogenium.film.done", "films/" + p.getFileName(), size);
				}
			} catch (Throwable t) {
				broken = t;
				Nitrogenium.LOGGER.error("[Nitrogenium] A film could not be finished", t);
			}
			if (broken != null) result = Component.translatable("nitrogenium.film.failed", String.valueOf(broken));
			bands.shutdown();
		});
		writer.shutdown();
	}

	/** To where the gallery of a phone looks; false if the system does not allow it. */
	private static boolean copy(Path p) {
		try {
			Files.createDirectories(GALLERY);
			Files.copy(p, GALLERY.resolve(p.getFileName().toString()), StandardCopyOption.REPLACE_EXISTING);
			return true;
		} catch (IOException | RuntimeException e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] A film cannot be copied to {}: {}", GALLERY, e.toString());
			return false;
		}
	}

	// ---------------------------------------------------------------- the server

	/** Ticks the film has shown and the server has not made yet. */
	private static final AtomicInteger OWED = new AtomicInteger();

	/** Server thread, before a tick: whether the world stands still in it. The server itself goes on, it has to bring chunks. */
	public static boolean serverStands() {
		if (state != State.SHOOTS) return false;
		if (OWED.get() <= 0) return true;
		OWED.decrementAndGet();
		return false;
	}

	// ---------------------------------------------------------------- a frame

	/** What the world is drawn into instead of the window; null usually. */
	public static RenderTarget target() {
		Canvas c = canvas;
		return drawing && c != null ? c.target() : null;
	}

	/** The world is being drawn for a film. */
	public static boolean drawing() {
		return drawing;
	}

	/** Where the camera is, or null if it is not ours: x, y, z, turn, tilt. */
	public static double[] camera() {
		return state == State.SHOOTS || state == State.PREVIEW ? now : null;
	}

	/** Beginning of drawing, render thread. */
	public static void before(Minecraft client) {
		if (state == State.OFF) return;
		LocalPlayer p = client.player;
		if (p == null || client.level == null) {
			leave(client);
			return;
		}
		if (state == State.STARTS) {
			if (p.isSpectator()) roll(client);
			else if (System.nanoTime() - since > 5_000_000_000L) stop(client, true);
		}
		if (state == State.PREVIEW) {
			double u = (System.nanoTime() - since) / 1e9 / WISH.seconds;
			if (u >= 1) {
				stop(client, false);
				return;
			}
			now = TRACK.at(u);
			stand(p);
		} else if (state == State.SHOOTS) {
			if (broken != null) {
				Nitrogenium.LOGGER.error("[Nitrogenium] A film broke off", broken);
				stop(client, true);
				return;
			}
			now = TRACK.at(Math.max(0, picture) / (double) Math.max(1, WISH.pictures() - 1));
			stand(p);
			boolean room = canvas.free() && (sheets.size() > 0 || picture < 0);
			drawing = room;
			if (room) canvas.begin(client);
			else waits = "writing";
		} else if (state == State.ENDS) {
			if (canvas == null || canvas.quiet() || System.nanoTime() - since > 3_000_000_000L) finish(client);
		}
	}

	/** Whether the world is not drawn at all in this frame. */
	public static boolean skips() {
		return state == State.SHOOTS && !drawing;
	}

	/** The world has been drawn. */
	public static void after(Minecraft client) {
		if (!drawing) return;
		drawing = false;
		canvas.end(client);
		drawn++;
		if (!ready(client)) return;
		if (picture >= 0) keep();
		picture++;
		drawn = 0;
		since = System.nanoTime();
		if (picture == 0) started = since;
		long each = 1_000_000_000L / WISH.rate;
		Clock.on(each);
		paid += each;
		while (paid >= 50_000_000L) {
			paid -= 50_000_000L;
			OWED.incrementAndGet();
		}
		if (picture >= WISH.pictures()) stop(client, false);
	}

	/** Everything that belongs into this picture was there. */
	private static boolean ready(Minecraft client) {
		waits = "";
		if (drawn < (picture == -BEFORE ? 3 : 1)) return false;
		if (OWED.get() > 2) waits = "time";
		else if (!chunks(client)) waits = "chunks";
		else if (!client.levelRenderer.hasRenderedAllSections()) waits = "building";
		else if (!FarWorld.settled()) waits = "far";
		if (waits.isEmpty()) return true;
		// some things never come, like land beyond the border of the world
		return !waits.equals("time") && System.nanoTime() - since > (picture == -BEFORE ? 40_000_000_000L : 4_000_000_000L);
	}

	private static boolean chunks(Minecraft client) {
		int r = client.options.getEffectiveRenderDistance() - 1, x = (int) Math.floor(now[0]) >> 4, z = (int) Math.floor(now[2]) >> 4;
		var source = client.level.getChunkSource();
		for (int dz = -r; dz <= r; dz++) {
			for (int dx = -r; dx <= r; dx++) if (dx * dx + dz * dz <= r * r && !source.hasChunk(x + dx, z + dz)) return false;
		}
		return true;
	}

	private static void keep() {
		ArrayBlockingQueue<byte[]> free = sheets;
		byte[] sheet = free.poll();
		Encoder encoder = coder;
		Mp4 to = file;
		ExecutorService by = writer;
		canvas.read(data -> {
			data.get(0, sheet);
			by.submit(() -> {
				try {
					if (broken == null) {
						Encoder.Written w = encoder.add(sheet, true);
						to.add(w.units(), w.first());
					}
				} catch (Throwable t) {
					broken = t;
				} finally {
					free.add(sheet);
				}
			});
		});
	}

	/** The player goes with the camera, so that the server brings the land around it. */
	private static void stand(LocalPlayer p) {
		double x = now[0], y = now[1] - p.getEyeHeight(), z = now[2];
		p.snapTo(x, y, z, (float) now[3], (float) now[4]);
		p.setDeltaMovement(Vec3.ZERO);
		if (told == null || told.distanceToSqr(x, y, z) > 4) {
			told = new Vec3(x, y, z);
			Stay.tell(p);
		}
	}
}
