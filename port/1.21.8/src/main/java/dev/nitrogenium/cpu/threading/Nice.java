package dev.nitrogenium.cpu.threading;

import com.sun.jna.Library;
import com.sun.jna.Native;
import dev.nitrogenium.Nitrogenium;
import dev.nitrogenium.config.NitrogeniumConfig;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * The picture first. While land is generated all cores are busy, and on Linux and Android the priorities a Java program gives its
 * threads mean nothing to the system: the thread that draws waits in line behind those that make chunks nobody sees yet. Here the
 * system is told itself (setpriority) which threads can wait; where nothing competes for the cores nothing changes.
 */
public final class Nice {
	/** The C library. */
	public interface C extends Library {
		int setpriority(int which, int who, int nice);
	}

	private static final Path TASKS = Path.of("/proc/self/task");
	private static final Map<Integer, Integer> SET = new HashMap<>();
	private static volatile int count;
	private static C c;
	private static boolean started, android, noLibrary;

	private Nice() {
	}

	/** Client thread, once the game runs. */
	public static void start(boolean onAndroid) {
		if (started || !Files.isDirectory(TASKS)) return;
		started = true;
		android = onAndroid;
		Thread t = new Thread(Nice::run, "Nitrogenium order");
		t.setDaemon(true);
		t.start();
	}

	/** Threads that have been given another place in line (tests, the report). */
	public static int count() {
		return count;
	}

	private static void run() {
		try {
			for (int round = 0; ; round++) {
				look(NitrogeniumConfig.get().pictureFirst);
				Thread.sleep(round < 20 ? 3000 : 12_000);
			}
		} catch (InterruptedException e) {
			// the game ends
		} catch (Throwable e) {
			Nitrogenium.LOGGER.info("[Nitrogenium] The order of the threads stays the system's: {}", e.toString());
		}
	}

	/** How far back a thread of that name stands in line: 0 as usual, up to 19; below 0 further in front. The system knows 15 letters. */
	static int place(String name, boolean android) {
		if (name.startsWith("Render thread")) return android ? -8 : 0; // only Android lets a program ask for that
		if (name.startsWith("Worker-Main")) return 8;
		if (name.startsWith("Nitrogenium far") || name.startsWith("Nitrogenium map")) return 12;
		if (name.startsWith("Nitrogenium bui")) return 5;
		if (name.startsWith("IO-Worker") || name.startsWith("Download-")) return 6;
		if (name.startsWith("C2 CompilerThre") || name.startsWith("C1 CompilerThre")) return 3;
		return 0;
	}

	private static void look(boolean wanted) throws IOException {
		Set<Integer> there = new HashSet<>();
		try (DirectoryStream<Path> all = Files.newDirectoryStream(TASKS)) {
			for (Path p : all) {
				int id = Integer.parseInt(p.getFileName().toString());
				there.add(id);
				Integer was = SET.get(id);
				if (was != null && wanted) continue;
				String name;
				try {
					name = Files.readString(p.resolve("comm")).trim();
				} catch (IOException e) { // it has just ended
					continue;
				}
				int place = wanted ? place(name, android) : 0;
				if (was == null && place == 0) {
					if (wanted) SET.put(id, 0);
					continue;
				}
				if (was != null && was == place) continue;
				if (give(id, place)) SET.put(id, place);
			}
		}
		SET.keySet().retainAll(there);
		if (!wanted) SET.clear();
		int n = 0;
		for (int v : SET.values()) if (v != 0) n++;
		count = n;
	}

	private static boolean give(int id, int place) {
		if (!noLibrary) {
			try {
				if (c == null) c = Native.load("c", C.class);
				c.setpriority(0, id, place);
				return true;
			} catch (Throwable e) { // no library for calling libraries here
				noLibrary = true;
			}
		}
		// the same with the system's own program
		try {
			Process p = new ProcessBuilder("renice", "-n", Integer.toString(place), "-p", Integer.toString(id)).redirectErrorStream(true).start();
			p.getInputStream().close();
			if (!p.waitFor(2, TimeUnit.SECONDS)) p.destroy();
			return true;
		} catch (IOException e) {
			throw new IllegalStateException("neither setpriority nor renice", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}
}
