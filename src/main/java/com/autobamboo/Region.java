package com.autobamboo;

/** The marked rectangle, inclusive on every side. */
public record Region(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
	public static Region of(int x1, int y1, int z1, int x2, int y2, int z2) {
		return new Region(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
				Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
	}

	public int sizeX() {
		return maxX - minX + 1;
	}

	public int sizeZ() {
		return maxZ - minZ + 1;
	}

	public long area() {
		return (long) sizeX() * sizeZ();
	}
}
