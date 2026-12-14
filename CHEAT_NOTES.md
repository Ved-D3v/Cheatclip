# CheatClip cheat notes

Contents: 1) cheat catalogue from ~108 client source trees, 2) what open-source anticheats check, 3) the simulated "training against the cheats" results, 4) per-source findings (older notes), 5) limits.

## 1. Cheat catalogue (counted from 302 client source trees)

Sources scanned: the 7 archives you gave me, 116 repos from the first two search rounds, **111 more repos from the third round** and **83 individual clients from three collection repos**
(desthon/Minecraft-Hacked-Client-Sources, gabrielvicenteYT/Minecraft-Hacked-Client-Sources, xDd01/Minecraft-Cheat-Source-Codes: Sigma, Novoline, Rise, Flux, Jello, Astomero, Resolute, Invasion, Skizzle, Hanabi, Koks, Remix and others,
with duplicates across the collections removed). Many are forks or derivatives of LiquidBounce, Meteor, Wurst and the 1.8-era "Novoline family", so the number of truly separate codebases is lower
(about 71 of the new repos share less than 60% of their module names with any other tree). Only open-source code was used; closed or obfuscated clients (paid cheats) are not available to read.

Counts come from scanning 302 client source trees (class file names under module/hack/feature/combat/movement directories). A name counted once per client, aliases merged.

### Combat

| Cheat family | clients shipping it (of 302) | what another player's client can see | CheatClip |
|---|---|---|---|
| KillAura / aura | 255 | Crosshair on one fixed body point, hits with crosshair off target, snap-and-back rotation, multi-target hits, reach beyond 3.0 | detected: aim-lock, constant height, off-target, snap-back, multi-target, reach |
| Velocity / AntiKnockback | 223 | No push after being hit | detected: radial displacement vs. their own motion; cannot tell a wall from a cheat |
| AimBot / AimAssist / BowAimbot | 208 | Smooth proportional turns, locked aim points | partly: proportional-turn check and aim-lock; low-strength assist is not separable from a good player |
| Criticals | 187 | Packet criticals are invisible; mini-hop / jump crits show as a small hop at each hit | partly: mini-hop criticals (hits on the way down from a hop under 0.45 blocks, 5 of 6 hits); packet criticals cannot be seen |
| Reach / hitbox expand | 153 | Hit distance and hits outside the box | detected: Reach (best-case lag model, edge-frequency rule), off-target aim |
| AutoPot / AutoSoup / AutoEat | 136 | Heals with perfect timing | not visible (item use is not exposed with timing) |
| AutoClicker / CPS | 132 | Swing rate | partly: >= 24 swings in 1 s (humans can drag-click, so only a weak signal) |
| TargetStrafe / Derp / Spin | 124 | Circles the target at constant radius; spinning head | partly: spin/derp shows in rotation speed (not yet flagged on its own) |
| Backtrack / FakeLag | 113 | Positions freeze then jump | partly: blink check only when standing still first |
| KeepSprint / SuperKnockback / WTap | 93 | Sprint not reset by hits, extra knockback on victim | not visible (indistinguishable from w-tapping) |
| AutoWeapon / weapon swap | 83 | Swap, hit, swap away within ticks | detected: swap sandwich, tick-swap, stun-slam, lunge-swap, attribute swap |
| CrystalAura / AutoCrystal / Surround / AutoTrap | 77 | End crystals placed and broken at inhuman speed | not visible (needs entity spawn events; planned) |
| TriggerBot / TBot | 72 | Attacks the instant the crosshair touches the box; hit cadence exactly the cooldown | partly: first-contact hits, hit rhythm (std-dev < 0.5 tick) |
| AutoTotem | 64 | Offhand totem back in under a human reaction time | detected: robotic re-equip timing |
| AutoMace / MaceKill | 15 | Swap-to-mace timing, aim lock, fake-fall damage | detected: 6 rules |

### Movement

