# Dev tools: simulations (not part of the mod build)

`stubs/` are tiny stand-ins for the Minecraft classes the detector touches, so the detector can be run on a normal JDK without Minecraft.
`test/SimTest.java` is the 53-scenario regression suite and `test/AutoTest.java` the 34 Autoclip scenarios (triggers, switches, cooldown, detector off / Autoclip off). `test/ReplayTest.java` covers the replay recorder, file format and software renderer (and renders sample pictures). `test/PopSim.java` runs the randomised cheat-vs-legit populations.

```
SRC=../src/main/java/com/cheatclip
javac -d out $(find stubs -name "*.java") $SRC/detect/*.java $SRC/config/CheatConfig.java $SRC/Log.java $SRC/clip/ClipManager.java $SRC/clip/Notifier.java $SRC/clip/Frame.java $SRC/clip/ClipMeta.java $SRC/clip/Avi.java $SRC/replay/ReplayData.java $SRC/replay/Raster.java $SRC/replay/ReplayView.java $SRC/replay/ReplayRecorder.java test/*.java
java -cp out SimTest          # must print "53 passed, 0 failed"
java -cp out AutoTest         # must print "34 passed, 0 failed"
java -cp out ReplayTest shots # 23 replay checks (file format, recorder, renderer); writes pov/follow/free PNGs into shots/
java -cp out PopSim 300 100   # 300 legit runs and 100 cheat runs per row; prints markdown tables
```
Edit a threshold in `Engine.java`, rerun both, and read the tables before shipping.
