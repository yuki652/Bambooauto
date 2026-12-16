package com.autobamboo;

/** One column of the region. {@code y} is the soil block the bamboo goes on top of. */
public record Cell(int x, int y, int z, Status status) {
	public enum Status {
		/** Plantable and still empty: this is what gets highlighted. */
		PENDING,
		/** Bamboo is already there. */
		PLANTED,
		/** Not plantable (stone, water, something on top...). */
		BLOCKED,
		/** Chunk not loaded yet. */
		UNKNOWN
	}
}