| Cheat family | clients shipping it (of 302) | what another player's client can see | CheatClip |
|---|---|---|---|
| Sprint (omni) / AutoSprint / SafeWalk / Eagle / Sneak | 259 | Sprint flags, sneak-bridging | not visible (omni-sprint needs input vs. facing; planned) |
| Speed / BHop / Timer | 248 | Net horizontal speed | detected: Speed (ground-touching and bhop variants) |
| Fly / Flight / Glide / Hover / Jetpack / BoatFly | 245 | Gravity not applied in the air | detected: gravity-fit check + hover check |
| NoFall / AntiVoid | 227 | No fall damage / ground spoof | not visible (needs block + damage knowledge) |
| NoSlow | 214 | Moves at running speed while eating / blocking / drawing | detected: NoSlow |
| Blink / Teleport / TP-aura / Phase / NoClip / Clip | 202 | Position jumps | partly: Blink after standing still; phase needs block lookup |
| Step / ReverseStep / Parkour | 185 | One-tick ledge climb | detected: Step; reverse step (instant drop) not flagged |
| HighJump / LongJump | 174 | Taller / longer arc | not visible (identical to a wind-charge or mace launch) |
| Jesus / WaterWalk / Dolphin | 157 | Walks on water | not visible (needs block lookup: planned) |
| Spider / FastClimb / FastLadder | 115 | Climbs walls without ladders | partly: Fly/gravity check catches the constant-speed rise |
| Strafe / AirControl | 80 | Mid-air direction change at full speed | partly: Air strafe (low weight) |
| Elytra / Boost / EntityControl | 78 | Fall-flying speed | not visible (exempt from movement checks on purpose) |

### World / player

| Cheat family | clients shipping it (of 302) | what another player's client can see | CheatClip |
|---|---|---|---|
| ChestStealer / AutoArmor / InventoryCleaner / InvMove / AutoRespawn | 235 | Inventory actions at inhuman speed | not visible (server side only) |
| AntiBot / NameProtect / Spammer / AutoReconnect / AntiAFK / Disabler | 233 | Chat/network behaviour | not visible |
| Scaffold / Tower / AirPlace / FastPlace | 232 | Blocks appear under a moving player | not visible (needs block-update events: planned) |
| Nuker / FastBreak / SpeedMine / AutoTool / CivBreak | 193 | Blocks vanish at inhuman rate | not visible |
| FastUse / FastBow / FastEat / InstantEat | 126 | Item use finishes too fast | not visible (use-time not exposed; planned via entity flags) |

### Render (client only)

| Cheat family | clients shipping it (of 302) | what another player's client can see | CheatClip |
|---|---|---|---|
| ESP / Chams / Tracers / Nametags / Fullbright / Xray / Freecam / Zoom / Trajectories / Radar / StorageESP | 274 | Nothing is sent to the server | not visible (cannot be observed by anyone else, by design) |
| Rotation fakes (NoRotate, FreeLook, Camera) | 135 | Camera only | not visible |

Reading the table: **detected** means CheatClip has a rule that fired on the modelled cheat in simulation (section 3). **partly** means the signal exists but a skilled
legit player can look the same. **not visible** means nothing about the cheat reaches another player's client (render hacks, packet criticals, inventory
automation) or it needs information CheatClip does not read yet (block updates, entity spawn events). Those are listed so nobody has to wonder whether they were forgotten.

## 2. What the open-source anticheats check (GrimAC, NoCheatPlus, AntiCheatReloaded)

These run on the server and see packets, so most of their checks cannot be copied. Read for the idea and the thresholds:

| Group | Checks (names as in the source) | What a client can reuse |
|---|---|---|
| Combat | Grim `Reach` (3.0 plus lag-compensated tolerance), `Hitboxes`, `MultiInteractA/B` (several targets in one tick), `InvalidInteract*`, `SelfInteract`; NCP `fight.Angle`, `Critical`, `Direction`, `Reach`, `Speed`, `NoSwing`, `WrongTurn` (pitch beyond 90), `GodMode`, `SelfHit`; ACR `KillAuraCheck`, `AimbotCheck`, `CriticalsCheck`, `VelocityCheck` | reach with best-case lag, off-target hits, multi-target, aim statistics |
| Aim | Grim `AimProcessor`, `AimModulo360`, `AimDuplicateLook` (the rotation stream is analysed for sensitivity-gcd and repeats) | needs raw mouse deltas; a remote client only sees quantised 1.4 deg steps, so only proportional-turn and aim-lock are possible |
| Movement | Grim prediction engine (`PredictionRunner`, `NoSlow`, `Timer`, `TickTimer`, `NegativeTimer`, `FlightA`, `GroundSpoof`, `NoFall`, `Phase`), `Elytra A-I`, `Vehicle A-F`; NCP `SurvivalFly`, `CreativeFly`, `MorePackets`, `Passable`, `NoFall`, `UnusedVelocity`; ACR `SpeedCheck`, `FlightCheck`, `StrafeCheck`, `WaterWalkCheck`, `FastLadderCheck`, `BoatFlyCheck`, `ElytraCheck`, `NoSlowCheck`, `MorePacketsCheck` | speed, gravity, no-slow, strafe, step (added); Phase/NoFall/WaterWalk need block lookups |
| Sprint | Grim `SprintA` low hunger, `B` sneaking/crawling, `C` using item, `D` blindness, `E` wall, `F` gliding, `G` water | "sprinting while using an item" is visible from a client (covered by NoSlow) |
| Placing/breaking | Grim `scaffolding/*` (9 checks), `breaking/*` (11), NCP `blockplace.*`, `blockbreak.*`, ACR `IllegalInteractCheck` | needs block-update events |
| Inventory/exploits | NCP `inventory.*` (`FastClick`, `InstantBow`, `InstantEat`, `Items`, `Drop`), Grim `Exploit`, `Crash*`, `BadPackets A-Z`, `PacketOrder A-P` | server-only |

