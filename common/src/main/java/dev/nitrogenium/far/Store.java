package dev.nitrogenium.far;

import dev.nitrogenium.Nitrogenium;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The explored world of one dimension: fields of all levels, on disk and, those used lately, in memory. Any thread may read;
 * only one writes ({@link Far}'s).
 */
final class Store implements AutoCloseable {
	/** One column of the last level is 256 blocks wide. */
	static final int LEVELS = 9;
	private static final int OPEN = 24;
	/** What the coarser levels did not know yet when the world was left. */
	private static final String LATER = "later.txt";

	private final Path folder;
	private final int kept;
	private final LinkedHashMap<Long, Field> fields = new LinkedHashMap<>(256, 0.75f, true);
	private final LinkedHashMap<Long, RegionFile> files = new LinkedHashMap<>(32, 0.75f, true);
	/** Changed, not yet on the disk; changed, the level above does not know yet: which quarters. */
	private final Set<Long> unsaved = new HashSet<>();
	private final Map<Long, Integer> news = new HashMap<>();
	private final Coarser coarser = new Coarser();
	/** In {@link News#mask}: nothing was known there before. */
	static final int FRESH = 1 << 16;

	/** A field has changed; at level 0 which of its chunks, a bit for each. */
	record News(long key, int mask) {
	}

	/** Everything that has changed, for those who draw it. */
	final ConcurrentLinkedQueue<News> changed = new ConcurrentLinkedQueue<>();
	private boolean broken, closed;

	/** @param folder where it is kept, null: only in memory; @param kept fields in memory */
	Store(Path folder, int kept) {
		this.folder = folder;
		this.kept = kept;
		if (folder == null || !Files.exists(folder.resolve(LATER))) return;
		try {
			for (String line : Files.readAllLines(folder.resolve(LATER))) {
				int space = line.indexOf(' ');
				news.put(Long.parseLong(line.substring(0, space)), Integer.parseInt(line.substring(space + 1)));
			}
			Files.delete(folder.resolve(LATER));
		} catch (IOException | RuntimeException e) {
			Nitrogenium.LOGGER.warn("[Nitrogenium] {} cannot be read", folder.resolve(LATER), e);
		}
	}

	static long key(int level, int x, int z) {
		return (long) level << 60 | (x & 0x3fffffffL) << 30 | z & 0x3fffffffL;
	}

	static int level(long key) {
		return (int) (key >>> 60);
	}

	static int x(long key) {
		return (int) (key >> 28) >> 2;
	}

	static int z(long key) {
		return (int) key << 2 >> 2;
	}

	/** Never null; {@link Field#EMPTY} where nothing is known. */
	Field get(int level, int x, int z) {
		long key = key(level, x, z);
		synchronized (this) {
			Field f = fields.get(key);
			if (f != null) return f;
		}
		Field read = read(level, x, z);
		synchronized (this) {
			Field f = fields.get(key);
			if (f != null) return f;
			fields.put(key, read);
			trim();
			return read;
		}
	}

	private Field read(int level, int x, int z) {
		RegionFile r = file(level, x, z, false);
		if (r == null) return Field.EMPTY;
		try {
			byte[] data = r.read(index(x, z));
			Field f = data == null ? null : Pack.unpack(data);
			return f == null ? Field.EMPTY : f;
		} catch (IOException e) {
			if (!closed) complain(e);
			return Field.EMPTY;
		}
	}

	private void trim() {
		if (fields.size() <= kept) return;
		for (var i = fields.keySet().iterator(); fields.size() > kept && i.hasNext(); ) {
			long k = i.next();
			if (!unsaved.contains(k) && !news.containsKey(k)) i.remove();
		}
	}

	private static int index(int x, int z) {
		return (z & RegionFile.SIDE - 1) * RegionFile.SIDE + (x & RegionFile.SIDE - 1);
	}

	private synchronized RegionFile file(int level, int x, int z, boolean make) {
		if (folder == null || broken || closed) return null;
		int rx = x >> 4, rz = z >> 4;
		long key = key(level, rx, rz);
		RegionFile r = files.get(key);
		if (r != null) return r;
		Path p = folder.resolve(level + "." + rx + "." + rz + ".far");
		try {
			if (!make && !Files.exists(p)) return null;
			Files.createDirectories(folder);
			files.put(key, r = new RegionFile(p));
			if (files.size() > OPEN) {
				var i = files.entrySet().iterator();
				RegionFile old = i.next().getValue();
				i.remove();
				old.close();
			}
			return r;
		} catch (IOException e) {
			complain(e);
			return null;
		}
	}

	private void complain(IOException e) {
		if (!broken) Nitrogenium.LOGGER.warn("[Nitrogenium] The explored world cannot be kept in {}", folder, e);
		broken = true;
	}

	/** New columns of a field of level 0. Writing thread. */
	void put(int x, int z, int x0, int z0, Field.Columns c) {
		Field old = get(0, x, z), f = old.with(x0, z0, c);
		if (f != old) set(0, x, z, f, 1 << (z0 >> 5) * 2 + (x0 >> 5), 1 << (z0 >> 4) * 4 + (x0 >> 4) | (old.isEmpty() ? FRESH : 0));
	}

	private void set(int level, int x, int z, Field f, int quarters, int mask) {
		long key = key(level, x, z);
		synchronized (this) {
			fields.put(key, f);
			unsaved.add(key);
			if (level < LEVELS - 1) news.merge(key, quarters, (a, b) -> a | b);
		}
		changed.add(new News(key, mask));
	}

	/** Tells the levels above what has changed. Writing thread. False if colours are missing: once more later. */
	boolean spread(Coarser.Colours colours, java.util.function.Predicate<Field> known) {
		boolean all = true;
		for (int level = 0; level < LEVELS - 1; level++) {
			Map<Long, List<Long>> parents = new HashMap<>();
			synchronized (this) {
				for (long k : news.keySet()) if (level(k) == level) parents.computeIfAbsent(key(level + 1, x(k) >> 1, z(k) >> 1), p -> new ArrayList<>(4)).add(k);
			}
			for (var e : parents.entrySet()) {
				int px = x(e.getKey()), pz = z(e.getKey()), quarters = 0;
				Field parent = get(level + 1, px, pz), was = parent;
				for (long k : e.getValue()) {
					Field f = get(level, x(k), z(k));
					if (level == 0 && !known.test(f)) {
						all = false;
						continue;
					}
					synchronized (this) {
						news.remove(k);
					}
					int qx = x(k) & 1, qz = z(k) & 1;
					parent = parent.with(qx << 5, qz << 5, coarser.quarter(f, level, colours));
					quarters |= 1 << qz * 2 + qx;
				}
				if (parent != was) set(level + 1, px, pz, parent, quarters, was.isEmpty() ? FRESH : 0);
			}
		}
		return all;
	}

	/** Writes what is not on the disk yet, at most so many fields. Writing thread. */
	int save(int most) {
		List<Long> some = new ArrayList<>();
		synchronized (this) {
			if (folder == null || broken) {
				unsaved.clear();
				return 0;
			}
			for (long k : unsaved) {
				if (some.size() == most) break;
				some.add(k);
			}
		}
		for (long k : some) {
			Field f;
			synchronized (this) {
				f = fields.get(k);
				unsaved.remove(k);
			}
			RegionFile r = f == null ? null : file(level(k), x(k), z(k), true);
			if (r == null) continue;
			try {
				r.write(index(x(k), z(k)), Pack.pack(f));
			} catch (IOException e) {
				complain(e);
				return 0;
			}
		}
		synchronized (this) {
			trim();
			return unsaved.size();
		}
	}

	synchronized String state() {
		long runs = 0;
		for (Field f : fields.values()) runs += f.runs.length;
		return fields.size() + " fields, " + runs + " runs, " + unsaved.size() + " unsaved";
	}

	@Override
	public void close() {
		while (save(256) > 0) ;
		synchronized (this) {
			closed = true;
			if (folder != null && !broken && !news.isEmpty()) {
				StringBuilder b = new StringBuilder();
				news.forEach((k, q) -> b.append(k).append(' ').append(q).append('\n'));
				try {
					Files.writeString(folder.resolve(LATER), b);
				} catch (IOException e) {
					complain(e);
				}
			}
			for (RegionFile r : files.values()) {
				try {
					r.close();
				} catch (IOException ignored) {
					// everything has been written
				}
			}
			files.clear();
		}
	}
}
