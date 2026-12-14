# CheatClip (Fabric, Minecraft 1.21.11, client-side only)

Watches nearby players for suspicious combat behaviour and, when it flags one, saves the last
30 seconds (plus 2 s aftermath) as a clip using only the mod's own built-in recorder.
It only reads what the server already sends you. It never sends packets or changes gameplay.

## Build

Needs JDK 21.

    ./gradlew build          (Windows: gradlew.bat build)

The mod jar ends up in `build/libs/cheatclip-1.0.0.jar` (not the `-sources` one).
Put it in your `mods` folder together with Fabric API. To test from the project: `./gradlew runClient`.

This project was written without being able to compile it against Minecraft, so the first
build may show a few compile errors from Minecraft API names. Send the error output back and they are quick to fix.

## Replay clips (default) and video clips

Clips are **replays**, like Flashback: the mod keeps the last 30 s of what happened around you (where every player and mob was
every tick, where they looked, what they held, swings, hits with their exact reach, totem pops, deaths, and every
detector flag with the time it happened) plus a coarse block map of the area. This costs almost nothing while you play: no screen
capture, no video encoding. Open a clip with **Play** to get a free-camera viewer:

- **View:** their eyes (exactly what the suspect was aiming at), follow (third person), or free camera. `V` cycles.
- **Move:** `W A S D`, `E`/`Q` up/down, `Shift` fast, drag the mouse to look, wheel to zoom in follow mode.
- **Time:** `Space` pause, `Left`/`Right` +-5 s, click the bar, speed 0.25x to 4x, coloured ticks on the bar mark flags and hits.
- **Players:** `Tab` / `<` `>` switch whose view you follow. Aim rays show where each player was looking; the on-screen feed lists
  recent hits ("X hit Y (reach 3.41)") and flags ("KillAura: ...") at the moment they happened.

The viewer draws with its own small software renderer on a background thread (blocky players and terrain in map colours, no
textures or particles), so it never lags the game and needs nothing from the game's renderer. It is a reconstruction for checking
behaviour, not a pixel-exact replay. If you prefer real footage, switch **Recording** to **Video** in the menu: it records the
screen as before (AVI, 480p/15 fps by default). Both kinds appear in the same clip list.

## Use

- **CheatClip** and **Autoclip** buttons on the title screen (CheatClip top-left, Autoclip top-right) and on the pause menu
  (both on one row at the top middle). `[` also opens the CheatClip menu.
- Recording settings are **general**: quality preset, resolution, FPS, video quality and clip length are one set of
  settings used by CheatClip clips, Autoclip clips and manual clips. They are shown in both menus and change together.
  There is no master "enable clipping" switch any more; each feature has its own switch (CheatClip detection in the
  Detection menu, Autoclip and the manual key in the Autoclip menu). The recorder runs while any of them is on.
- **CheatClip** clips players who look like they are cheating (see below). Below the settings: saved clips with Play / Delete.
- **Autoclip** clips *your* good moments, automatically. In the Autoclip menu, "What to clip" lets you switch on/off and tune:
  - killing a player (also double / triple kills), and a clutch kill when you are at or below N hearts
  - a sword combo of more than N hits (default more than 5) that the opponent does not interrupt
  - a crit chain (default 3 crits in a row)
  - an opponent's totem pop (after you hit them; 1 to 3 pops needed)
  - a mace smash after a fall of N or more blocks
  - a pause between clips (default 10 s). Kills ignore it so every kill is clipped, but one kill never gives two clips.
- **Manual clip:** press the key (default `\`) to save the last 30 s (the shared clip length). Change the key in
  Options > Controls > Key Binds > CheatClip. The Autoclip menu also has a "Clip the last 30s now" button.
- Clips: `.minecraft/cheatclips/*.avi` (plays in VLC etc.) plus a small `.json` describing it.
- Settings file: `config/cheatclip.json`.

## Default (potato) settings

480p, 15 fps, JPEG quality 50, 30 s. About 15 MB of RAM. Presets: Ultra Potato (360p/10fps),
Potato (default), Balanced (720p/20fps), High (1080p/30fps). The ring buffer is hard-capped by `maxRingMb`.

## How it avoids lag

- The frame is downscaled on the GPU, and only the small image is read back.
- Capture runs only at the chosen fps; JPEG encoding happens on a low-priority thread.
- If encoding falls behind, frames are dropped instead of queued.
- Clip playback decodes on a background thread and uploads at most one frame per render.

## How detection works (v2)

- Hits are analysed one tick after they arrive, because a same-tick weapon swap reaches you right *after* the damage packet.
- **Reach and aim use the most generous lag estimate.** The attacker gets the benefit of the doubt over a window of
  positions and rotations around the hit. Only hits that are impossible even then count.
- **Mace hit on you with the crosshair off you** triggers a clip by itself. An instant swap to mace right before a smash is also flagged.
- **TBot:** needs 5 of the last 6 hits to land at the first moment the crosshair touches the hitbox edge.
- **KillAura:** hits with the crosshair off target, two far-apart targets hit in the same moment, snap-to-target-and-back rotations.
- **Lag guard:** nothing is flagged during a client stall, a TPS dip or a ping spike, since bunched packets fake "same tick" timing.
- **Debug mode** (Detection checks screen): writes every raw flag, even ones too weak to make a clip, to `logs/latest.log`. Nothing goes to chat.
- Weak signals must repeat. Only physically impossible ones (far reach, mace off-aim, multi-target) trigger alone.

## What you are told
Only a "CheatClip - Clip saved" pop-up (for all three clip kinds) (like an advancement) after a clip file has been written. No chat message and no action-bar text naming the player or the cheat. The reason is stored with the clip and visible in the clip viewer. The pop-up can be switched off in the Detection menu.

## What it can and can't tell you

The client only sees interpolated positions and packet timing, delayed by ping. Every check is
tolerance-based, adjusts for ping and server TPS, and a clip only triggers after repeated or very
strong signals. Treat clips as "worth a look", not proof. Good players will occasionally trigger it.

## Ping + TPS confirmation
A suspicion is not turned into a clip straight away. For `confirmSeconds` (default 3 s) the mod samples the suspect's ping, your ping and the server TPS.
The clip is saved only if TPS stayed above `minTps`, both pings stayed below `maxPingMs` (400) and neither jumped by 100 ms or more, and no lag spike happened.
Otherwise it waits up to 6 more seconds, then discards the flag (with Debug on you see why). Turn it off with `confirmWithPingTps` or in the Checks menu.

## Teaching the detector
In the clip viewer press "False flag" or "Correct". Checks named in that clip get stricter/looser (stored as `checkBias`).

## Tested against modelled cheat clients
`docs/CHEAT_NOTES.md` has a catalogue of the cheats found in 302 client source trees (what other players' clients can and cannot see), the check lists of GrimAC/NoCheatPlus/AntiCheatReloaded,
and the results of `devtools/` simulations: modelled Wurst, Meteor, LiquidBounce/FDP, Velaris, Aegis, Trouser-Streak cheats and 15+ kinds of legit players, with catch and false-flag rates.
Also detected now: Step, NoSlow, Fly/Glide (gravity), air strafe, bunny-hop speed, trigger-bot hit rhythm, subtle reach, anti-knockback (rewritten).

## License

MIT License, Copyright (c) 2026 Ifyouneedme_. See `LICENSE`.
