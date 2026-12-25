package com.backflip;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

// A ready made movement, four frames to a tick. The files come from tools/preview, which is the
// page the moves were designed in, so the game plays exactly what was approved there.
public final class Clip {
	public static final Clip SCOOT = load("scoot");
	public static final Clip HANDSPRING = load("handspring");
	public static final Clip GAINER_SWITCH = load("gainer_switch");

	/** x, y, z in model pixels, then the body's rotation, then the pose (see TrickAnimation). */
	public static final int CHANNELS = 21; // clips don't use the elbows
	public static final int COLUMNS = 7 + CHANNELS;
	private static final int PER_TICK = 4;

	private final float[][] frames;

	private Clip(float[][] frames) {
		this.frames = frames;
	}

	public void sample(float tick, float[] out) {
		float at = Math.max(0, Math.min(frames.length - 1.001F, tick * PER_TICK));
		int i = (int) at;
		float part = at - i;
		for (int c = 0; c < COLUMNS; c++) {
			out[c] = frames[i][c] + (frames[i + 1][c] - frames[i][c]) * part;
		}
	}

	/** Blocks moved forward during the tick that starts here. */
	public double travel(int tick) {
		int from = Math.min(frames.length - 1, tick * PER_TICK);
		int to = Math.min(frames.length - 1, from + PER_TICK);
		return (frames[from][2] - frames[to][2]) / 16 * 0.9375;
	}

	private static Clip load(String name) {
		String path = "/assets/backflip/clips/" + name + ".txt";
		try (InputStream in = Clip.class.getResourceAsStream(path)) {
			if (in == null) {
				throw new IOException("missing " + path);
			}
			List<float[]> rows = new ArrayList<>();
			BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
			for (String line = reader.readLine(); line != null; line = reader.readLine()) {
				if (line.isBlank() || line.startsWith("#")) {
					continue;
				}
				String[] parts = line.trim().split("\\s+");
				if (parts.length != COLUMNS) {
					throw new IOException(path + " has a row of " + parts.length + " numbers, expected " + COLUMNS);
				}
				float[] row = new float[COLUMNS];
				for (int c = 0; c < COLUMNS; c++) {
					row[c] = Float.parseFloat(parts[c]);
				}
				rows.add(row);
			}
			return new Clip(rows.toArray(new float[0][]));
		} catch (IOException e) {
			throw new IllegalStateException("Could not load a tricking animation", e);
		}
	}
}