## 3. Training against the cheat clients (simulation)

Method: each cheat client's behaviour read from its source (aim point, smoothing, silent-rotation flick, range, swap timing, fake-fall packets, velocity cancel, step, fly, ...) is turned
into a randomised player model with network lag, jitter and varied ping. The same engine that runs in the game is then driven by 100 runs per cheat and 300 runs per legit type, 60 seconds
each, using a fake clock so it is fast and repeatable. Thresholds were tuned until the legit types stayed quiet and the cheats were caught.
Run it yourself: `devtools/README.md`. Run on the final build; times are median time until the clip is requested.

**Important:** the legit players are my models of humans (aim noise, tracking lag, ping, hit cadence), not recorded players. A real server can differ. The numbers say the rules separate
the modelled cheats from the modelled players; they are not a promise about real false-flag rates. Use the False flag / Correct buttons in the clip viewer to tune on your real fights.

### Legit players (false flags: lower is better)
| Model | runs | false clips | raw flags/run | checks that fired (share of runs) |
|---|---|---|---|---|
| pro, low ping | 300 | 4 (1.3%) | 0.50 | TBot / TriggerBot 36%, KillAura 3% |
| good, 80 ms | 300 | 0 (0.0%) | 0.02 | KillAura 2% |
| average, 120 ms | 300 | 0 (0.0%) | 0.09 | KillAura 7% |
| novice, 180 ms (laggy) | 300 | 0 (0.0%) | 0.22 | KillAura 14% |
| sprint-chaser (hits at max reach) | 300 | 0 (0.0%) | 0.02 | KillAura 1%, TBot / TriggerBot 0% |
| jump-crit player | 300 | 0 (0.0%) | 0.17 | Criticals 14%, KillAura 1%, TBot / TriggerBot 0% |
| fast jitter clicker (14 cps) | 300 | 0 (0.0%) | 0.03 | TBot / TriggerBot 2%, KillAura 1% |
| legit mace dive (swap early) | 300 | 0 (0.0%) | 0.00 | - |
| legit mace, swap during fall | 300 | 0 (0.0%) | 0.01 | KillAura 0% |
| human stun slam (250-700 ms) | 300 | 3 (1.0%) | 0.29 | KillAura 27% |
| human spear then axe | 300 | 4 (1.3%) | 0.26 | KillAura 24% |
| human totem re-equip (250-650 ms) | 300 | 0 (0.0%) | 0.01 | AutoTotem 1% |
| legit knockback: standing / wandering | 300 | 0 (0.0%) | 0.00 | - |
| legit knockback: running at me | 300 | 0 (0.0%) | 0.00 | - |
| legit knockback: fleeing | 300 | 0 (0.0%) | 0.00 | - |
| legit knockback: cornered against a wall | 300 | 300 (100.0%) | 13.80 | AntiKnockback 100% |

