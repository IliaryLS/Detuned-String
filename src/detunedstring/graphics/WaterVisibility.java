package detunedstring.graphics;

import arc.Core;
import arc.Events;
import arc.input.KeyBind;
import arc.input.KeyCode;
import mindustry.game.EventType;

import static mindustry.Vars.*;

/** Local companions for clients whose hide actions leave objects in the draw groups. */
final class WaterVisibility {
    private static boolean hideUnits, hideBuildings;

    static boolean units() { return !hideUnits; }
    static boolean buildings() { return !hideBuildings; }

    static void install() {
        String category = "detuned-string-lighting";
        KeyBind units = KeyBind.add("detuned-string-unit-lighting", KeyCode.unset, category);
        KeyBind buildings = KeyBind.add("detuned-string-building-lighting", KeyCode.unset, category);
        Events.run(EventType.Trigger.update, () -> {
            // Bindings persist through Arc. Hiding is temporary, including when a key is cleared.
            if (!state.isGame()) {
                hideUnits = hideBuildings = false;
                return;
            }
            if (units.isUnset()) hideUnits = false;
            if (buildings.isUnset()) hideBuildings = false;
            if (Core.scene.hasDialog() || Core.scene.hasKeyboard()
                || ui.chatfrag.shown() || ui.consolefrag.shown()) return;
            // Poll both independently. Never consume the client's own binding.
            if (!units.isUnset() && Core.input.keyTap(units)) hideUnits = !hideUnits;
            if (!buildings.isUnset() && Core.input.keyTap(buildings)) hideBuildings = !hideBuildings;
        });
    }
}
