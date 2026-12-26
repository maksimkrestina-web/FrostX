package dev.nitrogenium.film;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/** The file a film lies in: the pictures one after another, then a table that says where each of them is. */
final class Mp4 implements Closeable {
	private interface Inside {
		void write(DataOutputStream to) throws IOException;
	}

	private final RandomAccessFile file;
	private final int width, height, rate;
	private final byte[] sequence, picture;
	private long[] places = new long[256];
	private int[] sizes = new int[256];
	private boolean[] first = new boolean[256];
	private int count;
	private final long data;
	private long at;

	Mp4(Path path, int width, int height, int rate, byte[] sequence, byte[] picture) throws IOException {
		Files.deleteIfExists(path);
		file = new RandomAccessFile(path.toFile(), "rw");
		this.width = width;
		this.height = height;
		this.rate = rate;
		this.sequence = sequence;
		this.picture = picture;
		file.write(box("ftyp", o -> {
			o.writeBytes("isom");
			o.writeInt(512);
			o.writeBytes("isomiso2avc1mp41");
		}));
		data = file.getFilePointer();
		file.writeInt(1);
		file.writeBytes("mdat");
		file.writeLong(0);
		at = file.getFilePointer();
	}

	void add(List<byte[]> units, boolean isFirst) throws IOException {
		int size = 0;
		for (byte[] u : units) size += u.length + 4;
		byte[] all = new byte[size];
		int n = 0;
		for (byte[] u : units) {
			for (int i = 3; i >= 0; i--) all[n++] = (byte) (u.length >>> i * 8);
			System.arraycopy(u, 0, all, n, u.length);
			n += u.length;
		}
		file.write(all);
		if (count == sizes.length) {
			places = Arrays.copyOf(places, count * 2);
			sizes = Arrays.copyOf(sizes, count * 2);
			first = Arrays.copyOf(first, count * 2);
		}
		places[count] = at;
		sizes[count] = size;
		first[count++] = isFirst;
		at += size;
	}

	/** Bytes so far. */
	long size() {
		return at;
	}

	@Override
	public void close() throws IOException {
		try (file) {
			file.write(table());
			file.seek(data + 8);
			file.writeLong(at - data);
		}
	}

	private static byte[] box(String name, Inside in) throws IOException {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream o = new DataOutputStream(bytes);
		o.writeInt(0);
		o.write(name.getBytes(StandardCharsets.US_ASCII));
		in.write(o);
		byte[] b = bytes.toByteArray();
		for (int i = 0; i < 4; i++) b[i] = (byte) (b.length >>> 24 - i * 8);
		return b;
	}

	private static void turn(DataOutputStream o) throws IOException {
		for (int v : new int[]{0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000}) o.writeInt(v);
	}

	private byte[] table() throws IOException {
		int scale = rate * 1000, length = count * 1000, shown = (int) (count * 1000L / rate);
		return box("moov", m -> {
			m.write(box("mvhd", o -> {
				o.writeInt(0);
				o.writeInt(0);
				o.writeInt(0);
				o.writeInt(1000);
				o.writeInt(shown);
				o.writeInt(0x10000);
				o.writeShort(0x100);
				o.write(new byte[10]);
				turn(o);
				o.write(new byte[24]);
				o.writeInt(2);
			}));
			m.write(box("trak", t -> {
				t.write(box("tkhd", o -> {
					o.writeInt(3);
					o.writeInt(0);
					o.writeInt(0);
					o.writeInt(1);
					o.writeInt(0);
					o.writeInt(shown);
					o.write(new byte[16]);
					turn(o);
					o.writeInt(width << 16);
					o.writeInt(height << 16);
				}));
				t.write(box("mdia", d -> {
					d.write(box("mdhd", o -> {
						o.writeInt(0);
						o.writeInt(0);
						o.writeInt(0);
						o.writeInt(scale);
						o.writeInt(length);
						o.writeShort(0x55C4);
						o.writeShort(0);
					}));
					d.write(box("hdlr", o -> {
						o.writeInt(0);
						o.writeInt(0);
						o.writeBytes("vide");
						o.write(new byte[12]);
						o.writeBytes("VideoHandler\0");
					}));
					d.write(box("minf", i -> {
						i.write(box("vmhd", o -> {
							o.writeInt(1);
							o.writeLong(0);
						}));
						i.write(box("dinf", o -> o.write(box("dref", r -> {
							r.writeInt(0);
							r.writeInt(1);
							r.write(box("url ", u -> u.writeInt(1)));
						}))));
						i.write(box("stbl", this::samples));
					}));
				}));
			}));
		});
	}

	private void samples(DataOutputStream s) throws IOException {
		s.write(box("stsd", o -> {
			o.writeInt(0);
			o.writeInt(1);
			o.write(box("avc1", a -> {
				a.write(new byte[6]);
				a.writeShort(1);
				a.write(new byte[16]);
				a.writeShort(width);
				a.writeShort(height);
				a.writeInt(0x480000);
				a.writeInt(0x480000);
				a.writeInt(0);
				a.writeShort(1);
				a.write(new byte[32]);
				a.writeShort(24);
				a.writeShort(-1);
				a.write(box("avcC", c -> {
					c.writeByte(1);
					c.write(sequence, 1, 3);
					c.writeByte(0xFF);
					c.writeByte(0xE1);
					c.writeShort(sequence.length);
					c.write(sequence);
					c.writeByte(1);
					c.writeShort(picture.length);
					c.write(picture);
				}));
				a.write(box("colr", c -> {
					c.writeBytes("nclx");
					c.writeShort(1);
					c.writeShort(1);
					c.writeShort(1);
					c.writeByte(0);
				}));
			}));
		}));
		s.write(box("stts", o -> {
			o.writeInt(0);
			o.writeInt(1);
			o.writeInt(count);
			o.writeInt(1000);
		}));
		s.write(box("stss", o -> {
			int n = 0;
			for (int i = 0; i < count; i++) if (first[i]) n++;
			o.writeInt(0);
			o.writeInt(n);
			for (int i = 0; i < count; i++) if (first[i]) o.writeInt(i + 1);
		}));
		s.write(box("stsc", o -> {
			o.writeInt(0);
			o.writeInt(1);
			o.writeInt(1);
			o.writeInt(1);
			o.writeInt(1);
		}));
		s.write(box("stsz", o -> {
			o.writeInt(0);
			o.writeInt(0);
			o.writeInt(count);
			for (int i = 0; i < count; i++) o.writeInt(sizes[i]);
		}));
		s.write(box("co64", o -> {
			o.writeInt(0);
			o.writeInt(count);
			for (int i = 0; i < count; i++) o.writeLong(places[i]);
		}));
	}
}