### Modelled cheat clients (catch rate: higher is better)
| Model | runs | clipped | median time to clip | checks that fired (share of runs) |
|---|---|---|---|---|
| Wurst Killaura (silent flick, centre 50%, range 5) | 100 | 100% | 2.8s | KillAura 100%, Reach 100%, TBot / TriggerBot 27% |
| Wurst Killaura, look-at-target variant | 100 | 100% | 4.2s | Reach 100%, KillAura 92%, TBot / TriggerBot 1% |
| Wurst KillauraLegit (smooth, 3.0) | 100 | 100% | 8.9s | KillAura 100% |
| Meteor KillAura (head 90%, range 4.5) | 100 | 100% | 4.0s | Reach 100%, KillAura 91% |
| Meteor KillAura (feet, range 4.5) | 100 | 100% | 4.2s | Reach 100%, KillAura 98% |
| Velaris-style aura (65%, smooth 0.5, range 3.0) | 100 | 100% | 9.1s | KillAura 100% |
| LiquidBounce-style (random centre 30-90%, smooth, 3.0) | 100 | 70% | 30.7s | KillAura 98%, TBot / TriggerBot 1% |
| FDP/LB aura range 3.7, random centre | 100 | 100% | 15.0s | Reach 100%, KillAura 99% |
| Closest-point aura, snap (1.8-era clients, range 4.2) | 100 | 100% | 5.1s | Reach 100%, KillAura 67%, TBot / TriggerBot 2% |
| Closest-point aura, silent flick (range 3.0) | 100 | 100% | 5.5s | KillAura 100%, TBot / TriggerBot 1% |
| Closest-point aura, smooth 0.5, random jitter (range 3.0) | 100 | 73% | 33.2s | KillAura 98% |
| Aura with hit-chance / fail swings (30% deliberate misses) | 100 | 83% | 20.3s | KillAura 95% |
| Reach hack 3.5 (human aim) | 100 | 48% | 32.6s | Reach 83%, KillAura 1% |
| Reach hack 4.5 (human aim) | 100 | 100% | 5.6s | Reach 100%, TBot / TriggerBot 2%, KillAura 1% |
| Hitbox expand 0.5 (human aim) | 100 | 79% | 24.5s | Reach 94%, KillAura 21%, TBot / TriggerBot 3% |
| TriggerBot 3.0 (human aim, exact cooldown) | 100 | 69% | 30.0s | TBot / TriggerBot 100%, KillAura 1% |
| AimAssist (human + pull) | 100 | 0% | - | TBot / TriggerBot 3%, KillAura 1% |
| MiniJump / hop criticals (0.25 hop before each hit) | 100 | 79% | 35.5s | Criticals 100%, KillAura 3% |
| AutoClicker 28 cps | 100 | 100% | 7.1s | AutoClicker 100%, KillAura 5%, TBot / TriggerBot 1% |
| Mace silent sandwich (Aegis / Meteor) | 100 | 100% | 4.0s | AutoMace 100%, KillAura 96% |
| Mace attribute swap (axe/spear -> mace -> back) | 100 | 100% | 3.8s | AutoMace 100%, KillAura 99% |
| Velaris AutoMace (aim 65%, swap just before) | 100 | 100% | 19.9s | AutoMace 100%, KillAura 98% |
| MaceKill fake fall (Trouser-Streak) | 100 | 100% | 10.3s | AutoMace 100%, KillAura 100% |
| 1-tick stun slam (axe -> mace in 1-2 ticks) | 100 | 100% | 3.4s | 1-tick StunSlam 100%, KillAura 100% |
| AutoLungeSwap (spear hit -> instant swap hit) | 100 | 100% | 10.4s | AutoLungeSwap 100%, KillAura 100% |
| AutoTotem bot (1-3 ticks) | 100 | 81% | 44.1s | AutoTotem 96% |
| Velocity: full cancel | 100 | 100% | 8.8s | AntiKnockback 100% |
| Velocity: 80% chance cancel | 100 | 100% | 9.6s | AntiKnockback 100% |

### Legit movement (false flags)
| Model | runs | false clips | raw flags/run | checks that fired (share of runs) |
|---|---|---|---|---|
| run | 300 | 0 (0.0%) | 0.00 | - |
| sprintjump | 300 | 0 (0.0%) | 0.00 | - |
| speed2-bhop | 300 | 0 (0.0%) | 0.00 | - |
| stairs | 300 | 0 (0.0%) | 0.00 | - |
| eating | 300 | 0 (0.0%) | 0.00 | - |
| windcharge | 300 | 0 (0.0%) | 0.00 | Fly / Hover 0% |
| cobweb | 300 | 0 (0.0%) | 0.00 | - |
| falls | 300 | 0 (0.0%) | 0.00 | - |

