package atomicstates;

import arc.Events;
import arc.util.Log;
import mindustry.game.EventType;
import mindustry.mod.Mod;

public class AtomicStatesMod extends Mod {
    public static final String MOD_NAME = "atomic-states";

    public AtomicStatesMod() {
        Log.info("[@] Constructing Atomic States Mod.", MOD_NAME);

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
        Log.info("[@] Atomic States Mod initialized.", MOD_NAME);
    }
}
