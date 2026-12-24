package dev.nitrogenium.far;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.BitSet;
import java.util.zip.CRC32;

/**
 * 16 by 16 fields in one file. In front a table with place and length of each, then the fields in pieces of 256 bytes. A
 * field is written to a free place first and the table changed afterwards: if the game is killed in between, the old one is
 * still there. Every field carries a checksum; a damaged one counts as missing.
 */
final class RegionFile implements AutoCloseable {
	static final int SIDE = 16;
	private static final int PIECE = 256, HEAD = SIDE * SIDE * 8, FIRST = HEAD / PIECE;

	private final FileChannel file;
	private final int[] place = new int[SIDE * SIDE], length = new int[SIDE * SIDE];
	private final BitSet used = new BitSet();

	RegionFile(Path path) throws IOException {
		file = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.READ, StandardOpenOption.WRITE);
		ByteBuffer head = ByteBuffer.allocate(HEAD);
		while (head.hasRemaining() && file.read(head, head.position()) > 0) ;
		used.set(0, FIRST);
		long size = file.size();
		for (int i = 0; i < place.length; i++) {
			int p = head.getInt(i * 8), n = head.getInt(i * 8 + 4);
			if (p < FIRST || n <= 0 || (long) p * PIECE + n > size) continue;
			int pieces = pieces(n);
			int taken = used.nextSetBit(p);
			if (taken >= 0 && taken < p + pieces) continue;
			place[i] = p;
			length[i] = n;
			used.set(p, p + pieces);
		}
	}

	private static int pieces(int bytes) {
		return (bytes + PIECE - 1) / PIECE;
	}

	synchronized boolean has(int i) {
		return length[i] != 0;
	}

	/** Null if it is not there. */
	synchronized byte[] read(int i) throws IOException {
		if (length[i] == 0) return null;
		ByteBuffer b = ByteBuffer.allocate(length[i]);
		long at = (long) place[i] * PIECE;
		while (b.hasRemaining()) if (file.read(b, at + b.position()) <= 0) return null;
		int sum = b.getInt(0);
		byte[] data = new byte[length[i] - 4];
		b.get(4, data);
		return sum(data) == sum ? data : null;
	}

	synchronized void write(int i, byte[] data) throws IOException {
		int n = data.length + 4, pieces = pieces(n), p = FIRST;
		while (true) { // the first gap that is large enough
			p = used.nextClearBit(p);
			int next = used.nextSetBit(p);
			if (next < 0 || next - p >= pieces) break;
			p = next;
		}
		ByteBuffer b = ByteBuffer.allocate(pieces * PIECE);
		b.putInt(sum(data)).put(data).clear();
		long at = (long) p * PIECE;
		while (b.hasRemaining()) file.write(b, at + b.position());
		ByteBuffer entry = ByteBuffer.allocate(8).putInt(p).putInt(n).flip();
		file.write(entry, i * 8L);
		if (length[i] != 0) used.clear(place[i], place[i] + pieces(length[i]));
		used.set(p, p + pieces);
		place[i] = p;
		length[i] = n;
	}

	private static int sum(byte[] data) {
		CRC32 c = new CRC32();
		c.update(data);
		return (int) c.getValue();
	}

	@Override
	public synchronized void close() throws IOException {
		file.close();
	}
}