### Modelled movement cheats
| Model | runs | clipped | median time to clip | checks that fired (share of runs) |
|---|---|---|---|---|
| speed | 100 | 100% | 5.7s | Speed 100% |
| bhop-fast | 100 | 100% | 5.7s | Speed 100%, Air strafe 92% |
| fly-hover | 100 | 100% | 7.4s | Fly / Hover 100% |
| glide | 100 | 100% | 7.9s | Fly / Hover 100% |
| fly-up | 100 | 100% | 7.9s | Fly / Hover 100% |
| step | 100 | 100% | 13.8s | Step 100% |
| noslow | 100 | 100% | 9.1s | NoSlow 100% |
| strafe | 100 | 7% | 51.4s | Air strafe 70% |

(done in 8.37 s; 300 legit runs and 100 cheat runs per row, 60 s each)

Reading the tables:
* **Cornered against a wall** is always flagged by AntiKnockback: from outside it looks exactly like a cheat. Needs block lookups to fix; it takes about 12 consecutive hits to produce a clip.
* **AimAssist** at low strength is undetectable by design (it is a good player). **Reach 3.5** and **LiquidBounce-style** are caught only about half to two thirds of the time in 60 s; longer fights catch them.
* **TriggerBot** is caught from hit rhythm only (cadence std-dev under 0.5 tick over 8 hits). Real network jitter hides some of it.
* **Air strafe** is deliberately a weak extra signal.
* End to end with the ping + TPS confirmation switched on (the real default): 30 of 30 Wurst-style runs still produced a clip.

## 3b. Third survey round: what the extra 220 trees showed

Combat-related source files of 223 client trees were searched for behaviours (a tree counts once per behaviour):

| Behaviour found in the source | trees |
|---|---|
| aim prediction | 154 |
| tick-based hit delay (cooldown aware) | 151 |
| criticals (packet / mini-jump) | 145 |
| silent / server-side rotation | 139 |
| smooth / interpolated rotation | 136 |
| attack through walls / raytrace toggle | 136 |
| rotation noise (sin / perlin / gaussian) | 127 |
| nearest/closest point aim | 125 |
| autoblock / blocking | 94 |
| CPS randomisation | 94 |
| GCD / sensitivity fix | 90 |
| multi-aura / multi-target | 89 |
| attribute swap / weapon swap | 85 |
| totem automation | 79 |
| velocity cancel / percent | 57 |
| random centre / random offset | 52 |
| hit chance / fake miss swing | 52 |
| mace / elytra-combo / wind charge | 41 |

Default values written into settings (first number after the setting name; each client counted once per value):
* attack range / reach: 5 (59), 3 (53), 4 (36), 4.5 (35), 4.4 (31), 3.7 (29), 3.5 (24), 6 (18), 8 (16), 3.1 (12)
* velocity percentage: 0 (116), 100 (16), 9 (6), 1 (5), 0.2 (3), 0.1 (3), 90 (2), 35 (2), 60 (2), 5 (1)  (0 is the common default: full knockback cancel)
* CPS: 8 (36), 5 (32), 12 (22), 10 (18), 1 (14), 9 (7), 14 (6), 7 (6), 13 (6), 15 (5)
* rotation speed / smoothing: 180 (21), 2 (13), 0.15 (11), 0 (10), 10 (7), 120 (6), 50 (6), 80 (4), 90 (4), 20 (4)

What changed because of it:
* **Nearest-point aiming** (125 of 223 trees) was not in my models. It aims at the closest point of the hitbox from the eye, not the centre, so the old aim-lock and constant-height rules do not see it. Models added (snap, silent flick, smooth); all are caught, the smooth one about three quarters of the time in 60 s.
* **Hit-chance / fail-swing** auras (52 trees) deliberately miss some swings. Modelled at 30% misses; caught 83%.
* **Mini-hop criticals** (jump or mini-jump before each hit): new Criticals check (5 of the last 6 hits landed in a hop under 0.45 blocks). Caught 79% in 60 s, with no false clips on modelled jump-crit players.
* **Range defaults** are mostly 3.0, 4.0, 4.4, 4.5, 5.0 and 6.0: obvious reach is caught immediately, the 3.0 default depends on aim and timing rules.
* **GCD / sensitivity fix** (90 trees) and the **rotation noise** (127 trees) mean good clients hide the aim statistics a server uses. A client only sees rotations quantised to 1.4 degrees, so this is a limit, not something to fix.
* The gravity (Fly) check was hardened after the simulation found a false flag: chained bunny-hops whose single landing sample is lost to a late packet looked like one long arc.

