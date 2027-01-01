package detunedstring.content;

import arc.Events;
import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.math.geom.Geometry;
import arc.struct.Seq;
import arc.util.Time;
import detunedstring.DetunedStringMod;
import detunedstring.world.OreIndex;
import mindustry.editor.EditorTile;
import mindustry.game.EventType;
import mindustry.gen.BlockUnitc;
import mindustry.gen.Groups;
import mindustry.graphics.MultiPacker;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.environment.OverlayFloor;

import static mindustry.Vars.*;

/** One public overlay for both deposits. Only the map editor and the survey read the buried material. */
public final class UnsurveyedOre extends OverlayFloor {
    private static final int radius = 5;
    // Stable save codes, independent of mod load order. Zero is an untouched editor ore.
    private static final byte chromium = 1, yttrium = 2;
    private final Block[] ores = new Block[3];
    private final Seq<Tile> frontier = new Seq<>();
    private int remaining;
    private float elapsed;

    public UnsurveyedOre() {
        super("unsurveyed-ore");
        inEditor = false;
        saveData = useColor = true;
        variants = 3;
        mapColor.set(Color.valueOf("bba67c"));
        Events.on(EventType.ContentInitEvent.class, e -> {
            ores[chromium] = content.block(DetunedStringMod.name("ore-chromium"));
            ores[yttrium] = content.block(DetunedStringMod.name("ore-yttrium"));
            // Map previews can be drawn directly from the editor file, before WorldLoadEnd.
            for (int i = 1; i < ores.length; i++) ores[i].mapColor.set(Color.valueOf("bebdb7"));
        });
        Events.on(EventType.WorldLoadEndEvent.class, e -> prepare());
        Events.on(EventType.TileOverlayChangeEvent.class, e -> {
            if (e.previous == this && (e.overlay == ores[chromium] || e.overlay == ores[yttrium])) {
                OreIndex.refresh(e);
                if (!headless) renderer.minimap.update(e.tile);
            }
        });
        Events.run(EventType.Trigger.update, this::survey);
    }

    private Block material(byte code) {
        return code > 0 && code < ores.length ? ores[code] : null;
    }

    private void prepare() {
        remaining = 0;
        elapsed = 0f;
        // Before drills, the ore index and the first minimap pass see any tiles.
        for (Tile tile : world.tiles) {
            Block overlay = tile.overlay();
            if (overlay != this && overlay != ores[chromium] && overlay != ores[yttrium]) continue;
            if (tile instanceof EditorTile || state.isEditor()) {
                if (overlay == this && material(tile.overlayData) != null) tile.setOverlayQuiet(material(tile.overlayData));
                tile.overlayData = 0;
                continue;
            }
            if (overlay != this) {
                // A revealed tile retains its survey code when setOverlayNet replaces the marker.
                if (material(tile.overlayData) == overlay) continue;
                tile.overlayData = overlay == ores[chromium] ? chromium : yttrium;
                tile.setOverlayQuiet(this);
            }
            remaining++;
        }
    }

    private void survey() {
        if (remaining <= 0 || !state.isPlaying() || state.isPaused() || state.isEditor()
            || state.gameOver || net.client() || (elapsed += Time.delta) < 6f) return;
        elapsed = 0f;
        for (var player : Groups.player) {
            if (player.dead()) continue;
            var unit = player.unit();
            if (!unit.isValid() || !unit.isPlayer() || unit instanceof BlockUnitc) continue;
            for (int x = unit.tileX() - radius; x <= unit.tileX() + radius; x++) {
                for (int y = unit.tileY() - radius; y <= unit.tileY() + radius; y++) {
                    Tile tile = world.tile(x, y);
                    if (tile != null && tile.overlay() == this
                        && unit.dst2(tile.worldx(), tile.worldy()) <= radius * radius * tilesize * tilesize) {
                        reveal(tile);
                    }
                }
            }
        }
    }

    private void reveal(Tile first) {
        byte code = first.overlayData;
        Block ore = material(code);
        if (ore == null) return;
        frontier.add(first);
        while (!frontier.isEmpty()) {
            Tile tile = frontier.pop();
            if (tile.overlay() != this) continue;
            tile.setOverlayNet(ore);
            remaining--;
            for (var offset : Geometry.d8) {
                Tile next = tile.nearby(offset);
                if (next != null && next.overlay() == this && next.overlayData == code) frontier.add(next);
            }
        }
    }

    @Override
    public void createIcons(MultiPacker packer) {
        // A few broken, warm grey seams. Variant selection depends on position alone.
        int[][] seams = {
            {4, 20, 11, 13, 17, 13, 23, 7, 28, 7},
            {5, 10, 10, 10, 17, 17, 23, 17, 27, 21},
            {7, 25, 7, 20, 15, 12, 21, 12, 26, 7}
        };
        for (int v = 0; v < seams.length; v++) {
            var image = new Pixmap(32, 32);
            var points = seams[v];
            for (int layer = 0; layer < 3; layer++) {
                int color = layer == 0 ? 0x302f39ba : layer == 1 ? 0x988765ff : 0xe3ce9aff;
                for (int i = 2; i < points.length; i += 2) {
                    int x = points[i - 2], y = points[i - 1];
                    int dx = points[i] - x, dy = points[i + 1] - y;
                    int length = Math.max(Math.abs(dx), Math.abs(dy));
                    for (int j = 0; j < length; j++) {
                        if (layer == 2 && (j > 2 || i == 6)) continue;
                        int px = x + j * Integer.signum(dx), py = y + j * Integer.signum(dy);
                        image.fillRect(px - (layer == 0 ? 1 : 0), py, 4 - layer, 5 - 2 * layer, color);
                    }
                }
            }
            packer.add(MultiPacker.PageType.environment, name + (v + 1), image);
            if (v == 0) packer.add(MultiPacker.PageType.main, "block-" + name + "-full", image);
            image.dispose();
        }
    }
}
