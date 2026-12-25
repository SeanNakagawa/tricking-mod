package com.backflip;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;

// The rundown after a line of three or more tricks: each trick with its points, then the total and a rank.
public final class ComboRecap {
	private static final int SHORTEST = 3; // tricks in a line before it gets a rundown
	private static final int ELITE = 550; // points for a trick to get the big sound
	private static final int HOLD = 6000, FADE = 500; // milliseconds, after the rank lands
	private static final int MOST_ROWS = 10;

	private enum Rank {
		X("X", 0, 0xFF7F88), MID("Mid", 400, 0xC4D0E6), EPIC("Epic", 900, 0xC795FF),
		LEGENDARY("Legendary", 1800, 0xFFB43A), MYTHIC("Mythic", 3400, 0xFF70B5), SHOSEI("Shosei", 6500, 0x7FF6FF);

		final String label;
		final int from, color;

		Rank(String label, int from, int color) {
			this.label = label;
			this.from = from;
			this.color = color;
		}
	}

	public enum Landing { CLEAN, SLOPPY, CRASHED }

	private record Trick(String name, int points, Landing landing) {
	}

	private record Row(String name, String note, int points, boolean crashed, boolean elite, int time) {
	}

	private record Cue(int time, String sound, float pitch) {
	}

	private final List<Trick> line = new ArrayList<>();

	// What's on screen
	private final List<Row> rows = new ArrayList<>();
	private final List<Cue> cues = new ArrayList<>();
	private int hidden; // tricks that didn't fit
	private int linked, total, multiplierTime, countTime, rankTime;
	private double multiplier;
	private Rank rank;
	private float clock = -1, step = 50;

	/** Points for a flip: more flips, twists and shapes are worth more. */
	public static int flipPoints(boolean oneLeg, int flips, int twists, int shapes) {
		return (oneLeg ? 120 : 100) + 350 * (Math.max(1, flips) - 1) + 60 * twists * (twists + 1) + 60 * shapes;
	}

	public void add(String name, int points, Landing landing) {
		line.add(new Trick(name, points, landing));
	}

	public boolean isOpen() {
		return !line.isEmpty();
	}

	public void reset() {
		line.clear();
		clock = -1;
	}

	/** The line is over, landed or not. */
	public void finish() {
		if (line.size() < SHORTEST) {
			line.clear();
			return;
		}
		rows.clear();
		cues.clear();
		Set<String> seen = new HashSet<>();
		int[] scale = {0, 2, 4, 7, 9, 12};
		int sum = 0;
		int time = 550; // lets the landing sound clear first
		cues.add(new Cue(300, "open", 1));
		hidden = Math.max(0, line.size() - MOST_ROWS);
		for (int i = 0; i < line.size(); i++) {
			Trick trick = line.get(i);
			int points = trick.points;
			String note = "";
			if (!seen.add(trick.name)) {
				points = Math.round(points / 2F);
				note = " (repeat)";
			}
			boolean crashed = trick.landing == Landing.CRASHED;
			if (crashed) {
				points = Math.round(points / 4F);
				note = " (crashed)";
			} else if (trick.landing == Landing.SLOPPY) {
				points = Math.round(points / 2F);
				note = " (sloppy)";
			}
			sum += points;
			if (i < hidden) {
				continue; // still counts
			}
			boolean elite = note.isEmpty() && trick.points >= ELITE;
			rows.add(new Row(trick.name, note, points, crashed, elite, time));
			cues.add(new Cue(time, crashed ? "crash" : elite ? "elite" : "trick",
					crashed ? 1 : (float) Math.pow(2, scale[Math.min(rows.size() - 1, scale.length - 1)] / 12.0)));
			time += elite ? 450 : crashed ? 400 : 250;
		}
		linked = line.size();
		multiplier = Math.min(2, 1 + 0.1 * (linked - 1));
		total = (int) Math.round(sum * multiplier);
		rank = Rank.X;
		for (Rank option : Rank.values()) {
			if (total >= option.from) {
				rank = option;
			}
		}
		multiplierTime = time + 50;
		countTime = multiplierTime + 250;
		rankTime = countTime + 700;
		cues.add(new Cue(countTime, "count", 1));
		cues.add(new Cue(rankTime, rank.ordinal() >= Rank.MYTHIC.ordinal() ? "whack_slam" : "whack_pad", 1));
		cues.add(new Cue(rankTime, "rank_" + rank.name().toLowerCase(java.util.Locale.ROOT), 1));
		line.clear();
		clock = 0;
	}

