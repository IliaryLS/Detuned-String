package detunedstring.graphics;

import arc.Core;
import arc.func.Cons;
import detunedstring.content.DetunedPlanets;
import mindustry.Vars;
import mindustry.content.Planets;
import mindustry.type.Sector;
import mindustry.ui.dialogs.PlanetDialog;

/** Keep the native accelerator's launch callback, payment and save transition tied to one dialog. */
final class ChordaLaunch implements Cons<Sector> {
    private final Sector origin;
    private final String lastPlanet;
    private final Cons<Sector> launch;

    private ChordaLaunch(PlanetDialog dialog) {
        origin = dialog.launchSector;
        lastPlanet = Core.settings.getString("lastplanet", origin.planet.name);
        launch = dialog.listener;
    }

    static void open() {
        PlanetDialog dialog = Vars.ui.planet;
        if (dialog.mode != PlanetDialog.Mode.planetLaunch || dialog.launchSector == null) return;
        Sector origin = dialog.launchSector;
        if (origin.planet == DetunedPlanets.chorda && dialog.launchCandidates.isEmpty()
            && !origin.planet.allowSelfSectorLaunch) {
            // Zero candidates otherwise leaves the last viewed planet active and clickable.
            dialog.listener = new ChordaLaunch(dialog);
            dialog.hide();
            Vars.ui.showInfoFade("@sectors.nolaunchcandidate");
            return;
        }
        if (!dialog.launchCandidates.contains(DetunedPlanets.chorda)) return;

        dialog.listener = new ChordaLaunch(dialog);
        // With several candidates v160.8 leaves the previously viewed planet in the dialog,
        // even when that planet is not a destination for the current launch.
        if (dialog.state.planet == DetunedPlanets.chorda) {
            if (origin.planet == Planets.serpulo && !DetunedPlanets.chorda.getStartSector().hasBase()) {
                focus(dialog);
                return;
            }
        } else if (dialog.launchCandidates.contains(dialog.state.planet)) {
            return;
        }
        dialog.state.otherCamPos = null;
        dialog.viewPlanet(origin.planet, false);
        dialog.lookAt(origin);
        dialog.selectSector(null);
    }

    static void focus(PlanetDialog dialog) {
        if (!(dialog.listener instanceof ChordaLaunch session) || !session.current(dialog)) return;
        Sector first = DetunedPlanets.chorda.getStartSector();
        // The stock flyover interpolates coordinates in the same solar system. Serpulo
        // and Chorda have independent coordinate systems and independent planet meshes.
        dialog.state.otherCamPos = null;
        dialog.newPresets.clear();
        dialog.hovered = null;
        dialog.lookAt(first);
        if (session.allowed(dialog, first)) {
            // showPlanetLaunch only unlocks the starting preset for a single candidate.
            first.preset.unlock();
            dialog.selectSector(first);
        } else {
            dialog.selectSector(null);
        }
    }

    private boolean current(PlanetDialog dialog) {
        return dialog.listener == this && dialog.isShown() && dialog.mode == PlanetDialog.Mode.planetLaunch
            && dialog.launchSector == origin && Vars.state.isCampaign() && !Vars.state.gameOver
            && Vars.state.getSector() == origin && !Vars.net.client();
    }

    private boolean allowed(PlanetDialog dialog, Sector target) {
        return origin.planet == Planets.serpulo && dialog.launchCandidates.contains(DetunedPlanets.chorda)
            && target == DetunedPlanets.chorda.getStartSector() && !target.hasBase() && !target.isShielded()
            && !target.preset.addStartingItems && target.planet.generator.allowAcceleratorLanding(target);
    }

    @Override
    public void get(Sector target) {
        PlanetDialog dialog = Vars.ui.planet;
        if (!current(dialog) || target == null || target != dialog.selected || target.planet != dialog.state.planet) return;
        // Keyboard and double-tap confirmation can bypass PlanetDialog.canSelect.
        if (!dialog.launchCandidates.contains(target.planet)
            && !(target.planet == origin.planet && origin.planet.allowSelfSectorLaunch)) return;
        if (target.planet == DetunedPlanets.chorda && (!allowed(dialog, target) || target.preset.locked())) return;
        launch.get(target);
    }

    static void close() {
        PlanetDialog dialog = Vars.ui.planet;
        if (!(dialog.listener instanceof ChordaLaunch session)) return;
        dialog.listener = ignored -> {};
        // PlanetDialog.show checks selectable() before resetting its mode. A cancelled
        // preview must not enable a free first landing when reopening the campaign menu.
        dialog.mode = PlanetDialog.Mode.look;
        dialog.launchSector = null;
        if (dialog.state.planet == DetunedPlanets.chorda && !DetunedPlanets.chorda.getStartSector().hasBase()) {
            dialog.state.planet = session.origin.planet;
            dialog.selected = dialog.hovered = null;
            Core.settings.put("lastplanet", session.lastPlanet);
        }
    }
}
