package detunedstring.core;

import arc.files.Fi;
import arc.struct.Seq;
import arc.util.Log;
import detunedstring.DetunedStringMod;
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
    private static int lastAppliedCount = 0;
    private static int lastErrorCount = 0;
    private static int lastWarningCount = 0;

    private VanillaPatchLoader() {}

    public static int getLastAppliedCount() {
        return lastAppliedCount;
    }

    public static int getLastErrorCount() {
        return lastErrorCount;
    }

    public static int getLastWarningCount() {
        return lastWarningCount;
    }

    public static void applyBundledPatches() {
        if (applied) return;
        applied = true;

        Mods.LoadedMod mod = Vars.mods != null ? Vars.mods.locateMod(DetunedStringMod.MOD_NAME) : null;
        if (mod == null || mod.root == null) {
            Log.warn("[@] Could not locate loaded mod root to apply vanilla patches.", DetunedStringMod.MOD_NAME);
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

        int errors = 0;
        int warnings = 0;
        DataPatcher patcher = new DataPatcher();
        try {
            patcher.apply(patches, new Seq<ContentAsset>());
        } catch (Throwable t) {
            errors++;
            Log.err("[@] Failed to apply bundled vanilla patches (continuing startup).", DetunedStringMod.MOD_NAME, t);
        }

        for (PatchAsset p : patches) {
            if (p.error) {
                errors++;
                Log.err("[@] Patch '@' reported error.", DetunedStringMod.MOD_NAME, p.name);
            }
            if (p.warnings != null && !p.warnings.isEmpty()) {
                warnings += p.warnings.size;
                for (String w : p.warnings) {
                    Log.warn("[@] Patch '@' warning: @", DetunedStringMod.MOD_NAME, p.name, w);
                }
            }
        }
        lastAppliedCount = patches.size;
        lastErrorCount = errors;
        lastWarningCount = warnings;
        Log.info("[@] Applied @ bundled vanilla patch(es) (errors=@, warnings=@).",
            DetunedStringMod.MOD_NAME, patches.size, errors, warnings);
    }
}
