package dev.nitrogenium.far;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import static dev.nitrogenium.far.Field.N;

/** Fields as bytes for the disk: neighbouring columns are much alike, so each run is written as the difference to the one before, then squeezed. */
final class Pack {
	private static final byte VERSION = 3;

	private Pack() {
	}

	static byte[] pack(Field f) {
		byte[] raw = new byte[1 + N * N * 2 + f.runs.length * 14];
		int n = 0;
		raw[n++] = VERSION;
		int matter = 0, look = 0, y = 0;
		for (int i = 0; i < N * N; i++) {
			int a = f.start[i], b = f.start[i + 1];
			n = write(raw, n, b - a);
			for (int k = a; k < b; k++) {
				long r = f.runs[k];
				int m = Field.matter(r), l = (int) (r >>> 24) & 255, top = Field.top(r);
				n = write(raw, n, zig(m - matter));
				raw[n++] = (byte) (l ^ look);
				n = write(raw, n, zig(top - y));
				n = write(raw, n, top - Field.bottom(r) << 4 | (int) (r >>> 56) & 15);
				matter = m;
				look = l;
				y = k + 1 < b ? Field.bottom(r) : Field.top(f.runs[a]);
			}
		}
		Deflater d = new Deflater(3);
		try {
			d.setInput(raw, 0, n);
			d.finish();
			ByteArrayOutputStream out = new ByteArrayOutputStream(n / 4 + 64);
			byte[] part = new byte[8192];
			while (!d.finished()) out.write(part, 0, d.deflate(part));
			return out.toByteArray();
		} finally {
			d.end();
		}
	}

	/** Null if it is none of ours. */
	static Field unpack(byte[] data) {
		Inflater inflater = new Inflater();
		try {
			inflater.setInput(data);
			byte[] raw = new byte[Math.max(4096, data.length * 6)];
			int n = 0;
			while (!inflater.finished()) {
				if (n == raw.length) raw = Arrays.copyOf(raw, n * 2);
				int got = inflater.inflate(raw, n, raw.length - n);
				if (got == 0 && (inflater.needsInput() || inflater.needsDictionary())) return null;
				n += got;
			}
			int version = raw[0];
			if (version < 1 || version > VERSION) return null;
			int[] start = new int[N * N + 1], p = {1};
			long[] runs = new long[N * N * 4];
			int matter = 0, look = 0, y = 0, k = 0;
			for (int i = 0; i < N * N; i++) {
				start[i] = k;
				int count = read(raw, p), first = k;
				for (int c = 0; c < count; c++) {
					matter += zag(read(raw, p));
					look ^= raw[p[0]++] & 255;
					int top = y + zag(read(raw, p)), tall = read(raw, p), half = version == 1 ? 0 : version == 2 ? tall & 3 : tall & 15, bottom = top - (version == 1 ? tall : version == 2 ? tall >>> 2 : tall >>> 4);
					if (k == runs.length) runs = Arrays.copyOf(runs, k * 2);
					// up to version 2 light was kept in a few steps
					int lamp = look & 7, sky = look >> 3 & 7;
					if (version < 3) runs[k++] = Field.run(matter, lamp == 0 ? 0 : Math.min(15, lamp * 3 - (lamp < 5 ? 1 : 0)), sky == 7 ? 15 : sky * 2, look >> 6, bottom, top) | (long) half << 56;
					else runs[k++] = Field.run(matter, lamp << 1, sky << 1, look >> 6, bottom, top) | (long) half << 56;
					y = bottom;
				}
				if (count > 0) y = Field.top(runs[first]);
			}
			start[N * N] = k;
			return new Field(start, Arrays.copyOf(runs, k));
		} catch (DataFormatException | IndexOutOfBoundsException e) {
			return null;
		} finally {
			inflater.end();
		}
	}

	private static int zig(int v) {
		return v << 1 ^ v >> 31;
	}

	private static int zag(int v) {
		return v >>> 1 ^ -(v & 1);
	}

	private static int write(byte[] to, int n, int v) {
		while ((v & ~127) != 0) {
			to[n++] = (byte) (v & 127 | 128);
			v >>>= 7;
		}
		to[n++] = (byte) v;
		return n;
	}

	private static int read(byte[] from, int[] at) {
		int v = 0;
		for (int s = 0; ; s += 7) {
			byte b = from[at[0]++];
			v |= (b & 127) << s;
			if (b >= 0) return v;
			if (s > 28) throw new IndexOutOfBoundsException();
		}
	}
}
