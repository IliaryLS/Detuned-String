package detunedstring.world.campaign;

import arc.Core;
import arc.Events;
import arc.util.Time;
import detunedstring.content.DetunedSectors;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.gen.Call;
import mindustry.type.Sector;
import mindustry.type.SectorPreset;

/**
 * Native Java campaign briefing & narrative hook for the 4 Chorda story sectors.
 * Delivers lightweight non-intrusive chapter introductions without heavy world-processor HUD logic.
 */
public final class CampaignStorySystem {
    private CampaignStorySystem() {}

    public static void registerEvents() {
        BrokenMoonMission.registerEvents();
        EbbMission.registerEvents();
        Events.on(EventType.ClientLoadEvent.class, e -> {
            detunedstring.ui.MoonObjectives.install();
            detunedstring.ui.EbbGuide.install();
        });
        Events.on(EventType.WorldLoadEvent.class, e -> {
            if (!Vars.state.isCampaign()) return;
            Sector sector = Vars.state.getSector();
            if (sector == null || sector.preset == null) return;
            if (sector.preset == DetunedSectors.brokenMoonIslands || sector.preset == DetunedSectors.afterTheEbb) return;
            String msg = introFor(sector.preset);
            if (msg != null) {
                Time.run(60f, () -> announce(msg));
            }
        });

        Events.on(EventType.SectorLaunchEvent.class, e -> {
            if (e.sector.preset == DetunedSectors.brokenMoonIslands || e.sector.preset == DetunedSectors.afterTheEbb)
                announce(introFor(e.sector.preset));
        });

        Events.on(EventType.SectorCaptureEvent.class, e -> {
            if (e.sector == null || e.sector.preset == null) return;
            String msg = captureFor(e.sector.preset);
            if (msg != null) {
                announce(msg);
            }
        });
    }

    public static String introFor(SectorPreset preset) {
        if (preset == DetunedSectors.brokenMoonIslands) {
            return Core.bundle.get("detuned-string.moon.briefing");
        }
        if (preset == DetunedSectors.afterTheEbb) {
            return Core.bundle.get("detuned-string.ebb.intro");
        }
        if (preset == DetunedSectors.eclipseShoal) {
            return "[#4fb648]蚀月沙洲[] — 赤道沙洲出现多诺莉安失准晶簇，部署共振塔防止同化扩散。";
        }
        if (preset == DetunedSectors.everlastingCity) {
            return "[#ffd27a]恒存城[] — 俯瞰天穹环断环遗迹的旧城海湾，揭开克罗多坠落与潮汐纪元的真相。";
        }
        return null;
    }

    public static String captureFor(SectorPreset preset) {
        if (preset == DetunedSectors.brokenMoonIslands) {
            return Core.bundle.get("detuned-string.moon.victory");
        }
        if (preset == DetunedSectors.afterTheEbb) {
            return Core.bundle.get("detuned-string.ebb.route");
        }
        if (preset == DetunedSectors.eclipseShoal) {
            return "[accent]蚀月沙洲已控制！[] 多诺莉安样本已归档，终站「恒存城」已解锁。";
        }
        if (preset == DetunedSectors.everlastingCity) {
            return "[#ffd27a]恒存城信号已重启！[] 断环之上的失准弦仍在低鸣。";
        }
        return null;
    }

    private static void announce(String msg) {
        if (Vars.net != null && Vars.net.server()) {
            Call.announce(msg);
        } else if (!Vars.headless && Vars.ui != null && Vars.ui.hudfrag != null) {
            Vars.ui.hudfrag.showToast(msg);
        }
    }
}
