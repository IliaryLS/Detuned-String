package atomicstates;

import arc.files.Fi;
import arc.struct.Seq;
import arc.util.Log;
import mindustry.Vars;
import mindustry.mod.DataPatcher;
import mindustry.mod.Mods;
import mindustry.mod.data.ContentAsset;
import mindustry.mod.data.PatchAsset;

/**
 * Applies legacy DataPatcher vanilla-extension patches bundled under patches/*.json
 * once Mindustry finishes initializing all base and mod content.
 */
public final class VanillaPatchLoader {
    private static boolean applied = false;

    private VanillaPatchLoader() {}

    public static void applyBundledPatches() {
        if (applied) return;
        applied = true;

        Mods.LoadedMod mod = Vars.mods != null ? Vars.mods.locateMod(AtomicStatesMod.MOD_NAME) : null;
        if (mod == null || mod.root == null) {
            Log.warn("[@] Could not locate loaded mod root to apply vanilla patches.", AtomicStatesMod.MOD_NAME);
            return;
        }

        Fi patchesDir = mod.root.child("patches");
        if (!patchesDir.exists() || !patchesDir.isDirectory()) {
            return;
        }

        Seq<PatchAsset> patches = new Seq<>();
        for (Fi file : patchesDir.list()) {
            if (!file.isDirectory() && file.extension().equalsIgnoreCase("json")) {
                PatchAsset asset = new PatchAsset(file.readString("UTF-8"));
                asset.name = file.nameWithoutExtension();
                patches.add(asset);
            }
        }

        if (patches.isEmpty()) return;

        DataPatcher patcher = new DataPatcher();
        patcher.apply(patches, new Seq<ContentAsset>());

        int errors = 0;
        int warnings = 0;
        for (PatchAsset p : patches) {
            if (p.error) {
                errors++;
                Log.err("[@] Patch '@' reported error.", AtomicStatesMod.MOD_NAME, p.name);
            }
            if (p.warnings != null && !p.warnings.isEmpty()) {
                warnings += p.warnings.size;
                for (String w : p.warnings) {
                    Log.warn("[@] Patch '@' warning: @", AtomicStatesMod.MOD_NAME, p.name, w);
                }
            }
        }
        Log.info("[@] Applied @ bundled vanilla patch(es) (errors=@, warnings=@).",
            AtomicStatesMod.MOD_NAME, patches.size, errors, warnings);
    }
}