## 4. Per-source findings (earlier rounds)


Sources studied: Wurst7 (Killaura, KillauraLegit, TriggerBot, Reach, Criticals), Meteor (KillAura, AttributeSwap, Hitboxes, Criticals),
Velaris (AutoMace module, heavily obfuscated: only structure, aim point and flow were readable), motorassistance (aim assist).
Not readable (decompiler produced empty files): AutoLungeSwap controller, Velaris RotationManager and several others.
Doomsday and the "automace" jar are obfuscated and were not fully analysed: treat their rows as unverified.

| Source | Observed behaviour (read from code) | Outside-visible signature | Check |
|---|---|---|---|
| Wurst Killaura | Aim point `CENTER` (50% height) by default, range 5, 360 deg FOV; rotation sent as packet-only "fake" rotation for the attack tick, then restored; attacks when cooldown is ready, delay randomised with Gaussian +-100 ms in 50 ms ticks | crosshair exactly on the hitbox centre on every hit; one-tick snap to target and back | KILLAURA aim-lock, snap-and-back, off-target |
| Wurst KillauraLegit | smooth turn at 600 deg/s, random +-1 mouse unit pitch when yaw step > 1.825 deg | locks on the centre point, still very precise | aim-lock |
| Wurst Reach / TriggerBot | reach hack default 6, TriggerBot range 4.25 | hits beyond 3.0 | REACH |
| Wurst Criticals | packet jump: y+0.0625 then 0 while on ground | not visible from the client | not detectable |
| Meteor KillAura | range 4.5, rotate `Always` toward body point, hit delay from cooldown | same as above | KILLAURA |
| Meteor Hitboxes | expands target hitbox by 0.5 | hits registered up to 0.5 outside the box | aim check (lenient inflate now 0.4 at ping <= 100) |
| Meteor AttributeSwap | swap to weapon slot, hit, swap back after 2 ticks, shield-breaker axe swap, mace swapping, swap on miss for spear lunge | swap -> hit within 1-2 ticks -> swap away within ~100 ms | swap sandwich (AUTOMACE / TICKSWAP), STUNSLAM, LUNGESWAP |
| Velaris AutoMace | aim point = victim box centre x/z at 65% of its height; smooth rotation with a speed slider; hit chance gate; random CPS between min and max; multiple clicks per tick; fall-distance threshold; stun-slam cooperation | crosshair on one exact point, mace swapped in just before the smash | aim-lock, AUTOMACE swap rules |

## Observation limits the detector respects
* Network rotation is byte-quantised (1.4 deg), so aim-lock tolerance is 0.07 blocks at 2.8+ blocks and needs 5 of the last 6 hits (6/6 weighs more).
* Swap and hit arrive in the same or the next client tick, so swap windows are 120 ms, not exact ticks.
* Randomisation (Gaussian timing, CPS ranges, hit chance) is why the detector scores several weak signals over 30 s rather than one exact rule.

## Why "only blink worked"
Blink is the only check that needs no event hook. All the others rely on swing, hit and equipment events. CheatClip now has
polling fallbacks for all three and shows hook counters at the top of its menu (`hooks: time, swing, gear, event, hit | inferred hits`).
If `hit` stays 0 during a fight while `inferred hits` grows, the damage hook does not match 1.21.11 and the fallback is in use.

## Survey of 40 sources (33 public GitHub clients + the 7 supplied archives)
Cloned (shallow) and scanned for combat modules: LiquidBounce, FDPClient, GoldBounce, SkidBounce, MinusBounce, LiquidCat, Lantern, SolidPressure, AirClient,
Wurst7, Wurst-Client, Meteor, meteor-rejects, Trouser-Streak, BleachHack, Aoba, Jex, ThunderHack, Hypnotic, Resilience, pepsimod, FrostBurn,
KAMI Blue, Lambda, 3arthh4ck, Spicy, Hydrogen, cloudclient, SekaiMC, Aegis, mastermind-fabric, kana-client, kateclient (+ Velaris, Doomsday, automace, autolungeswap, motorassistance).
Several were empty or non-combat (kana-client, kateclient, RiptermsGhost). Most are 1.8/1.12 era; only Meteor, LiquidBounce (next-gen), Aegis, Trouser-Streak, Wurst7 and Velaris target 1.21.