	/** Once per game tick. Runs on real time, even while the world is slowed down. */
	public void tick(Minecraft client, float ticksPerSecond) {
		if (clock < 0) {
			return;
		}
		step = 1000 / Math.max(1, ticksPerSecond);
		float before = clock;
		clock += step;
		for (Cue cue : cues) {
			if (cue.time >= before && cue.time < clock) {
				SoundEvent sound = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("backflip", cue.sound));
				client.getSoundManager().play(SimpleSoundInstance.forUI(sound, cue.pitch, 1));
			}
		}
		if (clock > rankTime + HOLD + FADE) {
			clock = -1;
		}
	}

	public void draw(GuiGraphicsExtractor graphics, Minecraft client, LocalPlayer player, float partial) {
		if (clock < 0) {
			return;
		}
		float now = clock + partial * step;
		float open = (now - 300) / 250;
		if (open <= 0) {
			return;
		}
		int alpha = Math.round(255 * Math.min(1, 1 - (now - rankTime - HOLD) / FADE));
		if (alpha < 10) {
			return;
		}
		Font font = client.font;
		int width = 150;
		for (Row row : rows) {
			width = Math.max(width, font.width(row.name + row.note) + font.width(number(row.points)) + 28);
		}
		width = Math.min(width, graphics.guiWidth() / 2);
		int height = 16 + 11 * rows.size() + (hidden > 0 ? 11 : 0) + 32 + 32;
		int left = graphics.guiWidth() - width - 8;
		int top = player.getActiveEffects().isEmpty() ? 8 : 34; // below the effect icons
		top = Math.max(2, Math.min(top, graphics.guiHeight() - height - 4));

		// The whole box shakes when the rank lands
		float hit = now - rankTime;
		if (hit >= 0 && hit < 280) {
			float left280 = 1 - hit / 280;
			left += Math.round(Math.sin(hit / 22) * 5 * left280);
			top += Math.round(Math.cos(hit / 17) * 3 * left280);
		}
		int shownHeight = Math.round(height * Math.min(1, open));
		graphics.fill(left - 1, top - 1, left + width + 1, top + shownHeight + 1, color(0x6FA0FF, alpha));
		graphics.fill(left, top, left + width, top + shownHeight, color(0x0A1430, alpha));
		if (open < 1) {
			return;
		}

		int right = left + width - 8;
		int y = top + 7;
		if (hidden > 0) {
			text(graphics, font, "+ " + hidden + " more before these", left + 8, y, 0xB9C8EE, alpha, false);
			y += 11;
		}
		for (Row row : rows) {
			float age = now - row.time;
			if (age >= 0) {
				if (row.elite && age < 500) {
					graphics.fill(left + 3, y - 2, left + width - 3, y + 9, color(0xFFD84A, Math.round(alpha * (1 - age / 500))));
				}
				int slide = Math.round(12 * Math.max(0, 1 - age / 160));
				String points = number(row.points);
				int room = width - 24 - font.width(points) - font.width(row.note);
				String name = row.name;
				while (name.length() > 4 && font.width(name) > room) {
					name = name.substring(0, name.length() - (name.endsWith("...") ? 4 : 1)) + "...";
				}
				text(graphics, font, name, left + 8 + slide, y, row.crashed ? 0xFF8D93 : row.elite ? 0xFFE89A : 0xFFFFFF, alpha, false);
				text(graphics, font, row.note, left + 8 + slide + font.width(name), y, row.crashed ? 0xFF8D93 : 0xB9C8EE, alpha, false);
				text(graphics, font, points, right - font.width(points) + slide, y, 0xFFD84A, alpha, false);
			}
			y += 11;
		}
		for (int x = left + 8; x < right; x += 6) {
			graphics.fill(x, y + 1, Math.min(right, x + 4), y + 2, color(0x6FA0FF, alpha * 5 / 8));
		}
		y += 6;
		if (now >= multiplierTime) {
			String times = (int) multiplier + "." + (int) Math.round(multiplier * 10) % 10;
			text(graphics, font, "x" + times + " for " + linked + " linked", left + 8, y, 0xB9C8EE, alpha, false);
		}
		y += 11;
		if (now >= countTime) {
			String count = number(Math.round(total * Math.min(1, (now - countTime) / 700)));
			text(graphics, font, "Total", left + 8, y, 0xFFFFFF, alpha, true);
			text(graphics, font, count, right - font.width(count) - count.length(), y, 0xFFD84A, alpha, true);
		}
		y += 15;
		if (hit >= 0) {
			float scale = 1 + 2.4F * Math.max(0, 1 - hit / 200);
			int half = (font.width(rank.label) + rank.label.length()) / 2;
			graphics.pose().pushMatrix();
			graphics.pose().translate(left + width / 2F, y + 14);
			graphics.pose().rotate((float) Math.toRadians(-5));
			graphics.pose().scale(scale, scale);
			graphics.fill(-2 * half - 8, -11, 2 * half + 8, 11, color(rank.color, alpha));
			graphics.fill(-2 * half - 6, -9, 2 * half + 6, 9, color(0x0A1430, alpha));
			graphics.pose().scale(2, 2);
			text(graphics, font, rank.label, -half, -4, rank.color, alpha, true);
			graphics.pose().popMatrix();
		}
	}

	private static void text(GuiGraphicsExtractor graphics, Font font, String text, int x, int y, int rgb, int alpha, boolean bold) {
		if (!bold) {
			graphics.text(font, text, x, y, color(rgb, alpha), true);
			return;
		}
		// Each letter twice, a pixel apart, with a pixel more room between letters
		for (int i = 0; i < text.length(); i++) {
			String letter = text.substring(i, i + 1);
			graphics.text(font, letter, x + 1, y, color(rgb, alpha), true);
			graphics.text(font, letter, x, y, color(rgb, alpha), false);
			x += font.width(letter) + 1;
		}
	}

	private static int color(int rgb, int alpha) {
		return Math.max(0, Math.min(255, alpha)) << 24 | rgb;
	}

	private static String number(int value) {
		return String.format(java.util.Locale.ROOT, "%,d", value);
	}
}
