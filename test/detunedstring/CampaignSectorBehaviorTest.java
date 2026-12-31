package detunedstring;

import arc.files.Fi;
import mindustry.Vars;
import mindustry.content.TechTree;
import mindustry.io.SaveIO;
import mindustry.mod.Mods;
import mindustry.type.Planet;
import mindustry.type.SectorPreset;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock;

import java.io.File;
import java.util.regex.Pattern;

/**
 * Headless Mindustry v160.8 behavioral test suite for the 4 Chorda campaign SectorPresets,
 * TechTree progression chain, and clean patch-free migrated .msav map assets.
 */
public class CampaignSectorBehaviorTest {
    private static final Pattern DP_PREFIX = Pattern.compile("(?<![A-Za-z0-9_])dp-(?=[A-Za-z0-9])");

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            throw new IllegalArgumentException("Usage: CampaignSectorBehaviorTest <path-to-DetunedString.jar>");
        }
        Mods.LoadedMod loaded = HeadlessTestEnv.bootstrap(new File(args[0]), "headless-campaign-sector-test-data");
        Vars.logic = new mindustry.core.Logic();
        Vars.netServer = new mindustry.core.NetServer();
        Vars.maps = new mindustry.maps.Maps();
        Vars.customMapDirectory = Vars.dataDirectory.child("maps");
        Vars.saveDirectory = Vars.dataDirectory.child("saves");
        Vars.tmpDirectory = Vars.dataDirectory.child("tmp");
        Vars.mapPreviewDirectory = Vars.dataDirectory.child("previews");
        Vars.assetCacheDirectory = Vars.dataDirectory.child("assetCache");
        Vars.customMapDirectory.mkdirs();
        Vars.saveDirectory.mkdirs();
        Vars.tmpDirectory.mkdirs();
        Vars.mapPreviewDirectory.mkdirs();
        Vars.assetCacheDirectory.mkdirs();
        Vars.assetCache = new mindustry.mod.DataAssetCache();
        Vars.spawner = new mindustry.ai.WaveSpawner();
        Vars.fogControl = new mindustry.game.FogControl();

        test1SectorPresetsAndGeography();
        test2TechTreeUnlockChain();
        test3MigratedMapsLoadCleanlyWithoutPatchesOrDpRefs();

        System.out.println("ALL 3 CAMPAIGN SECTOR BEHAVIORAL TESTS PASSED!");
    }

    private static void test1SectorPresetsAndGeography() {
        Planet chorda = Vars.content.planet("detuned-string-chorda");
        assertTrue(chorda != null, "T1: Chorda planet missing");
        assertTrue(chorda.startSector == 41, "T1: Chorda startSector must be 41 (Broken Moon Islands), got " + chorda.startSector);

        String[] names = {
            "detuned-string-broken-moon-islands",
            "detuned-string-after-the-ebb",
            "detuned-string-eclipse-shoal",
            "detuned-string-everlasting-city"
        };
        int[] expectedIds = {41, 15, 2, 63};

        for (int i = 0; i < names.length; i++) {
            SectorPreset sp = Vars.content.sector(names[i]);
            assertTrue(sp != null, "T1: SectorPreset missing: " + names[i]);
            assertTrue(sp.planet == chorda, "T1: " + names[i] + " must belong to Chorda");
            assertTrue(sp.sector != null && sp.sector.id == expectedIds[i],
                "T1: " + names[i] + " sector id mismatch (expected " + expectedIds[i] + ")");
        }
        SectorPreset first = Vars.content.sector(names[0]);
        assertTrue(first.alwaysUnlocked, "T1: broken-moon-islands must be alwaysUnlocked");
        System.out.println("[PASS] Test 1: All 4 SectorPresets registered on Chorda at geographic sectors 41, 15, 2, 63");
    }

    private static void test2TechTreeUnlockChain() {
        Planet chorda = Vars.content.planet("detuned-string-chorda");
        TechTree.TechNode root = chorda.techTree;
        assertTrue(root != null, "T2: Chorda techTree root missing");

        SectorPreset s1 = Vars.content.sector("detuned-string-broken-moon-islands");
        SectorPreset s2 = Vars.content.sector("detuned-string-after-the-ebb");
        SectorPreset s3 = Vars.content.sector("detuned-string-eclipse-shoal");
        SectorPreset s4 = Vars.content.sector("detuned-string-everlasting-city");

        TechTree.TechNode n1 = findChild(root, s1);
        assertTrue(n1 != null, "T2: broken-moon-islands missing under root");
        TechTree.TechNode n2 = findChild(n1, s2);
        assertTrue(n2 != null, "T2: after-the-ebb must follow broken-moon-islands");
        TechTree.TechNode n3 = findChild(n2, s3);
        assertTrue(n3 != null, "T2: eclipse-shoal must follow after-the-ebb");
        TechTree.TechNode n4 = findChild(n3, s4);
        assertTrue(n4 != null, "T2: everlasting-city must follow eclipse-shoal");

        System.out.println("[PASS] Test 2: TechTree chain verified: broken-moon-islands -> after-the-ebb -> eclipse-shoal -> everlasting-city");
    }

    private static TechTree.TechNode findChild(TechTree.TechNode parent, SectorPreset target) {
        for (TechTree.TechNode c : parent.children) {
            if (c.content == target) return c;
        }
        return null;
    }

    private static void test3MigratedMapsLoadCleanlyWithoutPatchesOrDpRefs() {
        String[] mapFiles = {
            "assets/maps/broken-moon-islands.msav",
            "assets/maps/after-the-ebb.msav",
            "assets/maps/eclipse-shoal.msav",
            "assets/maps/everlasting-city.msav"
        };
        for (String rel : mapFiles) {
            File f = new File(rel);
            assertTrue(f.isFile(), "T3: migrated map missing: " + f.getAbsolutePath());
            HeadlessTestEnv.resetWorld(16, 16);
            Vars.state.rules = new mindustry.game.Rules();
            SaveIO.load(new Fi(f));

            int patches = Vars.state.data != null ? Vars.state.data.getPatches().size : 0;
            assertTrue(patches == 0, "T3: " + rel + " must contain 0 embedded DP patches, got " + patches);

            int wpCount = 0;
            int dpRefs = 0;
            for (Tile t : Vars.world.tiles) {
                if (t.build instanceof LogicBlock.LogicBuild lb && t.isCenter()) {
                    wpCount++;
                    String code = lb.code == null ? "" : lb.code;
                    if (DP_PREFIX.matcher(code).find()) {
                        dpRefs++;
                    }
                }
            }
            assertTrue(dpRefs == 0, "T3: " + rel + " still has " + dpRefs + " WP(s) referencing dp-*");
            System.out.printf("  [OK] %s (%dx%d, patches=0, WPs=%d, dpRefs=0)%n",
                f.getName(), Vars.world.width(), Vars.world.height(), wpCount);
        }
        System.out.println("[PASS] Test 3: All 4 migrated .msav maps load cleanly with 0 DP patches and 0 dp-* WP refs");
    }

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }
}