New facts and what changed in CheatClip because of them:
* **Aegis "SilentMace"** (1.21): when fallDistance >= 9 and the target is within 6 blocks it swaps to a mace by packet, waits >= 50 ms, attacks, waits >= 50 ms, restores. The mace is visible to others for only ~100-250 ms.
  -> swap-hit-swap-away window widened (swap before hit <= 160 ms, swap away <= 260 ms); weight 5.0 when the fall was 8+ blocks. Aegis attack range default is 5.0 (caught by the reach check).
* **Trouser-Streak MaceKill**: cancels the attack, sends movement packets that fake a 22+ block fall (up to 169), attacks, then returns. The attacker never really falls, but the smash does full damage.
  -> new check: a mace hit on you that takes >= 12 HP while the attacker is grounded with no fall is flagged as AUTOMACE ("fake-fall"). Not counted right after your own totem pop.
* **Reach defaults**: LiquidBounce family CombatReach 3.5, Lambda 3.0, FDP KillAura range 3.7. "Legit looking" reach is 3.5, so the 3.35+ tolerance and the 3-of-10 far-hit rule matter more than the big-reach rule.
* **Velocity defaults**: Horizontal 0 / Vertical 0 (full cancel), sometimes with a chance (SkidBounce AttackReduce x0.8, Lantern Reduce-Chance). Full cancel and high-chance cancel are caught; a 0.8 reduction is indistinguishable from terrain and is not claimed. Movement threshold raised to 0.12 blocks in 250 ms.
* **FDP KillAura**: CPS 5-8 (same as humans, so CPS alone is not a tell), Multi/Switch target with 15 ms switch delay (multi-target rule), FailSwing (swings at air), aim point tracking with predictions. Wurst/Meteor/Velaris: fixed aim points (aim-lock).
* **Not visible from a client**: packet criticals, packet-only AutoBlock, GCD-fix rotation, backtrack beyond the +-3 tick windows, TP-aura that returns within one tick.

## Second survey: ~116 cloned sources (83 more from GitHub search) + 9 open-source anticheats
About 25 of the clients are LiquidBounce derivatives (FDP, GoldBounce, SkidBounce, MinusBounce, NightX, CrossSine, LiquidGalaxy, ...), ~10 are Meteor addons,
a handful are Wurst forks, leaving roughly 40-45 genuinely different code bases. Anticheats read for ideas: TotemGuard, WatchNeko, Spartan (API only), Neutron, SnowLeopard, AIAClient, Shard, AntiAura, mls-network-plugin.

Aim point statistics over 4,100 aura/rotation files: `height / 2` is by far the most common (about 130 uses in 20+ clients), then `* 0.5`, `* 0.6`, `* 0.7`, `* 0.85`, `* 0.9`, `* 0.65`.
No single point dominates, so the detector now also checks that the SAME height fraction is hit 6 times in a row (spread <= 10% of body height), whatever the fraction is.

| Source | Learned | Detection added |
|---|---|---|
| BossAddon AutoMace (1.21) | Aim smoothing "Interpolation/Human" at 60%/tick, target point Body/Head/Center/Feet; axe stun slam waits 1 tick then mace; "axe attributes": hold axe 1 tick, swap to mace, hit; spear jab then mace; auto lunge every >= 1 s; min fall 1.5, one smash per fall | proportional-turn check; attribute-swap check (axe/spear held <= 200 ms, hit <= 160 ms after mace, falling) |
| WatchNeko (170+ checks) | AimA common target-box alignment, AimX proportional turns toward target, AimZ/AimBraking square-root braking, MultiInteract (several entities in one tick), FairReach (Grim 3.0 lag-compensated reach) | aim-lock / constant height, proportional turns, multi-target (already), reach windows (already) |
| TotemGuard | AutoTotemA: impossible click gap <= 5 ms; AutoTotemB: std-dev of last 5 re-equip delays < 5 ms (strong) / < 15 ms (moderate) | robotic totem timing: 4+ re-equips within one tick of each other, mean < 400 ms |
| Aegis, Trouser-Streak, wurst-lite MaceDmg, LiquidBounce ModuleMaceKill, Catgirl MaceKill | silent-swap mace; fake fall by movement packets | sandwich and fake-fall damage checks (previous round) |
| Skipped on purpose | autoclicker interval statistics (human clickers look the same at 5-12 CPS), TpAura (position is only seen at tick end), criticals (packet only) | none |

