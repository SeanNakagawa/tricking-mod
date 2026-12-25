# Tricking Mod

Martial arts tricking for Minecraft Java 26.3 (Fabric): flips, twists, corks, kicks, setups, trampolines, and combos with points and ranks.

## Play it

You need [Fabric Loader](https://fabricmc.net/use/installer/) 0.20.1 or newer for Minecraft 26.3. Put these in your mods folder:

1. [tricking-mod.jar](https://github.com/SeanNakagawa/tricking-mod/releases/latest/download/tricking-mod.jar)
2. Fabric API for 26.3
3. Player Animation Library for 26.3 (1.3.1 or newer)

Make a Creative world and press F5, then B to back flip. The blocks and items are in the Tricking Mod creative tab.

## Run it from the source (Windows)

1. Install JDK 25 (Temurin) and enable "Set JAVA_HOME" in the installer.
2. On this page, click Code, then Download ZIP, and extract it.
3. Double-click run.bat. The first launch takes a while.

run.bat gets the newest version from here before every launch. Your worlds stay as they are, but changes
you make to the mod's own files are replaced. To work on the code, use git clone instead, which turns that off.

## All controls

All of these are under Tricking in the controls menu.

- Sprint + V: round off. Sprint + H: touchdown raiz. Sprint + N: scoot.
- At the beat timer (press on gold): B takes off. G does a back handspring (off two feet) or a gainer switch (off one),
  which adds height to the flip after it: 35% for a perfect press, 10% for a good one. Only the best counts.
- B: back flip (sprinting: swing gainer). Z: front flip. In the air, hold R to twist, C to add a flip.
- Shapes, tapped or held mid flip: left click shuriken, right click swipe, X X-out, D D-leg, S cobra.
- Kicks: sprint and press R with no flip. Hold R to keep twisting. Left click throws a left hook, right click
  a right round, and you can throw several in one jump. On the blue beat timer, B or G swings out of the landing.
- The mouse only moves the camera during a trick, and clicks don't break or place blocks.
- Landing in complete (any twist, a kick or a back flip) gives you a blue beat timer: B swings through, G goes into a gainer switch.
- A gainer with no twist, or a trick that ends on a swipe, can't swing. The beat timer is green: V goes into a round off and the
  combo carries on. Swipe first and then twist, and it's a snapu, which lands in complete.
- W in the air: open up.
- Trampoline: hold B to stay tucked and keep flipping, let go as your feet come under you.
- J: first person spin on/off. K: slow motion on/off (your own worlds only).

## Combos and points

Three or more linked tricks get a rundown when the line ends, landed or not.

- Flip 100, off one leg 120, gainer switch 150. Each extra flip +350. 1, 2, 3 or 4 twists +120, 360, 720, 1,200. Each shape +60. A round off inside a combo 60.
- Kicks: tornado 80, cheat 720 150, cheat 900 260, each extra kick +120. Just twisting: 20 per half turn.
- Each trick after the first adds 10% to the total, up to double. Repeats and sloppy landings are half, crashes a quarter.
- Ranks: X, Mid 400, Epic 900, Legendary 1,800, Mythic 3,400, Shosei 6,500. Tricks worth 550 or more are elite.
- All of this is at the top of ComboRecap.java.

## Blocks and items (Tricking Mod creative tab)

- Trampoline: 5x5, goes down in front of you. Bounces build up to 30 blocks. Sneak to stop.
- Energy Drink: Height for 2 minutes, one more block per level on every flip.
- Spring floors in every wool color.

## Tools

- tools/preview/index.html is the page the new moves were designed in. The files in assets/backflip/clips come from it.
