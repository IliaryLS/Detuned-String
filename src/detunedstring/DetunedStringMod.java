package detunedstring;

import arc.Events;
import arc.util.Log;
import mindustry.game.EventType;
import mindustry.mod.Mod;

public class DetunedStringMod extends Mod {
    public static final String MOD_NAME = "detuned-string";

    public DetunedStringMod() {
        Log.info("[@] Constructing Detuned String Mod.", MOD_NAME);

        Events.on(EventType.ContentInitEvent.class, e -> {
            VanillaPatchLoader.applyBundledPatches();
        });
    }

    @Override
    public void loadContent() {
        Log.info("[@] Java content hooks initialized (JSON content loaded by Mindustry ContentParser).", MOD_NAME);
    }

    @Override
    public void init() {
        Log.info("[@] Detuned String Mod initialized.", MOD_NAME);
    }
}