Limits that remain: thresholds are still tuned in simulation, not on real servers, and several cheats (packet criticals, GCD-corrected rotation, backtrack) are invisible to a client.


## 5. New checks added in this round
* **AntiKnockback rewrite**: movement away from me measured 200 ms after my hit, minus what the victim was already doing; victims already moving toward/away from me are skipped; 5 of 6 hits with no push.
* **Reach edge frequency**: 6 of the last 20 hits within 0.12 blocks of the best-case limit (weight 2.8); 3-of-10 beyond-limit rule weight 3.0.
* **TriggerBot hit rhythm**: 8 consecutive hit intervals (0.4-1.1 s) with std-dev under 0.5 tick.
* **Proportional-turn aim** weight raised to 2.6.
* **Fly**: gravity fit (three 3-tick vertical speeds; both accelerations above -0.03 while |vy| < 0.6, not levitating or slow falling, and not the cobweb/honey pattern).
* **Step**: whole block (0.75-1.6) in one tick between two ground ticks, level afterwards, 3 times in 8 s.
* **NoSlow**: using an item (not blocking with a shield) for 10 ticks on the ground at over 0.16 blocks/tick.
* **Air strafe**: two checks in a row of a 0.2+ blocks/tick velocity turning by over 0.16 blocks/tick in the air with speed unchanged.
* **Speed**: also flags 0.80+ blocks/tick with only one ground tick in ten (bunny-hop hacks).

* **Notifications**: nothing about the player or the cheat is shown to you any more. When a clip file has been written, a single pop-up reads "CheatClip - Clip saved" (it can be switched off in the Detection menu). The reason for the clip is stored with the clip and shown only in the clip viewer. Debug output goes to `logs/latest.log`, never to chat.
* **Criticals**: new check for mini-hop criticals (see 3b).

## 6. Limits that remain
* Thresholds come from source code and simulation, not from recorded real fights. This build has never been compiled against real Minecraft here (the build servers are blocked in this sandbox).
* Invisible from a client: render cheats, packet criticals, packet-only autoblock, GCD-corrected rotation, backtrack inside +-3 ticks, inventory automation, scaffold/nuker (needs block updates), phase, jesus, nofall (need block lookups).
* A planned next step is observing block updates and entity spawns to cover scaffold, crystal aura and fast-use.

## Autoclip (your own highlights, not detection)

Autoclip never judges other players; it only follows hits where *you* are the attacker, plus two entity events.

| Trigger | How it is recognised on the client | Notes |
|---|---|---|
| Kill | entity event 3 (death) on a player hit by you in the last 4 s, or health <= 0 polled | one clip per kill |
| Combo | consecutive hits on one target, each within 1.5 s; ends on timeout or when your own health drops with the target within 6 blocks | clip when count > N (default 5); swords only by default; a kill ends it and gives the kill clip instead |
| Crit chain | at swing time (one ping ago): falling, airborne, not climbing/swimming/blind/riding and not sprinting (a sprint hit is never a crit) | N crits in a row, each within 2.5 s |
| Totem pop | entity event 35 on a player you hit in the last 15 s | 1-3 pops within 20 s |
| Clutch | kill while your health + absorption <= N | |
| Multi kill | 2+ kills within 30 s | |
| Mace smash | your hit with a mace after falling >= N blocks | |

Sprint/crit state is read from a short history of your own ticks because the client resets sprinting the moment you attack,
before the damage packet arrives. If the damage hook never fires and the detector is off, a rising `hurtTime` right after
your swing is used as the hit signal instead. All thresholds are in `config/cheatclip.json` and the Autoclip menu.

## Replay format (v1)

`.ccreplay` = DEFLATE of: header, colour palette, entity table, item table, one frame per client tick (id, x, y, z, body yaw,
head yaw, pitch, flag bits, health, held item), events (hit with reach / flag with text / pop / death) and up to 220 block columns
(16x16 x 48, one palette byte per block). About 20 KB for 30 s. Reach in a HIT event is the distance from the attacker's eyes to
the nearest point of the victim's hitbox, the same quantity the game uses for the 3.0 / 4.5 limits.
