package detunedstring.lighting;

import detunedstring.lighting.graphics.WaterRenderer;
import mindustry.Vars;
import mindustry.mod.Mod;

public final class LightingMod extends Mod {
    private WaterRenderer renderer;

    @Override
    public void init() {
        // By init(), enabled mods are known and ClientLoadEvent has not fired yet.
        if (Vars.headless || Vars.mods.locateMod("detuned-string") != null) return;
        renderer = new WaterRenderer();
    }
}
