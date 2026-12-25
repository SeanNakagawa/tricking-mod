package com.backflip;

import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;

// Slows the whole world down, using the same tick rate as the /tick command.
// Only in your own world: on a server, or opened to LAN, everyone else would slow down too.
public final class SlowMotion {
	private static final float EASE = 0.3F; // how much of the change happens each tick

	public static boolean enabled = true;
	private static boolean active;
	private static float normalRate = 20;
	private static int restTicks = 100; // since the last slow moment ended
	private static float speed = 1; // 1 is normal, 0.4 is slow

	private SlowMotion() {
	}

	/** Once per game tick. wanted is how fast the world should run, 1 for normal. */
	public static void tick(Minecraft client, float wanted) {
		IntegratedServer server = client.getSingleplayerServer();
		if (client.level == null || server == null) {
			active = false;
			speed = 1;
			return;
		}
		if (!enabled || server.isPublished()) {
			wanted = 1;
		}
		if (!active) {
			restTicks++;
			if (wanted >= 1) {
				return;
			}
			// Keep any rate set with /tick. Right after a slow moment the old rate can still be
			// on its way back from the server, so don't read it then.
			if (restTicks > 40) {
				normalRate = client.level.tickRateManager().tickrate();
			}
			restTicks = 0;
			active = true;
		}
		speed += Math.max(-EASE, Math.min(EASE, wanted - speed));
		if (speed >= 0.999F) {
			speed = 1;
			active = false;
			restTicks = 0;
		}
		apply(client, server, Math.max(1, normalRate * speed));
	}

	private static void apply(Minecraft client, IntegratedServer server, float rate) {
		if (Math.abs(client.level.tickRateManager().tickrate() - rate) < 0.01F) {
			return;
		}
		client.level.tickRateManager().setTickRate(rate);
		server.execute(() -> server.tickRateManager().setTickRate(rate));
	}

	/** 0 at normal speed, 1 when nearly stopped. For the screen effect. */
	public static float depth() {
		return 1 - speed;
	}
}
