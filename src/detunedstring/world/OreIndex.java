package detunedstring.world;

import arc.struct.IntSeq;
import arc.struct.ObjectIntMap;
import arc.util.Reflect;
import mindustry.Vars;
import mindustry.ai.BlockIndexer;
import mindustry.content.Blocks;
import mindustry.game.EventType;
import mindustry.type.Item;
import mindustry.world.Tile;

/** Keeps the native ore index in sync when only a tile's overlay changes. */
public final class OreIndex {
    private OreIndex() {}

    public static void refresh(EventType.TileOverlayChangeEvent event) {
        Tile tile = event.tile;
        // addIndex also registers buildings. The normal tile-change event will
        // discover covered deposits when the occupying structure is removed.
        if (Vars.indexer == null || tile.block() != Blocks.air) return;
        Item previous = event.previous.itemDrop == null ? tile.floor().itemDrop : event.previous.itemDrop;
        Item current = tile.drop();
        if (previous == current) return;
        if (previous != null && Vars.indexer.hasOre(previous)) removeOldDrop(tile, previous);
        if (current != null) Vars.indexer.addIndex(tile);
    }

    // v160.8 removeIndex only unregisters buildings. Its ore removal pass runs
    // on block placement and reads the *new* drop, so it cannot remove the old
    // entry on an overlay-only change. Mirror just that pass for the affected tile.
    private static void removeOldDrop(Tile tile, Item item) {
        BlockIndexer index = Vars.indexer;
        IntSeq[][][] ores = Reflect.get(BlockIndexer.class, index, "ores");
        int size = Reflect.get(BlockIndexer.class, "quadrantSize");
        if (ores == null || item.id >= ores.length || ores[item.id] == null) return;
        IntSeq bucket = ores[item.id][tile.x / size][tile.y / size];
        if (bucket == null || !bucket.removeValue(tile.pos())) return;
        ObjectIntMap<Item> counts = Reflect.get(BlockIndexer.class, index, "allOres");
        if (counts.increment(item, -1) == 1 && !index.hasWallOre(item)) {
            index.getAllPresentOres().remove(item, true);
        }
    }
}
