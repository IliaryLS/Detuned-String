package detunedstring.ui;

import arc.Core;
import arc.scene.event.Touchable;
import arc.scene.ui.Label;
import arc.scene.ui.layout.Table;
import detunedstring.world.blocks.storage.MarineCoreBlock;
import detunedstring.world.mcv.MarineQuota;
import mindustry.ui.dialogs.PlanetDialog;

import static mindustry.Vars.*;

/** One readout in the native sector heading. Leave the launch button as the last cell. */
public final class MarineQuotaRow extends Table {
    private final MarineCoreBlock marine;
    private final Label numbers = new Label("");
    private MarineQuota last;

    public static void install() {
        var dialog = ui.planet;
        var row = new MarineQuotaRow((MarineCoreBlock)content.block("detuned-string-core-marine"));
        dialog.sectorTop.update(() -> row.refresh(dialog));
    }

    private MarineQuotaRow(MarineCoreBlock marine) {
        this.marine = marine;
        touchable = Touchable.disabled;
        image(marine.uiIcon).size(24f).padRight(6f);
        add(numbers).name("detuned-string-marine-counts");
    }

    private void refresh(PlanetDialog dialog) {
        var sector = dialog.selected;
        var cells = dialog.sectorTop.getCells();
        if (dialog.mode != PlanetDialog.Mode.look || sector == null || sector.planet != dialog.state.planet
            || cells.isEmpty() || !(cells.first().get() instanceof Table title)) return;
        var quota = MarineQuota.forSector(sector, marine);
        if (quota == null || (quota.owned() == 0 && (!marine.unlockedHost() || !sector.hasBase()))) return;
        if (!quota.equals(last)) {
            numbers.setText(Core.bundle.format("detuned-string.marine-counts", quota.available(), quota.owned()));
            last = quota;
        }
        if (parent != title) {
            int columns = title.getCells().size;
            title.row();
            title.add(this).colspan(columns).padBottom(3f);
        }
    }
}
